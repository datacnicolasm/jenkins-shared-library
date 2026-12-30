package org.company

import com.cloudbees.groovy.cps.NonCPS

/** Runs shell commands on the agent without printing a trace. */
class Shell implements Serializable {

    private static final long serialVersionUID = 1L

    static void run(steps, String command) {
        steps.sh(script: script(command))
    }

    static String output(steps, String command) {
        return steps.sh(script: script(command), returnStdout: true).trim()
    }

    /**
     * The shebang and 'set +x' keep Jenkins from tracing commands.
     * Secrets fetched by KeyVault are exported here, inside the shell only.
     */
    @NonCPS
    static String script(String command) {
        return '''#!/bin/sh
set +x
set -eu
if [ -n "${KEYVAULT_SECRETS_DIR:-}" ]; then
  for file in "$KEYVAULT_SECRETS_DIR"/*; do
    export "$(basename "$file")=$(cat "$file")"
  done
fi
''' + command + '\n'
    }

    /** Joins arguments, quoting each one so the shell treats it literally. */
    @NonCPS
    static String command(List args) {
        return args.collect { quote(it) }.join(' ')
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
