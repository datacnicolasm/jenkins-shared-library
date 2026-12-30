package org.porvenir

import com.cloudbees.groovy.cps.NonCPS

/**
 * Reads 'KEY=value' or 'KEY: value' lines from the body of a pull request.
 * Bullets, backticks and bold markers around the key are ignored.
 */
class PullRequestValues implements Serializable {

    private static final long serialVersionUID = 1L

    /** Returns the value of 'key' in the first non-empty configured variable, or ''. */
    static String get(pipeline, String key) {
        Map config = Config.load(pipeline, 'pipeline')
        String body = ''
        for (Object source : (List) config.pullRequestBodyVariables) {
            String candidate = pipeline.env[source.toString()]
            if (!body && candidate) {
                body = candidate
            }
        }
        return find(body, key)
    }

    @NonCPS
    static String find(String body, String key) {
        if (!body || !key) {
            return ''
        }
        for (String line : body.readLines()) {
            def match = line =~ /^\s*(?:[-*+]\s+)?[`*]*([A-Za-z_][A-Za-z0-9_]*)[`*]*\s*[=:]\s*(.*?)\s*$/
            if (match.matches() && match.group(1) == key) {
                return clean(match.group(2))
            }
        }
        return ''
    }

    @NonCPS
    private static String clean(String value) {
        String text = value
        if (text.startsWith('**')) {
            text = text.substring(2).trim()
        }
        if (text.length() >= 2 && text.startsWith('`') && text.endsWith('`')) {
            text = text.substring(1, text.length() - 1).trim()
        }
        return text
    }
}
