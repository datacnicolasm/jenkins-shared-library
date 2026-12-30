package org.company

import spock.lang.Shared
import spock.lang.Unroll

class DatabricksSpec extends PipelineSpec {

    static final String DEV = '--target dev'

    // Expected values come from the real files.
    @Shared Map config = Config.parse(new File('resources/databricks.json').text).databricks
    @Shared Map azure = Config.parse(new File('resources/azure.json').text)

    def "config defines develop, release and main"() {
        expect:
        config.keySet() == ['develop', 'release', 'main'] as Set
        config.values().every { it.containsKey('host') && it.containsKey('serviceAccount') }
    }

    @Unroll
    def "#environment uses the settings of databricks.#key"() {
        when:
        run("databricks.deploy('${environment}')")

        then:
        trace.contains("vault ${azure.keyVault}".toString())
        envVars.contains("DATABRICKS_HOST=${config[key].host}".toString())
        envVars.contains('DATABRICKS_AUTH_TYPE=azure-client-secret')
        envVars.contains("ARM_TENANT_ID=${azure.tenantId}".toString())
        secretNames.size() == 2
        commands == ["bundle deploy --target ${environment}".toString()]

        where:
        environment | key
        'dev'       | 'develop'
        'qa'        | 'release'
        'prod'      | 'main'
    }

    def "changes in the JSON config change the behavior"() {
        given:
        override('develop', [host: 'https://adb-1.1.azuredatabricks.net', serviceAccount: 'svc-other'])

        when:
        run("databricks.validate('dev')")

        then:
        envVars.contains('DATABRICKS_HOST=https://adb-1.1.azuredatabricks.net')
        secretNames == ['svc-other-client-id', 'svc-other-client-secret']
    }

    @Unroll
    def "serviceAccount '#account' reads the secrets of #prefix"() {
        given:
        override('release', [serviceAccount: account])

        when:
        run("databricks.validate('qa')")

        then:
        secretNames == ["${prefix}-client-id".toString(), "${prefix}-client-secret".toString()]

        where:
        account           || prefix
        ''                || 'databricks-qa'
        'svc-qa'          || 'svc-qa'
        'svc_qa@corp.com' || 'svc-qa-corp-com'
    }

    @Unroll
    def "rejects invalid config #changes before authenticating"() {
        given:
        override('develop', changes)

        when:
        run("databricks.deploy('dev')")

        then:
        thrown(IllegalArgumentException)
        trace.isEmpty()

        where:
        changes << [[host: 'https://evil.example.com'], [serviceAccount: '../x']]
    }

    def "fails when an entry is missing"() {
        given:
        resources['databricks.json'] = '{"databricks": {}}'

        when:
        run("databricks.deploy('dev')")

        then:
        thrown(IllegalStateException)
        trace.isEmpty()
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
                 "pipeline(unknown: 1)", "pipeline(jobs: ['x; rm'])"]
    }

    @Unroll
    def "#branch only deploys #environment"() {
        given:
        jenkins.addEnvVar('BRANCH_NAME', branch)

        when:
        run('databricks.pipeline()')

        then:
        stages == ['Checkout', "Validate ${environment}", "Deploy ${environment}"]*.toString()
        inputs.isEmpty()

        where:
        branch          || environment
        'develop'       || 'dev'
        'release'       || 'qa'
        'release/1.2.0' || 'qa'
    }

    def "main deploys prod after approval"() {
        given:
        jenkins.addEnvVar('BRANCH_NAME', 'main')

        when:
        run("databricks.pipeline(agent: 'linux', bundleDir: 'bundle', testCommand: 'make test', " +
            "approvers: 'release-managers', jobs: ['smoke'])")

        then:
        stages == ['Checkout', 'Test', 'Validate prod', 'Approve prod', 'Deploy prod', 'Run jobs prod']
        commands.last() == 'bundle run smoke --target prod'
        inputs[0].submitter == 'release-managers'
        trace.contains('dir bundle')
        trace.last() == 'deleteDir'
    }

    def "GIT_BRANCH is used when BRANCH_NAME is missing"() {
        given:
        jenkins.addEnvVar('GIT_BRANCH', 'origin/release/2.0')

        when:
        run('databricks.pipeline()')

        then:
        stages.last() == 'Deploy qa'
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

    @Unroll
    def "#branch with change #change only validates"() {
        given:
        jenkins.addEnvVar('BRANCH_NAME', branch)
        if (change) jenkins.addEnvVar('CHANGE_ID', change)

        when:
        run('databricks.pipeline()')

        then:
        stages == ['Checkout', 'Validate dev']

        where:
        branch          | change
        'feature/x'     | null
        'releases'      | null
        'release/'      | null
        'feature/main'  | null
        'main'          | '17'
        'release/1.0'   | '18'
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

    /** Replaces some fields of one entry of databricks.json, in memory only. */
    private void override(String key, Map changes) {
        Map copy = Config.parse(new File('resources/databricks.json').text)
        copy.databricks[key].putAll(changes)
        resources['databricks.json'] = Config.toJson(copy)
    }
}
