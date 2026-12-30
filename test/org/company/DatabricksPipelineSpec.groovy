package org.company

import org.company.pipeline.PipelineConfig
import spock.lang.Unroll

class DatabricksPipelineSpec extends PipelineSpec {

    static final String CONFIG = '''[
        agent: 'linux', bundleDir: 'bundle', testCommand: 'make test',
        environments: [
            auth + [target: 'dev', branches: ['main', 'release/*'], runJobs: ['smoke']],
            auth + [target: 'prod', credentialsId: 'sp-prod', branches: ['main'], approvers: 'leads',
                    runJobs: [[key: 'check', params: [mode: 'fast']]]]
        ]]'''

    def "promotes through every environment of the branch"() {
        given:
        jenkins.addEnvVar('BRANCH_NAME', 'main')

        when:
        run("databricksPipeline(${CONFIG})")

        then:
        stages == ['Checkout', 'Test', 'Validate dev', 'Deploy dev', 'Run jobs dev',
                   'Validate prod', 'Approve prod', 'Deploy prod', 'Run jobs prod']
        commands.contains('make test')
        commands.contains('cli bundle plan --target dev')
        commands.contains('cli bundle run check --target prod -- --mode=fast')
        inputs == [[message: "Deploy to 'prod'?", ok: 'Deploy', submitter: 'leads']]
        bindings*.credentialsId.unique() == ['sp-dev', 'sp-prod']
        trace.last() == 'deleteDir'
    }

    def "CLI calls run inside the credentials scope and approval outside it"() {
        given:
        jenkins.addEnvVar('GIT_BRANCH', 'origin/main')

        when:
        run("databricksPipeline(${CONFIG})")
        boolean inside = false
        trace.each {
            if (it == 'auth+') inside = true
            if (it == 'auth-') inside = false
            if (it.startsWith('cli ')) assert inside
            if (it == 'input' || it == 'make test') assert !inside
        }

        then:
        trace.contains('input')
    }

    def "resolves the branch name"() {
        expect:
        PipelineConfig.branchName(branch, git, scm) == expected

        where:
        branch | git        | scm                          || expected
        'dev'  | 'origin/x' | [GIT_BRANCH: 'origin/y']     || 'dev'
        null   | 'origin/x' | null                         || 'x'
        null   | null       | [GIT_BRANCH: 'origin/rel/1'] || 'rel/1'
        null   | null       | [:]                          || null
    }

    def "unmapped branches only validate"() {
        given:
        jenkins.addEnvVar('BRANCH_NAME', 'feature/x')

        when:
        run("databricksPipeline(${CONFIG})")

        then:
        stages == ['Checkout', 'Test', 'Validate dev']
    }

    def "pull requests never deploy"() {
        given:
        jenkins.addEnvVar('BRANCH_NAME', 'main')
        jenkins.addEnvVar('CHANGE_ID', '17')

        when:
        run("databricksPipeline(${CONFIG})")

        then:
        stages == ['Checkout', 'Test', 'Validate dev']
    }

    def "invalid configuration fails before allocating an agent"() {
        when:
        run('databricksPipeline(environments: [])')

        then:
        thrown(IllegalArgumentException)
        trace.isEmpty()
    }

    def "cleans the workspace when a step fails"() {
        given:
        outputs['version'] = '{"Major":0,"Version":"0.200.0"}'

        when:
        run("databricksPipeline(${CONFIG})")

        then:
        thrown(IllegalStateException)
        trace.last() == 'deleteDir'
    }

    @Unroll
    def "pattern #pattern matches #branch: #expected"() {
        expect:
        PipelineConfig.matches(pattern, branch) == expected

        where:
        pattern      | branch      || expected
        'main'       | 'main'      || true
        'main'       | 'main2'     || false
        'release/*'  | 'release/1' || true
        '*'          | 'any'       || true
        '*'          | null        || false
    }

    def "approval defaults on for production and can be overridden"() {
        expect:
        PipelineConfig.resolve([environments: [AUTH + [target: t] + extra]], 'main', false).validation.approval == expected

        where:
        t      | extra             || expected
        'dev'  | [:]               || false
        'PROD' | [:]               || true
        'prod' | [approval: false] || false
    }

    def "the documented example is valid"() {
        given:
        jenkins.addEnvVar('BRANCH_NAME', 'main')
        def example = new File('docs/examples/Jenkinsfile').readLines().drop(1).join('\n')

        when:
        run(example)

        then:
        stages.contains('Approve prod')
        stages.last() == 'Run jobs prod'
    }

    def "rejects invalid configuration"() {
        when:
        PipelineConfig.resolve(config, 'main', false)

        then:
        thrown(IllegalArgumentException)

        where:
        config << [
            [environments: ['dev']],
            [environments: [AUTH + [target: 'dev'], AUTH + [target: 'dev']]],
            [environments: [AUTH + [target: 'dev']], validationTarget: 'qa'],
            [environments: [[target: 'dev']]],
            [environments: [AUTH + [target: 'dev', runJobs: [[key: 'a', target: 'prod']]]]],
            [environments: [AUTH + [target: 'dev', branches: ['a*b']]]],
        ]
    }
}
