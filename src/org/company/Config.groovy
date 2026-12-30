package org.company

import com.cloudbees.groovy.cps.NonCPS
import groovy.json.JsonOutput
import groovy.json.JsonSlurperClassic

/** Loads JSON configuration from resources/ and validates values. */
class Config implements Serializable {

    private static final long serialVersionUID = 1L

    /** Reads resources/<name>.json, e.g. Config.load(this, 'azure'). */
    static Map load(steps, String name) {
        return (Map) parse(steps.libraryResource(name + '.json'))
    }

    /** JsonSlurperClassic returns serializable maps and lists. */
    @NonCPS
    static Object parse(String json) {
        return json?.trim() ? new JsonSlurperClassic().parseText(json) : null
    }

    @NonCPS
    static String toJson(Object value) {
        return JsonOutput.toJson(value)
    }

    /** Returns the value as text, or fails when it does not match the pattern. */
    @NonCPS
    static String check(Object value, String pattern, String name) {
        String text = value == null ? '' : value.toString()
        if (!(text ==~ pattern)) {
            throw new IllegalArgumentException("Invalid value for '${name}': '${text}'".toString())
        }
        return text
    }
}
