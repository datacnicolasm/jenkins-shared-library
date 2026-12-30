package org.company.databricks

import com.cloudbees.groovy.cps.NonCPS
import org.company.core.DatabricksCli
import org.company.core.Options
import org.company.core.Shell

/** Declarative Automation Bundles (formerly Databricks Asset Bundles). */
class Bundle implements Serializable {

    private static final long serialVersionUID = 1L

    static final List<String> COMMON = ['target', 'dir', 'vars']
    static final String SELECTOR = /[A-Za-z0-9_*][A-Za-z0-9_.*-]*/
    static final String TASK = /\+?[A-Za-z0-9_-]+\+?/

    Object steps
    DatabricksCli cli

    Bundle(Object steps) {
        this.steps = steps
        this.cli = new DatabricksCli(steps)
    }

    void validate(Map options) {
        execute(build('validate', options))
    }

    void plan(Map options) {
        execute(build('plan', options))
    }

    void deploy(Map options) {
        execute(build('deploy', options))
    }

    void runJob(Map options) {
        execute(build('runJob', options))
    }

    Map summary(Map options) {
        Map<String, Object> cmd = build('summary', options)
        List<String> args = (List<String>) cmd.args
        if (cmd.dir) {
            return (Map) steps.dir(cmd.dir) { cli.json(args, [:]) }
        }
        return (Map) cli.json(args, [:])
    }

    void destroy(Map options) {
        execute(build('destroy', options))
    }

    void execute(Map<String, Object> cmd) {
        List<String> args = (List<String>) cmd.args
        if (cmd.dir) {
            steps.dir(cmd.dir) { cli.run(args) }
        } else {
            cli.run(args)
        }
    }

    @NonCPS
    static Map<String, Object> build(String action, Map options) {
        Map<String, List<String>> extra = [
            validate: ['strict'],
            plan    : ['select'],
            deploy  : ['select', 'autoApprove', 'failOnActiveRuns', 'force', 'forceLock'],
            runJob  : ['key', 'params', 'only', 'noWait'],
            summary : ['forcePull'],
            destroy : ['confirm', 'forceLock'],
        ]
        Options o = Options.of('databricksBundle.' + action, options, COMMON + extra.get(action))

        List<String> args = ['bundle', action == 'runJob' ? 'run' : action]
        if (action == 'runJob') {
            args << o.identifier('key')
        }
        // The target is mandatory so that CI never falls back to a default one.
        args.addAll(['--target', o.identifier('target')])
        o.stringMap('vars').each { String k, String v -> args << '--var=' + Shell.csvPair(k, v) }

        switch (action) {
            case 'validate':
                flag(args, o, 'strict', '--strict')
                break
            case 'plan':
                repeat(args, '--select', o.stringList('select', SELECTOR))
                break
            case 'deploy':
                repeat(args, '--select', o.stringList('select', SELECTOR))
                flag(args, o, 'autoApprove', '--auto-approve')
                flag(args, o, 'failOnActiveRuns', '--fail-on-active-runs')
                flag(args, o, 'force', '--force')
                flag(args, o, 'forceLock', '--force-lock')
                break
            case 'runJob':
                repeat(args, '--only', o.stringList('only', TASK))
                flag(args, o, 'noWait', '--no-wait')
                Map<String, String> params = o.stringMap('params')
                if (params) {
                    // Unlike --params, this form keeps commas and quotes intact.
                    args << '--'
                    params.each { String k, String v -> args << '--' + k + '=' + v }
                }
                break
            case 'summary':
                flag(args, o, 'forcePull', '--force-pull')
                break
            case 'destroy':
                if (!o.bool('confirm')) {
                    throw o.invalid('confirm', 'must be true to destroy all resources of the bundle')
                }
                args << '--auto-approve'
                flag(args, o, 'forceLock', '--force-lock')
                break
        }

        Map<String, Object> cmd = new LinkedHashMap<String, Object>()
        cmd.put('dir', o.string('dir'))
        cmd.put('args', args)
        return cmd
    }

    @NonCPS
    private static void flag(List<String> args, Options o, String key, String flag) {
        if (o.bool(key)) {
            args << flag
        }
    }

    @NonCPS
    private static void repeat(List<String> args, String flag, List<String> values) {
        for (String value : values) {
            args.addAll([flag, value])
        }
    }
}
