import com.cloudbees.groovy.cps.NonCPS
import org.company.Config
import org.company.KeyVault
import org.company.Shell

// All Databricks logic lives in this file.
// Environments (dev, qa, prod) are defined in resources/databricks.json.

// ---------------------------------------------------------------------------
// Bundles
// ---------------------------------------------------------------------------

/** Validates the bundle for an environment. */
def validate(String environment) {
    bundle(environment, 'validate', [])
}

/** Shows what a deployment would change. */
def plan(String environment) {
    bundle(environment, 'plan', [])
}

/** Deploys the bundle to an environment. */
def deploy(String environment) {
    bundle(environment, 'deploy', [])
}

/** Runs a job defined in the bundle and waits for it to finish. */
def runBundleJob(String environment, String jobKey) {
    runBundleJob(environment, jobKey, [:])
}

def runBundleJob(String environment, String jobKey, Map params) {
    bundle(environment, 'run', runArgs(jobKey, params))
}

// ---------------------------------------------------------------------------
// Existing jobs
// ---------------------------------------------------------------------------

/** Runs an existing job by ID and fails if the run does not succeed. */
def runJob(String environment, jobId) {
    return runJob(environment, jobId, [:])
}

def runJob(String environment, jobId, Map params) {
    String body = Config.toJson([job_id: Long.valueOf(Config.check(jobId, /[0-9]{1,18}/, 'jobId')),
                                 job_parameters: params])
    String out = connect(environment) {
        cliOutput(['jobs', 'run-now', '--json', body, '--timeout', '60m', '--output', 'json'])
    }
    Map run = Config.parse(out) ?: [:]
    String result = runResult(run)
    // The CLI exits with 0 even when the run failed.
    if (result != 'SUCCESS') {
        error("Databricks job run ${run.run_id} finished with ${result}. ${run.run_page_url ?: ''}".toString())
    }
    return run
}

// ---------------------------------------------------------------------------
// Workspace and Git folders
// ---------------------------------------------------------------------------

/** Uploads a local folder to the workspace, overwriting existing files. */
def importDir(String environment, String source, String target) {
    Config.check(source, /[^\-\s].*/, 'source')
    String path = workspacePath(target)
    connect(environment) {
        cli(['workspace', 'mkdirs', path])
        cli(['workspace', 'import-dir', source, path, '--overwrite'])
    }
}

/** Creates a Git folder if it is missing, then updates it to a branch. */
def syncRepo(String environment, String url, String target, String branch) {
    Config.check(url, /https:\/\/([^\/@:\s]+@)?[^\/@:\s]+\/\S+/, 'url')
    Config.check(branch, /[^\-\s]\S*/, 'branch')
    String path = workspacePath(target)
    return connect(environment) {
        Map status = Config.parse(Shell.output(this, lookupCommand(path)))
        String repoId
        if (status == null) {
            repoId = Config.parse(cliOutput(['repos', 'create', url, '--path', path, '--output', 'json'])).id
        } else {
            repoId = status.object_id
            Map repo = Config.parse(cliOutput(['repos', 'get', repoId, '--output', 'json']))
            if (sameRepo(repo.url) != sameRepo(url)) {
                error("Git folder ${path} points to another repository: ${repo.url}".toString())
            }
        }
        cli(['repos', 'update', repoId, '--branch', branch])
        return Config.parse(cliOutput(['repos', 'get', repoId, '--output', 'json']))
    }
}

// ---------------------------------------------------------------------------
// Complete pipeline
// ---------------------------------------------------------------------------

/**
 * Deploys to every environment mapped to the current branch, following
 * promotionOrder in resources/databricks.json. Other branches and pull requests only validate.
 * Options: agent, bundleDir, testCommand.
 */
def pipeline(Map options) {
    for (key in options.keySet().toList()) {
        if (!(key in ['agent', 'bundleDir', 'testCommand'])) {
            error("Unknown option '${key}'. Use agent, bundleDir or testCommand.".toString())
        }
    }
    Map config = Config.load(this, 'databricks')

    node(options.agent ?: '') {
        timeout(time: 120, unit: 'MINUTES') {
            try {
                def scmVars
                stage('Checkout') {
                    scmVars = checkout(scm)
                    checkCli()
                }
                String branch = branchName(env.BRANCH_NAME, env.GIT_BRANCH ?: scmVars?.GIT_BRANCH)

                if (options.testCommand) {
                    stage('Test') {
                        sh options.testCommand
                    }
                }

                List selected = selectEnvironments(config, branch, env.CHANGE_ID ? true : false)
                dir(options.bundleDir ?: '.') {
                    if (selected.isEmpty()) {
                        echo "No deployment for branch '${branch}'. Validating only."
                        stage("Validate ${config.validationEnvironment}") {
                            validate(config.validationEnvironment)
                        }
                    }
                    for (int i = 0; i < selected.size(); i++) {
                        promote(selected[i], config.environments[selected[i]])
                    }
                }
            } finally {
                deleteDir()
            }
        }
    }
}

def pipeline() {
    pipeline([:])
}

