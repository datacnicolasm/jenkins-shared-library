package org.company.core

import com.cloudbees.groovy.cps.NonCPS

/** Builds POSIX shell command lines. */
class Shell implements Serializable {

    private static final long serialVersionUID = 1L

    /** Quotes one argument so the shell treats it literally. */
    @NonCPS
    static String quote(Object arg) {
        if (arg == null) {
            throw new IllegalArgumentException('Shell argument must not be null')
        }
        String text = arg.toString()
        if (text.indexOf('\u0000') >= 0) {
            throw new IllegalArgumentException('Shell argument must not contain NUL characters')
        }
        if (text ==~ /[A-Za-z0-9_\/.,:=@%+-]+/) {
            return text
        }
        return "'" + text.replace("'", "'\"'\"'") + "'"
    }

    @NonCPS
    static String command(String program, List args) {
        List<String> parts = [program]
        for (Object arg : args) {
            parts << quote(arg)
        }
        return parts.join(' ')
    }

    /** Encodes key=value as one CSV field, as pflag string-slice flags expect. */
    @NonCPS
    static String csvPair(String key, String value) {
        return '"' + (key + '=' + value).replace('"', '""') + '"'
    }
}
