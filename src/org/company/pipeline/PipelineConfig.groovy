package org.company.pipeline

import com.cloudbees.groovy.cps.NonCPS
import org.company.auth.AzureAuth
import org.company.core.Options
import org.company.databricks.Bundle

/** Validates the pipeline template input and decides what runs on a branch. */
class PipelineConfig implements Serializable {

    private static final long serialVersionUID = 1L

    static final List<String> KEYS = ['environments', 'agent', 'bundleDir', 'testCommand', 'validationTarget',
                                      'strict', 'plan', 'timeoutMinutes']
    static final List<String> DEPLOY_KEYS = ['autoApprove', 'failOnActiveRuns']
    static final List<String> ENV_KEYS = ['target', 'branches', 'vars', 'approval', 'approvers',
                                          'approvalTimeoutMinutes', 'runJobs'] + DEPLOY_KEYS + AzureAuth.KEYS
    static final List<String> PROTECTED_TARGETS = ['prod', 'production', 'prd']

    /** Returns a fully validated plan for the given branch. */
    @NonCPS
    static Map<String, Object> resolve(Map options, String branch, boolean pullRequest) {
        Options o = Options.of('databricksPipeline', options, KEYS)
        String dir = o.string('bundleDir')
        boolean strict = o.bool('strict')

        List raw = o.list('environments')
        if (raw.isEmpty()) {
            throw o.invalid('environments', 'must contain at least one environment')
        }

        List<Map<String, Object>> envs = []
        for (Object item : raw) {
            if (!(item instanceof Map)) {
                throw o.invalid('environments', 'entries must be maps')
            }
            Map<String, Object> env = environment((Map) item, dir, strict)
            if (envs.any { it.target == env.target }) {
                throw o.invalid('environments', "repeats target '${env.target}'")
            }
            envs << env
        }

        String validationTarget = o.string('validationTarget', (String) envs[0].target)
        Map<String, Object> validation = envs.find { it.target == validationTarget }
        if (validation == null) {
            throw o.invalid('validationTarget', "'${validationTarget}' is not a configured environment")
        }

        // Pull requests only validate, whatever branch patterns say.
        List<Map<String, Object>> deploys = pullRequest ? [] : envs.findAll { Map e ->
            ((List<String>) e.branches).any { String pattern -> matches(pattern, branch) }
        }

        Map<String, Object> config = new LinkedHashMap<String, Object>()
        config.put('agent', o.string('agent', ''))
        config.put('testCommand', o.string('testCommand'))
        config.put('plan', o.bool('plan', true))
        config.put('timeoutMinutes', o.positiveInt('timeoutMinutes', 120))
        config.put('branch', branch)
        config.put('validation', validation)
        config.put('deployments', new ArrayList(deploys))
        return config
    }

    @NonCPS
    private static Map<String, Object> environment(Map raw, String dir, boolean strict) {
        Options o = Options.of('databricksPipeline.environments', raw, ENV_KEYS)
        String target = o.identifier('target')

        Map<String, Object> auth = o.pick(AzureAuth.KEYS)
        AzureAuth.resolve(auth)

        Map<String, Object> common = [target: target, vars: o.stringMap('vars')]
        if (dir) {
            common.put('dir', dir)
        }
        Map<String, Object> validate = common + [strict: strict]
        Map<String, Object> deploy = common + o.pick(DEPLOY_KEYS)
        Bundle.build('deploy', deploy)

        List<Map> runs = []
        for (Object job : o.list('runJobs')) {
            Map<String, Object> run = new LinkedHashMap<String, Object>(common)
            if (job instanceof Map) {
                run.putAll(Options.of('databricksPipeline.runJobs', (Map) job, ['key', 'params', 'only'])
                    .pick(['key', 'params', 'only']))
            } else {
                run.put('key', job)
            }
            Bundle.build('runJob', run)
            runs << run
        }

        Map<String, Object> env = new LinkedHashMap<String, Object>()
        env.put('target', target)
        env.put('branches', o.stringList('branches', /[^\s*]*\*?/))
        env.put('auth', auth)
        env.put('validate', validate)
        env.put('plan', common)
        env.put('deploy', deploy)
        env.put('runs', runs)
        env.put('approval', o.bool('approval', PROTECTED_TARGETS.contains(target.toLowerCase(Locale.ROOT))))
        env.put('approvers', o.string('approvers'))
        env.put('approvalTimeoutMinutes', o.positiveInt('approvalTimeoutMinutes', 60))
        return env
    }

    /** Exact match, or prefix match when the pattern ends with '*'. */
    @NonCPS
    static boolean matches(String pattern, String branch) {
        if (!branch || !pattern) {
            return false
        }
        if (pattern.endsWith('*')) {
            return branch.startsWith(pattern.substring(0, pattern.length() - 1))
        }
        return pattern == branch
    }

    /**
     * Multibranch jobs set BRANCH_NAME. In plain pipeline jobs the Git plugin
     * only returns GIT_BRANCH from {@code checkout}.
     */
    @NonCPS
    static String branchName(String branchName, String gitBranch, Object scmVars = null) {
        if (branchName) {
            return branchName
        }
        if (!gitBranch && scmVars instanceof Map) {
            gitBranch = ((Map) scmVars).get('GIT_BRANCH')?.toString()
        }
        if (!gitBranch) {
            return null
        }
        return gitBranch.replaceFirst(/^(refs\/heads\/|(refs\/remotes\/)?origin\/)/, '')
    }
}
