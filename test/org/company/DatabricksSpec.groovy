package org.company

import spock.lang.Unroll

class DatabricksSpec extends PipelineSpec {

    static final String DEV = "--target dev '--var=\"catalog=example_dev\"'"

    def "config defines dev, qa and prod"() {
        given:
        def config = Config.parse(new File('resources/databricks.json').text)

        expect:
        config.promotionOrder == ['dev', 'qa', 'prod']
        config.environments.keySet() == ['dev', 'qa', 'prod'] as Set
    }

    def "uses the host and Key Vault of the chosen environment"() {
        when:
        run("databricks.deploy('qa')")

        then:
        trace.contains('vault kv-example-qa')
        envVars.contains('DATABRICKS_HOST=https://adb-2222222222222222.2.azuredatabricks.net')
        envVars.contains('DATABRICKS_AUTH_TYPE=azure-client-secret')
        envVars.contains('ARM_TENANT_ID=00000000-0000-0000-0000-000000000000')
        commands == ["--target qa '--var=\"catalog=example_qa\"'".replace('--target', 'bundle deploy --target')]
    }

    def "changes in the JSON config change the behavior"() {
        given:
        resources['databricks.json'] = new File('resources/databricks.json').text.replace('kv-example-dev', 'kv-other')

        when:
        run("databricks.validate('dev')")

        then:
        trace.contains('vault kv-other')
    }

    @Unroll
    def "#call runs the expected command"() {
        when:
        run("databricks.${call}")

        then:
        commands == [expected]

        where:
        call                                                 || expected
        "validate('dev')"                                    || "bundle validate ${DEV}".toString()
        "plan('dev')"                                        || "bundle plan ${DEV}".toString()
        "runBundleJob('dev', 'etl')"                         || "bundle run etl ${DEV}".toString()
        "runBundleJob('dev', 'etl', [d: 'a,b'])"             || "bundle run etl ${DEV} -- --d=a,b".toString()
    }

    def "runs an existing job"() {
        given:
        outputs['jobs run-now'] = '{"run_id":7,"state":{"result_state":"SUCCESS"}}'

        expect:
        run("databricks.runJob('dev', 42, [date: 'x'])").run_id == 7
        commands[0] == '''jobs run-now --json '{"job_id":42,"job_parameters":{"date":"x"}}' --timeout 60m --output json'''
    }

    def "fails when a job run fails"() {
        given:
        outputs['jobs run-now'] = '{"run_id":7,"state":{"result_state":"FAILED"}}'

        when:
        run("databricks.runJob('dev', 42)")

        then:
        thrown(IllegalStateException)
    }

    def "imports a folder"() {
        when:
        run("databricks.importDir('dev', 'nb', '/Workspace/app')")

        then:
        commands == ['workspace mkdirs /Workspace/app', 'workspace import-dir nb /Workspace/app --overwrite']
    }

    def "creates a missing Git folder"() {
        given:
        outputs['repos create'] = '{"id":11}'
        outputs['repos get'] = '{"id":11}'

        expect:
        run("databricks.syncRepo('dev', 'https://github.com/a/b', '/Repos/b', 'main')").id == 11
        commands.contains('repos update 11 --branch main')
    }

    def "updates an existing Git folder"() {
        given:
        outputs['workspace get-status'] = '{"object_id":12}'
        outputs['repos get'] = '{"id":12,"url":"https://github.com/a/b.git"}'

        when:
        run("databricks.syncRepo('dev', 'https://github.com/a/b', '/Repos/b', 'main')")

        then:
        commands.contains('repos update 12 --branch main')
        !commands.any { it.startsWith('repos create') }
    }

    def "refuses a Git folder of another repository"() {
        given:
        outputs['workspace get-status'] = '{"object_id":12}'
        outputs['repos get'] = '{"id":12,"url":"https://github.com/a/other"}'

        when:
        run("databricks.syncRepo('dev', 'https://github.com/a/b', '/Repos/b', 'main')")

        then:
        thrown(IllegalStateException)
        !commands.any { it.startsWith('repos update') }
    }

    @Unroll
    def "rejects #call before authenticating"() {
        when:
        run("databricks.${call}")

        then:
        thrown(RuntimeException)
        trace.isEmpty()

        where:
        call << ["deploy('test')", "runBundleJob('dev', 'x; rm')", "runJob('dev', 'abc')",
                 "importDir('dev', 'nb', 'relative')", "importDir('dev', 'nb', '/a/../b')",
                 "syncRepo('dev', 'https://u:p@github.com/a/b', '/Repos/b', 'main')",
                 "pipeline(unknown: 1)"]
    }

    def "rejects hosts outside Azure Databricks"() {
        given:
        resources['databricks.json'] = new File('resources/databricks.json').text
            .replace('adb-1111111111111111.1.azuredatabricks.net', 'evil.example.com')

        when:
        run("databricks.deploy('dev')")

        then:
        thrown(IllegalArgumentException)
        trace.isEmpty()
    }

    def "main promotes through dev, qa and prod"() {
        given:
        jenkins.addEnvVar('BRANCH_NAME', 'main')

        when:
        run("databricks.pipeline(agent: 'linux', bundleDir: 'bundle', testCommand: 'make test')")

        then:
        stages == ['Checkout', 'Test',
                   'Validate dev', 'Deploy dev', 'Run jobs dev',
                   'Validate qa', 'Deploy qa', 'Run jobs qa',
                   'Validate prod', 'Approve prod', 'Deploy prod', 'Run jobs prod']
        inputs[0].submitter == 'release-managers'
        trace.contains('dir bundle')
        trace.last() == 'deleteDir'
    }

    def "CLI calls are authenticated; tests and approval are not"() {
        given:
        jenkins.addEnvVar('BRANCH_NAME', 'main')

        when:
        run("databricks.pipeline(testCommand: 'make test')")
        boolean inside = false
        trace.each {
            if (it == 'auth+') inside = true
            if (it == 'auth-') inside = false
            if (it.startsWith('bundle ')) assert inside
            if (it in ['input', 'make test']) assert !inside
        }

        then:
        trace.contains('input')
    }

    def "develop only deploys dev"() {
        given:
        jenkins.addEnvVar('BRANCH_NAME', 'develop')

        when:
        run('databricks.pipeline()')

        then:
        stages == ['Checkout', 'Validate dev', 'Deploy dev', 'Run jobs dev']
    }

    def "other branches and pull requests only validate"() {
        given:
        jenkins.addEnvVar('BRANCH_NAME', branch)
        if (change) jenkins.addEnvVar('CHANGE_ID', change)

        when:
        run('databricks.pipeline()')

        then:
        stages == ['Checkout', 'Validate dev']

        where:
        branch      | change
        'feature/x' | null
        'main'      | '17'
    }

    def "an old CLI fails and the workspace is cleaned"() {
        given:
        outputs['version'] = '{"Major":0}'

        when:
        run('databricks.pipeline()')

        then:
        thrown(IllegalStateException)
        trace.last() == 'deleteDir'
    }

    def "the documented example runs"() {
        given:
        jenkins.addEnvVar('BRANCH_NAME', 'main')

        when:
        run(new File('docs/examples/Jenkinsfile').readLines().drop(1).join('\n'))

        then:
        stages.last() == 'Run jobs prod'
    }
}
