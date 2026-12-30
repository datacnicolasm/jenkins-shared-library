package org.porvenir

import groovy.io.FileType
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import spock.lang.Requires
import spock.lang.Shared
import spock.lang.Specification

/**
 * Checks resources/databricks-scripts.json against scripts/ and runs the scripts
 * the way the manifest describes, with a mocked API.
 */
class ScriptsSpec extends Specification {

    @Rule
    TemporaryFolder tmp = new TemporaryFolder()

    @Shared Map manifest = Config.parse(new File('resources/databricks-scripts.json').text)

    File work
    File log

    def setup() {
        work = tmp.newFolder('work')
        log = new File(tmp.root, 'requests.log')
    }

    def "the manifest lists every entry script"() {
        given:
        Set listed = phases()*.script + [manifest.tokenScript.script] as Set
        Set actual = []
        new File('scripts').eachFileRecurse(FileType.FILES) { f ->
            if (f.name.endsWith('.ps1') && !f.name.contains('Functions')) actual << f.path.substring(8)
        }

        expect:
        listed == actual
    }

    def "the manifest matches the variables and outputs of each script"() {
        expect:
        phases().every { phase ->
            String source = new File('scripts', phase.script).text
            Set declared = (phase.required + phase.optional + (phase.handoffs ?: [])) as Set
            assert declared == envNames(source): phase.script
            phase.optional.every { assert source.contains("'\$($it)'"): "$it in ${phase.script}" }
            (phase.handoffs ?: []).every { assert source.contains("'${manifest.handoffs[it].placeholder}'") }
            true
        }
        envNames(new File('scripts', manifest.tokenScript.script).text) - ['TOKEN_LIFETIME'] ==
            (manifest.tokenScript.required + manifest.tokenScript.optional) as Set
        manifest.components.every { c ->
            String deploy = new File('scripts', c.deploy.script).text
            deploy.contains('$' + manifest.deployParameter) && c.artifacts.every { deploy.contains(it) }
        }
    }

    def "the manifest agrees with vars/databricks.groovy"() {
        given:
        String groovy = KnownIssues.original()
        Set fields = (groovy =~ /@Field def (\w+)/).collect { it[1] } as Set
        Set fromGroovy = phases().collectMany { it.required + it.optional }
            .findAll { it.startsWith('ORIGIN_') || it.startsWith('CONF_') || it == 'DEPLOY_DATABRICKS_SA_NAME' } as Set

        expect:
        fields.containsAll(fromGroovy)
        groovy.contains("scriptsFolder = '${manifest.targetFolder}'")
        groovy.contains("CONF_FOLDER_DATABRICKS_FILES = '${manifest.workFolder}'")
    }

    @Requires({ ScriptsSpec.hasPwsh() })
    def "all components build and deploy in manifest order"() {
        given:
        Map values = baseValues() + [
            ORIGIN_DATABRICKS_CLUSTERS_PERMISSION: '[{"CLUSTER_NAME":"etl","PERMISSION_LEVEL":"CAN_RESTART","PERMISSION_TYPE":"group_name","PERMISSION_LIST":["ops"]}]',
            ORIGIN_DATABRICKS_CLUSTERS_POLICIES_MAXIMUM_AMOUNT_OF_CPUS: '8',
            ORIGIN_DATABRICKS_JOB_RENAME_PARAMETERS: '{"load":{"env":"qa"}}',
        ]

        when:
        manifest.components.each { run(it.build, values) }
        manifest.components.each { run(it.deploy, values, work.absolutePath) }
        Map created = requests().findAll { it.method in ['POST', 'PUT'] }.collectEntries { [(it.path): it.body] }

        then:
        manifest.components.every { c -> c.artifacts.every { new File(work, it).exists() } }
        requests().every { it.host == 'origin.invalid' ? it.auth == 'Bearer origin-token' : it.auth == 'Bearer target-token' }
        created['/api/2.1/unity-catalog/external-locations'].url.contains('@targetacct.')
        created['/api/2.1/unity-catalog/external-locations'].credential_name == 'target-cred'
        created['/api/2.1/unity-catalog/catalogs'].storage_root.contains('@targetacct.')
        created['/api/2.1/unity-catalog/schemas'].name == 'raw'
        created['/api/2.1/unity-catalog/volumes'].name == 'files'
        created['/api/2.0/clusters/create'].policy_id == 'p-target'
        created.containsKey('/api/2.0/libraries/install')
        created.containsKey('/api/2.0/permissions/clusters/c-target')
        created['/api/2.1/jobs/create'].tasks[0].existing_cluster_id == 'c-target'
        created['/api/2.1/jobs/create'].tasks[0].notebook_task.notebook_path == '/Live/project/Live/nb'
        created['/api/2.1/jobs/create'].parameters[0].default == 'qa'
        created['/api/2.0/lakeview/dashboards'].display_name == 'kpis'
    }

