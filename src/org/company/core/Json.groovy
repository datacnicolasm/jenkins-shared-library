package org.company.core

import com.cloudbees.groovy.cps.NonCPS
import groovy.json.JsonOutput
import groovy.json.JsonSlurperClassic

/** JSON helpers that only produce serializable collections. */
class Json implements Serializable {

    private static final long serialVersionUID = 1L

    /** Parses CLI output; empty output yields {@code fallback}. */
    @NonCPS
    static Object parse(String text, Object fallback = null) {
        if (text == null || text.trim().isEmpty() || text.trim() == 'null') {
            return fallback
        }
        try {
            return new JsonSlurperClassic().parseText(text)
        } catch (RuntimeException e) {
            throw new IllegalStateException('Databricks CLI returned invalid JSON', e)
        }
    }

    @NonCPS
    static String write(Object value) {
        return JsonOutput.toJson(value)
    }
}
