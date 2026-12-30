package org.company

import org.company.databricks.Jobs
import spock.lang.Unroll

class JobsSpec extends PipelineSpec {

    def "runs a job by id and returns the run"() {
        given:
        outputs['jobs run-now'] = '{"run_id":7,"state":{"result_state":"SUCCESS"}}'

        when:
        def result = run("databricksJob.runNow(jobId: 42, params: [date: '2026-01-01'], timeoutMinutes: 5)")

        then:
        result.run_id == 7
        commands == ['''cli jobs run-now --json '{"job_id":42,"job_parameters":{"date":"2026-01-01"}}' --timeout 5m --output json''']
    }

    def "fails the build when the run failed"() {
        given:
        outputs['jobs run-now'] = '{"run_id":7,"state":{"result_state":"FAILED","state_message":"boom"}}'

        when:
        run("databricksJob.runNow(jobId: '42')")

        then:
        def e = thrown(IllegalStateException)
        e.message.contains('FAILED') && e.message.contains('boom')
    }

    def "finds a job by name and can skip waiting"() {
        given:
        outputs['jobs list'] = '[{"job_id":99}]'
        outputs['jobs run-now'] = '{"run_id":8}'

        expect:
        run("databricksJob.runNow(name: 'nightly', wait: false)").run_id == 8
        commands[0] == 'cli jobs list --name nightly --output json'
        commands[1].contains('--no-wait')
    }

    def "gets and cancels runs"() {
        given:
        outputs['jobs get-run'] = '{"run_id":5}'

        expect:
        run("databricksJob.getRun(5)").run_id == 5

        when:
        run("databricksJob.cancelRun(5)")

        then:
        commands.last() == 'cli jobs cancel-run 5 --no-wait'
    }

    def "requires exactly one matching job"() {
        when:
        Jobs.singleId('x', jobs)

        then:
        thrown(IllegalStateException)

        where:
        jobs << [[], [[job_id: 1], [job_id: 2]]]
    }

    @Unroll
    def "outcome of #run is failure=#failed"() {
        expect:
        (Jobs.failureOf(run) != null) == failed

        where:
        run                                                          || failed
        [status: [termination_details: [code: 'SUCCESS']]]           || false
        [status: [termination_details: [code: 'RUN_EXECUTION_ERROR']]] || true
        [state: [life_cycle_state: 'SKIPPED']]                       || true
        [:]                                                          || true
    }

    def "rejects invalid request #options"() {
        when:
        Jobs.request(options)

        then:
        thrown(IllegalArgumentException)

        where:
        options << [[:], [jobId: 1, name: 'a'], [jobId: 'abc'], [jobId: 1, timeoutMinutes: 0],
                    [jobId: 1, idempotencyToken: 'x' * 65]]
    }
}