    @Requires({ ScriptsSpec.hasPwsh() })
    def "jobs deploy without clusters when CLUSTERS_ID gets its placeholder"() {
        given:
        Map jobs = manifest.components.find { it.name == 'JOBS' }
        new File(work, 'jobs.json').text = '[{"settings":{"name":"solo","tasks":[{"task_key":"t"}]}}]'
        new File(work, 'cluster_policies.json').text = ''

        when:
        run(jobs.deploy, baseValues(), work.absolutePath)

        then:
        requests().any { it.path == '/api/2.1/jobs/create' }
    }

    @Requires({ ScriptsSpec.hasPwsh() })
    def "the token script exchanges service principal credentials"() {
        when:
        String output = pwsh(manifest.tokenScript.script, [TENANT_ID_SP: 'tenant', CLIENT_ID_SP: 'client',
            CLIENT_SECRET_SP: 'secret', DATABRICKS_HOST: 'https://origin.invalid/'])

        then:
        output.contains('isSecret=true]fake-pat')
        requests()[1].body.lifetime_seconds.toString() == '3600'
    }

    private List<Map> phases() {
        manifest.components.collectMany { [it.build, it.deploy] }
    }

    private static Set<String> envNames(String source) {
        (source =~ /[$]env:(\w+)/).collect { it[1] } as Set
    }

    private static Map baseValues() {
        [DATABRICKS_HOST: 'https://origin.invalid', DATABRICKS_ORIGIN_TOKEN: 'origin-token',
         DEPLOY_DATABRICKS_HOST: 'https://target.invalid', DATABRICKS_DESTINATION_TOKEN: 'target-token',
         DEPLOY_DATABRICKS_SA_NAME: 'targetacct', CONF_FOLDER_DESTINATION_NAME: '/Live/project',
         CONF_ROOT_ARTIFACT: 'Live']
    }

    /** Reference for how a caller turns the manifest into environment variables. */
    private String run(Map phase, Map values, String resources = null) {
        Map env = [:]
        phase.required.each { assert values[it]; env[it] = values[it] }
        phase.optional.each { env[it] = values[it] ?: manifest.optionalPlaceholder.replace('{name}', it) }
        (phase.handoffs ?: []).each {
            Map handoff = manifest.handoffs[it]
            File file = new File(work, handoff.file)
            // The scripts store these values as a bare JSON string, which
            // JsonSlurperClassic only accepts inside an array.
            String content = file.exists() ? file.getText('UTF-8').trim() : ''
            env[it] = (content ? Config.parse("[${content}]")[0] : null) ?: handoff.placeholder
        }
        return pwsh(phase.script, env, resources)
    }

    private String pwsh(String script, Map env, String resources = null) {
        List<String> cmd = ['pwsh', '-NoProfile', '-NonInteractive', '-File',
                            new File('test/powershell/Invoke-MockedScript.ps1').absolutePath,
                            '-Script', new File('scripts', script).absolutePath]
        if (resources) cmd += ['-FilePathResources', resources]
        def builder = new ProcessBuilder(cmd).directory(work).redirectErrorStream(true)
        builder.environment().keySet().removeIf { it.contains('DATABRICKS') || it.startsWith('CONF_') || manifest.handoffs.containsKey(it) }
        builder.environment().putAll(env.collectEntries { k, v -> [(k): v.toString()] })
        builder.environment().MOCK_LOG = log.absolutePath
        def process = builder.start()
        String output = process.inputStream.getText('UTF-8')
        assert process.waitFor() == 0: "${script} failed:\n${output}"
        return output
    }

    private List<Map> requests() {
        log.exists() ? log.readLines('UTF-8').findAll().collect { Config.parse(it) } : []
    }

    static boolean hasPwsh() {
        boolean found = System.getenv('PATH').split(File.pathSeparator).any { new File(it, 'pwsh').canExecute() }
        // CI must run these tests; locally they are skipped without PowerShell.
        if (!found && System.getenv('CI')) throw new IllegalStateException('pwsh is required in CI')
        return found
    }
}