def promote(String environment, Map settings) {
    stage("Validate ${environment}") {
        connect(environment) {
            cli(bundleArgs(settings, 'validate', []))
            cli(bundleArgs(settings, 'plan', []))
        }
    }
    if (settings.requireApproval) {
        // Approval happens outside the authenticated block.
        stage("Approve ${environment}") {
            timeout(time: 60, unit: 'MINUTES') {
                Map approval = [message: "Deploy to ${environment}?".toString(), ok: 'Deploy']
                if (settings.approvers) {
                    approval.submitter = settings.approvers
                }
                input(approval)
            }
        }
    }
    stage("Deploy ${environment}") {
        deploy(environment)
    }
    List jobs = settings.jobs ?: []
    if (!jobs.isEmpty()) {
        stage("Run jobs ${environment}") {
            connect(environment) {
                for (int i = 0; i < jobs.size(); i++) {
                    cli(bundleArgs(settings, 'run', runArgs(jobs[i], [:])))
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Internal helpers
// ---------------------------------------------------------------------------

def environmentConfig(String environment) {
    Map environments = Config.load(this, 'databricks').environments
    if (!environments.containsKey(environment)) {
        error("Unknown environment '${environment}'. Use one of: ${environments.keySet().join(', ')}".toString())
    }
    return environments[environment]
}

/** Runs a block authenticated as the environment's service principal. */
def connect(String environment, Closure body) {
    Map settings = environmentConfig(environment)
    String host = Config.check(settings.host, /https:\/\/[a-z0-9.-]+\.azuredatabricks\.net/, 'host')
    KeyVault keyVault = new KeyVault(this)
    String tenantId = keyVault.auth.load().tenantId

    // Names of the secrets in Key Vault. The values are read on the agent.
    Map secrets = [ARM_CLIENT_ID: settings.clientIdSecretName, ARM_CLIENT_SECRET: settings.clientSecretName]
    List vars = ['DATABRICKS_HOST=' + host, 'DATABRICKS_AUTH_TYPE=azure-client-secret', 'ARM_TENANT_ID=' + tenantId]

    return keyVault.withSecrets(settings.keyVault, secrets) {
        withEnv(vars) {
            body()
        }
    }
}

def bundle(String environment, String action, List extra) {
    List args = bundleArgs(environmentConfig(environment), action, extra)
    connect(environment) {
        cli(args)
    }
}

def cli(List args) {
    String command = Shell.command(['databricks'] + args)
    echo command
    Shell.run(this, command)
}

def cliOutput(List args) {
    String command = Shell.command(['databricks'] + args)
    echo command
    return Shell.output(this, command)
}

def checkCli() {
    Map info = Config.parse(cliOutput(['version', '--output', 'json']))
    if (!(info?.Major >= 1)) {
        error('Databricks CLI 1.x or newer is required')
    }
}

@NonCPS
List bundleArgs(Map settings, String action, List extra) {
    String name = /[A-Za-z0-9_][A-Za-z0-9_.-]*/
    List args = ['bundle', action]
    if (action == 'run') {
        args << extra[0]
        extra = extra.drop(1)
    }
    args.addAll(['--target', Config.check(settings.target, name, 'target')])
    (settings.vars ?: [:]).each { key, value ->
        Config.check(key, name, 'vars')
        // The CLI reads --var as CSV, so the pair is wrapped in double quotes.
        args << '--var="' + "${key}=${value}".replace('"', '""') + '"'
    }
    return args + extra
}

@NonCPS
List runArgs(String jobKey, Map params) {
    String name = /[A-Za-z0-9_][A-Za-z0-9_.-]*/
    List args = [Config.check(jobKey, name, 'jobKey')]
    if (params) {
        args << '--'
        params.each { key, value -> args << "--${Config.check(key, name, 'params')}=${value}".toString() }
    }
    return args
}

@NonCPS
String runResult(Map run) {
    return run.state?.result_state ?: run.status?.termination_details?.code ?: run.state?.life_cycle_state ?: 'UNKNOWN'
}

@NonCPS
String workspacePath(String path) {
    Config.check(path, /\/[^\r\n]+/, 'path')
    if (path.tokenize('/').any { it == '..' }) {
        throw new IllegalArgumentException("Invalid value for 'path': '${path}'".toString())
    }
    return path
}

@NonCPS
String sameRepo(String url) {
    return (url ?: '').toLowerCase().replaceFirst(/^https:\/\/[^\/@]*@/, 'https://').replaceAll(/\/+$/, '').replaceAll(/\.git$/, '')
}

/** Prints the status of a workspace path, or nothing if it does not exist. */
@NonCPS
String lookupCommand(String path) {
    return 'errors=$(mktemp)\n' +
        'trap \'rm -f "$errors"\' EXIT\n' +
        'if ! ' + Shell.command(['databricks', 'workspace', 'get-status', path, '--output', 'json']) + ' 2>"$errors"; then\n' +
        '  if ! grep -Eqi "RESOURCE_DOES_NOT_EXIST|path .* does(n.t| not) exist" "$errors"; then\n' +
        '    cat "$errors" >&2\n' +
        '    exit 1\n' +
        '  fi\n' +
        'fi'
}

@NonCPS
String branchName(String branch, String gitBranch) {
    return branch ?: gitBranch?.replaceFirst(/^(refs\/heads\/|origin\/)/, '')
}

@NonCPS
List selectEnvironments(Map config, String branch, boolean pullRequest) {
    if (pullRequest || !branch) {
        return []
    }
    return config.promotionOrder.findAll { name -> config.environments[name]?.branches?.contains(branch) }
}
