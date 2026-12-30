import groovy.transform.Field
import org.porvenir.pipelineUtility

@Field def pipelineUtil = new pipelineUtility()
@Field def azureService
@Field def config

// Rama origen y destino
@Field def originKey = ''
@Field def targetKey = ''

// Variables relacionadas al ambiente origen
@Field def databricksOriginDetails
@Field def originEnvironmentToken = ''

// Variables relacionadas al ambiente destino
@Field def databricksTargetDetails
@Field def targetEnvironmentToken = ''

// Variables de configuracion
@Field def databricksCfg = "/root/.databrickscfg_dir/.databrickscfg"
@Field def scriptsFolder = 'Databricks/scripts'
@Field def CONF_FOLDER_DATABRICKS_FILES = 'DatabricksFiles'
@Field def CONF_FOLDER_DESTINATION_NAME = '/'
@Field def CONF_ROOT_ARTIFACT = ''
@Field def CONF_COMPONENTS_EXCLUDE_LIST = ""
@Field def DEPLOY_DATABRICKS_SA_NAME = ""

// Variables relacionadas a los clusters de Databricks
@Field def ORIGIN_DATABRICKS_CLUSTERS_LIST_TO_DEPLOY = ""
@Field def ORIGIN_DATABRICKS_CLUSTERS_RENAME_JSON = ""
@Field def ORIGIN_DATABRICKS_CLUSTERS_TAGS_JSON = ""
@Field def ORIGIN_DATABRICKS_CLUSTERS_POLICIES_MAX_WORKERS = ""
@Field def ORIGIN_DATABRICKS_CLUSTERS_POLICIES_DO_NOT_ALLOW_PHOTON = ""
@Field def ORIGIN_DATABRICKS_CLUSTERS_POLICIES_MAXIMUM_AMOUNT_OF_C
PUS = ""
@Field def ORIGIN_DATABRICKS_CLUSTERS_POLICIES_SERIES_OF_PERMITTED_MAC
HINES = ""
@Field def ORIGIN_DATABRICKS_CLUSTERS_POLICIES_VALIDATE_AUTO_END_AT_Z
ERO = ""
@Field def ORIGIN_DATABRICKS_CLUSTERS_PERMISSION = ""

// Variables relacionadas a los jobs de Databricks
@Field def ORIGIN_DATABRICKS_JOB_EXPAND_TASKS = ""
@Field def ORIGIN_DATABRICKS_JOB_RENAME_JSON = ""
@Field def ORIGIN_DATABRICKS_JOBS_LIST_TO_DEPLOY = ""
@Field def ORIGIN_DATABRICKS_JOBS_TAGS_JSON = ""
@Field def ORIGIN_DATABRICKS_JOB_RENAME_PARAMETERS = ""

// Variables relacionadas a los external locations de Databricks
@Field def ORIGIN_DATABRICKS_EXTLOCATION_RENAME_JSON = ""
@Field def ORIGIN_DATABRICKS_EXTLOCATIONS_LIST_TO_DEPLOY = ""

// Variables relacionadas a los catalogs de Databricks
@Field def ORIGIN_DATABRICKS_CATALOGS_RENAME_JSON = ""
@Field def ORIGIN_DATABRICKS_CATALOGS_LIST_TO_DEPLOY = ""

// Variables relacionadas a los schemas de Databricks
@Field def ORIGIN_DATABRICKS_SCHEMAS_RENAME_JSON = ""
@Field def ORIGIN_DATABRICKS_SCHEMAS_LIST_TO_DEPLOY = ""
    
// Variables relacionadas a los volumes de Databricks
@Field def ORIGIN_DATABRICKS_VOLUMES_RENAME_JSON = ""
@Field def ORIGIN_DATABRICKS_VOLUMES_LIST_TO_DEPLOY = ""
    
import com.cloudbees.groovy.cps.NonCPS
import org.company.Config
import org.company.KeyVault
import org.company.Shell

// All Databricks logic lives in this file.
// Environments are defined in resources/databricks.json, keyed by branch:
// develop = dev, release = qa, main = prod.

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
 * Deploys to the environment mapped to the current branch.
 * Other branches and pull requests only validate dev.
 * Options: agent, bundleDir, testCommand, approvers, jobs.
 */
