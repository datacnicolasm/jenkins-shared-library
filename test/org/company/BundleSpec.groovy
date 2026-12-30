package org.company

import org.company.databricks.Bundle
import spock.lang.Unroll

class BundleSpec extends PipelineSpec {

    @Unroll
    def "#call runs '#expected'"() {
        when:
        run("databricksBundle.${call}")

        then:
        commands == ["cli ${expected}".toString()]

        where:
        call                                                          || expected
        "validate(target: 'dev', strict: true)"                       || 'bundle validate --target dev --strict'
        "plan(target: 'dev', select: ['jobs.*'])"                     || "bundle plan --target dev --select 'jobs.*'"
        "deploy(target: 'prod', autoApprove: true, failOnActiveRuns: true)" || 'bundle deploy --target prod --auto-approve --fail-on-active-runs'
        "deploy(target: 'dev', vars: [n: 3])"                         || "bundle deploy --target dev '--var=\"n=3\"'"
        "runJob(target: 'dev', key: 'etl', params: [d: 'a,b'], only: ['+t1'])" || "bundle run etl --target dev --only +t1 -- --d=a,b"
        "runJob(target: 'dev', key: 'etl', noWait: true)"             || 'bundle run etl --target dev --no-wait'
        "destroy(target: 'dev', confirm: true)"                       || 'bundle destroy --target dev --auto-approve'
    }

    def "runs inside the bundle directory"() {
        when:
        run("databricksBundle.deploy(target: 'dev', dir: 'bundles/sales')")

        then:
        trace == ['dir bundles/sales', 'cli bundle deploy --target dev']
    }

    def "summary returns parsed JSON"() {
        given:
        outputs['bundle summary'] = '{"bundle":{"name":"sales"}}'

        expect:
        run("databricksBundle.summary(target: 'dev', dir: 'b')").bundle.name == 'sales'
        commands == ['cli bundle summary --target dev --output json']
    }

    @Unroll
    def "rejects #action #options"() {
        when:
        Bundle.build(action, options)

        then:
        thrown(IllegalArgumentException)

        where:
        action     | options
        'deploy'   | [:]
        'deploy'   | [target: 'dev; rm -rf /']
        'deploy'   | [target: '--force']
        'deploy'   | [target: 'dev', autoapprove: true]
        'deploy'   | [target: 'dev', force: 'yes']
        'deploy'   | [target: 'dev', vars: [a: [1]]]
        'runJob'   | [target: 'dev']
        'destroy'  | [target: 'dev']
    }
}
