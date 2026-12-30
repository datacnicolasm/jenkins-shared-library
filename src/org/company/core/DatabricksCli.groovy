package org.company.core

import com.cloudbees.groovy.cps.NonCPS

/** Runs the Databricks CLI on the Jenkins agent through the {@code sh} step. */
class DatabricksCli implements Serializable {

    private static final long serialVersionUID = 1L

    static final String PREAMBLE = 'org/company/databricks-cli.sh'
    static final int MIN_MAJOR_VERSION = 1

    private static final List<String> BLOCKED_FLAGS = ['--debug', '--sensitive']

    Object steps

    DatabricksCli(Object steps) {
        this.steps = steps
    }

    /** Runs an authenticated command, streaming its output to the build log. */
    void run(List<String> args) {
        steps.sh(script: script('cli', args), label: label(args))
    }

    /** Runs an authenticated command and returns its parsed JSON output. */
    Object json(List<String> args, Object fallback) {
        String out = steps.sh(script: script('cli', withJson(args)), label: label(args), returnStdout: true)
        return Json.parse(out, fallback)
    }

    /** Like {@link #json}, but returns null when the object does not exist. */
    Object lookup(List<String> args) {
        String out = steps.sh(script: script('cli_lookup', withJson(args)), label: label(args), returnStdout: true)
        return Json.parse(out, null)
    }

    /** Returns the installed CLI version, failing when it is too old. */
    String checkVersion() {
        List<String> args = ['version', '--output', 'json']
        String out = steps.sh(script: script('cli_offline', args), label: label(args), returnStdout: true)
        return requireSupported((Map) Json.parse(out, [:]))
    }

    /** Escape hatch for CLI commands the library does not wrap. */
    String raw(List args, boolean capture) {
        List<String> checked = checkRaw(args)
        if (capture) {
            return steps.sh(script: script('cli', checked), label: label(checked), returnStdout: true).trim()
        }
        run(checked)
        return null
    }

    String script(String function, List<String> args) {
        String preamble = steps.libraryResource(PREAMBLE)
        return preamble + '\n' + Shell.command(function, args) + '\n'
    }

    @NonCPS
    static String label(List<String> args) {
        List<String> words = ['databricks']
        for (String arg : args) {
            if (words.size() > 2 || !(arg ==~ /[a-z][a-z0-9-]*/)) {
                break
            }
            words << arg
        }
        return words.join(' ')
    }

    @NonCPS
    static List<String> withJson(List<String> args) {
        List<String> result = new ArrayList<String>(args)
        result.addAll(['--output', 'json'])
        return result
    }

    @NonCPS
    static String requireSupported(Map info) {
        Object major = info.get('Major')
        if (!(major instanceof Number) || ((Number) major).intValue() < MIN_MAJOR_VERSION) {
            throw new IllegalStateException(
                "Databricks CLI ${MIN_MAJOR_VERSION}.x or newer is required, found '${info.get('Version')}'".toString())
        }
        return info.get('Version').toString()
    }

    @NonCPS
    static List<String> checkRaw(List args) {
        if (args == null || args.isEmpty()) {
            throw new IllegalArgumentException('databricks.cli: provide the command arguments as a list')
        }
        List<String> result = []
        for (Object arg : args) {
            if (arg == null) {
                throw new IllegalArgumentException('databricks.cli: arguments must not be null')
            }
            String text = arg.toString()
            for (String flag : BLOCKED_FLAGS) {
                if (text == flag || text.startsWith(flag + '=')) {
                    throw new IllegalArgumentException("databricks.cli: ${flag} is blocked because it can expose credentials".toString())
                }
            }
            result << text
        }
        return result
    }
}
