package org.porvenir

import com.cloudbees.groovy.cps.NonCPS

/** Maps Git branches to environments using resources/pipeline.json. */
class Environment implements Serializable {

    private static final long serialVersionUID = 1L

    /**
     * Sets env.environment from the branch being deployed (the target of a pull
     * request) and env.branch from the branch the change comes from.
     */
    static String init(pipeline) {
        Map config = Config.load(pipeline, 'pipeline')
        String current = pipeline.env['BRANCH_NAME']
        String target = pipeline.env['CHANGE_TARGET']
        String source = pipeline.env['CHANGE_BRANCH']
        String environment = resolve((Map) config.environments, target ?: current)
        String branch = source ?: current
        pipeline.env['environment'] = environment
        pipeline.env['branch'] = branch
        pipeline.echo("Environment: ${environment} (${label(config, environment)}), branch: ${branch}".toString())
        return environment
    }

    @NonCPS
    static String label(Map config, String environment) {
        return ((Map) Config.entry(config, 'environments', environment)).name ?: environment
    }

    /** A rule ending in '*' matches a prefix; any other rule must match exactly. */
    @NonCPS
    static String resolve(Map environments, String branch) {
        if (branch) {
            for (Map.Entry entry : environments.entrySet()) {
                for (Object item : (List) ((Map) entry.value).branches) {
                    String rule = item.toString()
                    boolean matches = rule.endsWith('*') ?
                        branch.startsWith(rule.substring(0, rule.length() - 1)) : branch == rule
                    if (matches) {
                        return entry.key.toString()
                    }
                }
            }
        }
        throw new IllegalArgumentException("No environment configured for branch '${branch}'".toString())
    }
}
