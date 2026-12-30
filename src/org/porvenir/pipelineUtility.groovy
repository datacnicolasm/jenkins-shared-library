package org.porvenir

import com.cloudbees.groovy.cps.NonCPS

/**
 * Generic pipeline helpers. The class keeps the lowercase name used by its callers.
 * It is created without arguments, so it finds the pipeline through the owner of
 * the closure it receives.
 */
class pipelineUtility implements Serializable {

    private static final long serialVersionUID = 1L

    /**
     * Exposes each [var: 'NAME', password: 'value'] as an environment variable
     * inside the block and masks the values in the build log.
     * Requires the Mask Passwords plugin.
     */
    def WithSecretEnv(List pairs, Closure body) {
        def pipeline = ownerOf(body)
        List<String> variables = toEnv(pairs)
        List<Map> masked = toMaskPairs(pairs)
        return pipeline.wrap([$class: 'MaskPasswordsBuildWrapper', varPasswordPairs: masked]) {
            pipeline.withEnv(variables) {
                body()
            }
        }
    }

    @NonCPS
    static Object ownerOf(Closure body) {
        Object owner = body.owner
        while (owner instanceof Closure) {
            owner = ((Closure) owner).owner
        }
        return owner
    }

    @NonCPS
    static List<String> toEnv(List pairs) {
        List<String> result = []
        for (Map pair : toMaskPairs(pairs)) {
            result << (pair.var + '=' + pair.password).toString()
        }
        return result
    }

    @NonCPS
    static List<Map> toMaskPairs(List pairs) {
        if (!pairs) {
            throw new IllegalArgumentException('WithSecretEnv needs at least one variable')
        }
        List<Map> result = []
        for (Object item : pairs) {
            Map pair = (Map) item
            String name = Config.check(pair.var, /[A-Za-z_][A-Za-z0-9_]*/, 'environment variable')
            String value = pair.password == null ? '' : pair.password.toString()
            if (!value || value == 'null') {
                throw new IllegalArgumentException("Empty value for '${name}'".toString())
            }
            // Callers interpolate these values inside double quotes in shell scripts.
            if (value.find(/["$`\\\r\n]/)) {
                throw new IllegalArgumentException("Unsafe characters in '${name}'".toString())
            }
            result << [var: name, password: value]
        }
        return result
    }
}
