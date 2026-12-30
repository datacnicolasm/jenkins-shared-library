package org.company.core

import com.cloudbees.groovy.cps.NonCPS

/**
 * Validated, read-only view over the named arguments of a step.
 */
class Options implements Serializable {

    private static final long serialVersionUID = 1L

    private static final String IDENTIFIER = '[A-Za-z0-9_][A-Za-z0-9_.-]*'

    private final String step
    private final Map<String, Object> values

    private Options(String step, Map<String, Object> values) {
        this.step = step
        this.values = values
    }

    /** Wraps {@code raw}, rejecting unknown keys so that typos fail early. */
    @NonCPS
    static Options of(String step, Map raw, List<String> allowed) {
        Map<String, Object> copy = new LinkedHashMap<String, Object>()
        List<String> unknown = []
        (raw ?: [:]).each { k, v ->
            String key = k.toString()
            if (!allowed.contains(key)) {
                unknown << key
            }
            copy.put(key, v)
        }
        if (unknown) {
            throw new IllegalArgumentException(
                "${step}: unknown option(s) ${unknown.join(', ')}. Allowed: ${allowed.join(', ')}".toString())
        }
        return new Options(step, copy)
    }

    @NonCPS
    boolean has(String key) {
        return values.get(key) != null
    }

    @NonCPS
    String string(String key, String fallback = null) {
        Object value = values.get(key)
        if (value == null) {
            return fallback
        }
        if (!(value instanceof CharSequence)) {
            throw invalid(key, 'must be a string')
        }
        String text = value.toString().trim()
        if (!text) {
            throw invalid(key, 'must not be empty')
        }
        return text
    }

    @NonCPS
    String required(String key) {
        String text = string(key)
        if (text == null) {
            throw invalid(key, 'is required')
        }
        return text
    }

    @NonCPS
    String matching(String key, String regex, String hint, String fallback = null) {
        String text = string(key, fallback)
        if (text != null && !(text ==~ regex)) {
            throw invalid(key, hint)
        }
        return text
    }

    /** A bundle target, resource key or similar safe identifier. */
    @NonCPS
    String identifier(String key) {
        required(key)
        return matching(key, IDENTIFIER, 'may only contain letters, digits, "_", "." and "-"')
    }

    @NonCPS
    boolean bool(String key, boolean fallback = false) {
        Object value = values.get(key)
        if (value == null) {
            return fallback
        }
        if (!(value instanceof Boolean)) {
            throw invalid(key, 'must be true or false')
        }
        return (Boolean) value
    }

    @NonCPS
    int positiveInt(String key, int fallback) {
        Object value = values.get(key)
        if (value == null) {
            return fallback
        }
        if (!(value instanceof Integer) || ((Integer) value) <= 0) {
            throw invalid(key, 'must be a positive integer')
        }
        return (Integer) value
    }

    /** A numeric Databricks ID, accepted as a number or a digit string. */
    @NonCPS
    String id(String key, boolean mandatory = true) {
        Object value = values.get(key)
        if (value == null) {
            if (mandatory) {
                throw invalid(key, 'is required')
            }
            return null
        }
        String text = value.toString().trim()
        if (!(text ==~ /[0-9]{1,18}/)) {
            throw invalid(key, 'must be a numeric ID')
        }
        return text
    }

    /** A map of scalar values, normalized to strings. */
    @NonCPS
    Map<String, String> stringMap(String key) {
        Map<String, String> result = new LinkedHashMap<String, String>()
        map(key).each { k, v ->
            String name = k.toString()
            if (!(name ==~ IDENTIFIER)) {
                throw invalid(key, "has an invalid key '${name}'")
            }
            if (!(v instanceof CharSequence || v instanceof Number || v instanceof Boolean)) {
                throw invalid(key, "value for '${name}' must be a string, number or boolean")
            }
            result.put(name, v.toString())
        }
        return result
    }

    @NonCPS
    Map map(String key) {
        Object value = values.get(key)
        if (value == null) {
            return new LinkedHashMap()
        }
        if (!(value instanceof Map)) {
            throw invalid(key, 'must be a map')
        }
        return new LinkedHashMap((Map) value)
    }

    @NonCPS
    List list(String key) {
        Object value = values.get(key)
        if (value == null) {
            return new ArrayList()
        }
        if (!(value instanceof List)) {
            throw invalid(key, 'must be a list')
        }
        return new ArrayList((List) value)
    }

    @NonCPS
    List<String> stringList(String key, String regex = /[^\r\n]+/) {
        List<String> result = []
        for (Object item : list(key)) {
            if (!(item instanceof CharSequence) || !(item.toString() ==~ regex)) {
                throw invalid(key, "has an invalid entry '${item}'")
            }
            result << item.toString()
        }
        return result
    }

    @NonCPS
    List<String> identifierList(String key) {
        return stringList(key, IDENTIFIER)
    }

    /** Copies the given keys that are present into a new map. */
    @NonCPS
    Map<String, Object> pick(List<String> keys) {
        Map<String, Object> result = new LinkedHashMap<String, Object>()
        for (String key : keys) {
            if (has(key)) {
                result.put(key, values.get(key))
            }
        }
        return result
    }

    @NonCPS
    IllegalArgumentException invalid(String key, String message) {
        return new IllegalArgumentException("${step}: option '${key}' ${message}".toString())
    }
}
