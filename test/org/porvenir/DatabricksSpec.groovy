package org.porvenir

import spock.lang.Shared
import spock.lang.Unroll

/** Exercises vars/databricks.groovy with the known defects repaired in a temporary copy. */
class DatabricksSpec extends PipelineSpec {

    @Shared Map config = Config.parse(new File('resources/databricks.json').text).databricks
    @Shared Map azure = Config.parse(new File('resources/azure.json').text)
    @Shared Map secrets = [develop: 'KV-DEVOPS-AZU-DATABRICKS-PT', release: 'KV-DEVOPS-AZU-DATABRICKS-QA',
                           main: 'KV-DEVOPS-AZU-DATABRICKS-PRD']

    def "config defines develop, release and main"() {
        expect:
        config.keySet() == ['develop', 'release', 'main'] as Set
        config.values().every { it.containsKey('host') && it.containsKey('serviceAccount') }
    }

    @Unroll
    def "init on #branch reads the #origin and #target tokens"() {
        given:
        env(BRANCH_NAME: branch)

        when:
        def d = run('environment(); databricks.init(); databricks')

        then:
        trace == ['yaml Jenkinsfile.yaml', 'container azcli',
                  "credentials ${azure.accounts['PORV-PRD'].credentialsId}".toString(), 'az login',
                  "secret ${azure.keyVaults.DEVOPS}/${secrets[origin]}".toString(),
                  "secret ${azure.keyVaults.DEVOPS}/${secrets[target]}".toString()]
        d.originKey == origin
        d.targetKey == target
        d.originEnvironmentToken == "fake-${secrets[origin]}"
        d.databricksTargetDetails.host == config[target].host
        d.DEPLOY_DATABRICKS_SA_NAME == config[target].serviceAccount
        d.CONF_FOLDER_DESTINATION_NAME == '/Live/project'
        d.CONF_ROOT_ARTIFACT == 'Live'
        d.ORIGIN_DATABRICKS_JOB_EXPAND_TASKS == 'true'
        commands.any { it.contains('mkdir -p DatabricksFiles') }

        where:
        branch    | origin    | target
        'develop' | 'develop' | 'develop'
        'release' | 'develop' | 'release'
        'main'    | 'release' | 'main'
    }

    @Unroll
    def "source branch #source selects origin config #origin"() {
        given:
        env(BRANCH_NAME: 'PR-1', CHANGE_BRANCH: source, CHANGE_TARGET: 'main')

        when:
        def d = run('environment(); databricks.init(); databricks')

        then:
        d.databricksOriginDetails.host == config[origin].host

        where:
        source          | origin
        'develop'       | 'develop'
        'release'       | 'release'
        'hotfix/1'      | 'release'
        'fix-release/1' | 'release'
        'feature/x'     | 'develop'
    }

    def "init copies values from the pull request body"() {
        given:
        env(BRANCH_NAME: 'release', PR_BODY: '''
CONF_ROOT_ARTIFACT=Root
CONF_COMPONENTS_EXCLUDE_LIST=["WORKSPACE"]
ORIGIN_DATABRICKS_JOB_EXPAND_TASKS=false
ORIGIN_DATABRICKS_JOBS_LIST_TO_DEPLOY=["load"]
''')

        when:
        def d = run('environment(); databricks.init(); databricks')

        then:
        d.CONF_ROOT_ARTIFACT == 'Root'
        d.CONF_COMPONENTS_EXCLUDE_LIST == '["WORKSPACE"]'
        d.ORIGIN_DATABRICKS_JOB_EXPAND_TASKS == 'false'
        d.ORIGIN_DATABRICKS_JOBS_LIST_TO_DEPLOY == '["load"]'
        d.ORIGIN_DATABRICKS_VOLUMES_LIST_TO_DEPLOY == ''
    }

    def "a destination outside /Live/ stops the build"() {
        given:
        env(BRANCH_NAME: 'develop')
        yaml = [FOLDER_DESTINATION_PROJECT: '/Users/me']

        when:
        run('environment(); databricks.init()')

        then:
        def e = thrown(IllegalStateException)
        e.message.contains('EJEN002')
    }

    def "an empty Jenkinsfile.yaml reports EJEN001"() {
        given:
        env(BRANCH_NAME: 'develop')
        yaml = null

        when:
        run('environment(); databricks.init()')

        then:
        def e = thrown(IllegalStateException)
        logs.any { it.contains('EJEN001') }
        e.message.contains('NullPointerException caught during initialization')
    }

    def "connections write masked credentials to .databrickscfg"() {
        given:
        env(BRANCH_NAME: 'release')

        when:
        def d = run('environment(); databricks.init(); databricks')
        syncFields(d)
        d.databricksOriginConnection()
        d.databricksDestinationConnection()

        then:
        envVars == ["DATABRICKS_ORIGIN_HOST=${config.release.host}".toString(),
                    "DATABRICKS_ORIGIN_TOKEN=fake-${secrets.develop}".toString(),
                    "DATABRICKS_ORIGIN_HOST=${config.release.host}".toString(),
                    "DATABRICKS_ORIGIN_TOKEN=fake-${secrets.release}".toString()]
        masked*.password.contains("fake-${secrets.release}".toString())
        commands.last().contains("token = fake-${secrets.release}\" >> /root/.databrickscfg_dir/.databrickscfg")
    }
}
