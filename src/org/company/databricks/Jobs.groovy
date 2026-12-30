package org.company.databricks

import com.cloudbees.groovy.cps.NonCPS
import org.company.core.DatabricksCli
import org.company.core.Json
import org.company.core.Options

/** Lakeflow Jobs that already exist in the workspace. */
class Jobs implements Serializable {

    private static final long serialVersionUID = 1L

    static final int DEFAULT_TIMEOUT_MINUTES = 60

    Object steps
    DatabricksCli cli

    Jobs(Object steps) {
        this.steps = steps
        this.cli = new DatabricksCli(steps)
    }

    /** Triggers a run and, unless {@code wait: false}, fails the build if it did not succeed. */
    Map runNow(Map options) {
        Map<String, Object> req = request(options)
        String jobId = req.jobId ?: findId((String) req.name)
        Map run = (Map) cli.json(runNowArgs(jobId, req), [:])
        if (req.awaitResult) {
            String failure = failureOf(run)
            if (failure) {
                steps.error(failure)
            }
        }
        return run
    }

    String findId(String name) {
        List jobs = (List) cli.json(listArgs(name), [])
        return singleId(name, jobs)
    }

    Map getRun(Object runId) {
        return (Map) cli.json(['jobs', 'get-run', id('getRun', runId)], [:])
    }

    void cancelRun(Object runId) {
        cli.run(['jobs', 'cancel-run', id('cancelRun', runId), '--no-wait'])
    }

    @NonCPS
    static Map<String, Object> request(Map options) {
        Options o = Options.of('databricksJob.runNow', options,
            ['jobId', 'name', 'params', 'wait', 'timeoutMinutes', 'idempotencyToken'])
        String jobId = o.id('jobId', false)
        String name = o.string('name')
        if ((jobId == null) == (name == null)) {
            throw o.invalid('jobId', "or 'name' is required (exactly one)")
        }
        Map<String, Object> req = new LinkedHashMap<String, Object>()
        req.put('jobId', jobId)
        req.put('name', name)
        req.put('params', o.stringMap('params'))
        req.put('awaitResult', o.bool('wait', true))
        req.put('timeoutMinutes', o.positiveInt('timeoutMinutes', DEFAULT_TIMEOUT_MINUTES))
        req.put('idempotencyToken', o.matching('idempotencyToken', /.{1,64}/, 'must have at most 64 characters'))
        return req
    }

    @NonCPS
    static List<String> runNowArgs(String jobId, Map req) {
        Map<String, Object> body = new LinkedHashMap<String, Object>()
        body.put('job_id', Long.valueOf(jobId))
        if (req.params) {
            body.put('job_parameters', req.params)
        }
        if (req.idempotencyToken) {
            body.put('idempotency_token', req.idempotencyToken)
        }
        // The CLI rejects positional arguments when --json is used.
        List<String> args = ['jobs', 'run-now', '--json', Json.write(body)]
        if (req.awaitResult) {
            args.addAll(['--timeout', req.timeoutMinutes.toString() + 'm'])
        } else {
            args << '--no-wait'
        }
        return args
    }

    /** The CLI exits 0 even when the run failed, so the result is checked here. */
    @NonCPS
    static String failureOf(Map run) {
        Map state = (Map) (run.get('state') ?: [:])
        Map status = (Map) (run.get('status') ?: [:])
        Map details = (Map) (status.get('termination_details') ?: [:])
        Object result = state.get('result_state') ?: details.get('code')
        if (result == 'SUCCESS') {
            return null
        }
        Object outcome = result ?: state.get('life_cycle_state') ?: status.get('state') ?: 'UNKNOWN'
        Object message = state.get('state_message') ?: details.get('message') ?: ''
        return "Databricks job run ${run.get('run_id')} finished with ${outcome}. ${message} ${run.get('run_page_url') ?: ''}"
            .toString().trim()
    }

    @NonCPS
    static List<String> listArgs(String name) {
        return ['jobs', 'list', '--name', Options.of('databricksJob.findId', [name: name], ['name']).required('name')]
    }

    @NonCPS
    static String singleId(String name, List jobs) {
        if (jobs.isEmpty()) {
            throw new IllegalStateException("No Databricks job named '${name}' was found".toString())
        }
        if (jobs.size() > 1) {
            throw new IllegalStateException("More than one Databricks job is named '${name}'; use jobId".toString())
        }
        return ((Map) jobs[0]).get('job_id').toString()
    }

    @NonCPS
    static String id(String action, Object runId) {
        return Options.of('databricksJob.' + action, [runId: runId], ['runId']).id('runId')
    }
}
