package org.porvenir

import com.cloudbees.groovy.cps.NonCPS
import groovy.json.JsonSlurperClassic

/** Loads JSON configuration from resources/ and validates values. */
class Config implements Serializable {

    private static final long serialVersionUID = 1L

    /** Reads resources/<name>.json, e.g. Config.load(this, 'azure'). */
    static Map load(pipeline, String name) {
        return (Map) parse(pipeline.libraryResource(name + '.json'))
    }

    /** JsonSlurperClassic returns serializable maps and lists. */
    @NonCPS
    static Object parse(String json) {
        return json?.trim() ? new JsonSlurperClassic().parseText(json) : null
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

    /** Returns config[section][key], or fails naming the missing entry. */
    @NonCPS
    static Object entry(Map config, String section, String key) {
        Object value = ((Map) config?.get(section))?.get(key)
        if (value == null) {
            throw new IllegalArgumentException("Missing configuration '${section}.${key}'".toString())
        }
        return value
    }
}