def pipeline(Map options) {
    List known = ['agent', 'bundleDir', 'testCommand', 'approvers', 'jobs']
    for (key in options.keySet().toList()) {
        if (!(key in known)) {
            error("Unknown option '${key}'. Use one of: ${known.join(', ')}".toString())
        }
    }
    List jobs = options.jobs ?: []
    for (int i = 0; i < jobs.size(); i++) {
        runArgs(jobs[i], [:])
    }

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

                String environment = selectEnvironment(branch, env.CHANGE_ID ? true : false)
                dir(options.bundleDir ?: '.') {
                    if (environment) {
                        promote(environment, options.approvers, jobs)
                    } else {
                        echo "No deployment for branch '${branch}'. Validating only."
                        stage('Validate dev') {
                            validate('dev')
                        }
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

def promote(String environment, String approvers, List jobs) {
    stage("Validate ${environment}") {
        connect(environment) {
            cli(bundleArgs(environment, 'validate', []))
            cli(bundleArgs(environment, 'plan', []))
        }
    }
    if (environment == 'prod') {
        // Approval happens outside the authenticated block.
        stage("Approve ${environment}") {
            timeout(time: 60, unit: 'MINUTES') {
                Map approval = [message: "Deploy to ${environment}?".toString(), ok: 'Deploy']
                if (approvers) {
                    approval.submitter = approvers
                }
                input(approval)
            }
        }
    }
    stage("Deploy ${environment}") {
        deploy(environment)
    }
    if (!jobs.isEmpty()) {
        stage("Run jobs ${environment}") {
            connect(environment) {
                for (int i = 0; i < jobs.size(); i++) {
                    cli(bundleArgs(environment, 'run', runArgs(jobs[i], [:])))
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Internal helpers
// ---------------------------------------------------------------------------

def environmentConfig(String environment) {
    Map keys = configKeys()
    if (!keys.containsKey(environment)) {
        error("Unknown environment '${environment}'. Use one of: ${keys.keySet().join(', ')}".toString())
    }
    String key = keys[environment]
    Map settings = Config.load(this, 'databricks').databricks?.get(key)
    if (!settings) {
        error("Missing 'databricks.${key}' in resources/databricks.json".toString())
    }
    return settings
}

/** Runs a block authenticated as the environment's service account. */
def connect(String environment, Closure body) {
    Map settings = environmentConfig(environment)
    String host = Config.check(settings.host, /https:\/\/[a-z0-9.-]+\.azuredatabricks\.net/, 'host')
    // Names of the secrets in Key Vault. The values are read on the agent.
    Map secrets = secretNames(environment, settings.serviceAccount)

    KeyVault keyVault = new KeyVault(this)
    String vault = keyVault.defaultVault()
    String tenantId = keyVault.auth.load().tenantId
    List vars = ['DATABRICKS_HOST=' + host, 'DATABRICKS_AUTH_TYPE=azure-client-secret', 'ARM_TENANT_ID=' + tenantId]

    return keyVault.withSecrets(vault, secrets) {
        withEnv(vars) {
            body()
        }
    }
}

def bundle(String environment, String action, List extra) {
    connect(environment) {
        cli(bundleArgs(environment, action, extra))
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

/** Maps each environment to its key under "databricks" in resources/databricks.json. */
@NonCPS
Map configKeys() {
    return [dev: 'develop', qa: 'release', prod: 'main']
}

/**
 * serviceAccount names the account whose credentials are in Key Vault as
 * <serviceAccount>-client-id and <serviceAccount>-client-secret.
 * When it is empty, databricks-<environment> is used.
 */
@NonCPS
Map secretNames(String environment, String serviceAccount) {
    String account = serviceAccount?.trim() ?: "databricks-${environment}".toString()
    Config.check(account, /[A-Za-z0-9][A-Za-z0-9_.@-]{0,112}/, 'serviceAccount')
    // Key Vault secret names only allow letters, digits and hyphens.
    String prefix = account.replaceAll(/[_.@]/, '-')
    return [ARM_CLIENT_ID: prefix + '-client-id', ARM_CLIENT_SECRET: prefix + '-client-secret']
}

/** The bundle target in databricks.yml has the same name as the environment. */
@NonCPS
List bundleArgs(String environment, String action, List extra) {
    List args = ['bundle', action]
    if (action == 'run') {
        args << extra[0]
        extra = extra.drop(1)
    }
    args.addAll(['--target', environment])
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

/** Returns the environment a branch deploys to, or null if it deploys nowhere. */
@NonCPS
String selectEnvironment(String branch, boolean pullRequest) {
    if (pullRequest || !branch) {
        return null
    }
    // Both 'release' and 'release/<name>' deploy to qa.
    String key = branch ==~ /release\/.+/ ? 'release' : branch
    return configKeys().find { environment, configKey -> configKey == key }?.key
}
