package org.porvenir

import com.cloudbees.groovy.cps.NonCPS

/** Runs shell commands on the agent without printing a trace. */
class Shell implements Serializable {

    private static final long serialVersionUID = 1L

    static void run(pipeline, String command) {
        pipeline.sh(script: script(command))
    }

    static String output(pipeline, String command) {
        return pipeline.sh(script: script(command), returnStdout: true).trim()
    }

    /** The shebang and 'set +x' keep Jenkins from tracing commands. */
    @NonCPS
    static String script(String command) {
        return '#!/bin/sh\nset +x\nset -eu\numask 077\n' + command + '\n'
    }

    @NonCPS
    static String quote(Object arg) {
        String text = arg.toString()
        if (text ==~ /[A-Za-z0-9_\/.,:=@%+-]+/) {
            return text
        }
        return "'" + text.replace("'", "'\"'\"'") + "'"
    }
}
