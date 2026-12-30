package org.company

import com.lesfurets.jenkins.unit.BasePipelineTest
import com.lesfurets.jenkins.unit.global.lib.LibraryConfiguration
import com.lesfurets.jenkins.unit.global.lib.ProjectSource
import spock.lang.Specification

/** Loads this repository as a shared library with mocked Jenkins steps. */
abstract class PipelineSpec extends Specification {

    BasePipelineTest jenkins
    List<String> commands = []   // Databricks CLI calls
    List<String> trace = []      // Ordered events
    List<String> envVars = []
    List<String> secretNames = []
    List<Map> inputs = []
    Map<String, String> outputs = ['version': '{"Major":1,"Version":"1.34.0"}']
    Map<String, String> resources = [:]

    def setup() {
        jenkins = new BasePipelineTest() {}
        jenkins.setUp()
        def h = jenkins.helper
        h.registerSharedLibrary(LibraryConfiguration.library()
            .name('shared').defaultVersion('main').allowOverride(true).implicit(true)
            .targetPath('build/libs-under-test').retriever(ProjectSource.projectSource('.')).build())

        h.registerAllowedMethod('libraryResource', [String]) { String p -> resources[p] ?: new File('resources', p).text }
        h.registerAllowedMethod('sh', [Map]) { Map m -> this.fakeSh(m) }
        h.registerAllowedMethod('sh', [String]) { String s -> trace << s; null }
        h.registerAllowedMethod('echo', [String]) { String s -> }
        h.registerAllowedMethod('error', [String]) { String s -> throw new IllegalStateException(s) }
        h.registerAllowedMethod('usernamePassword', [Map]) { Map m -> m }
        h.registerAllowedMethod('withCredentials', [List, Closure]) { List b, Closure c -> c() }
        h.registerAllowedMethod('withEnv', [List, Closure]) { List e, Closure c ->
            envVars.addAll(e)
            if (!e[0].startsWith('DATABRICKS_HOST')) return c()
            trace << 'auth+'
            try { return c() } finally { trace << 'auth-' }
        }
        h.registerAllowedMethod('dir', [String, Closure]) { String d, Closure c -> trace << "dir ${d}".toString(); c() }
        h.registerAllowedMethod('node', [String, Closure]) { String n, Closure c -> trace << "node ${n}".toString(); c() }
        h.registerAllowedMethod('stage', [String, Closure]) { String s, Closure c -> trace << "stage ${s}".toString(); c() }
        h.registerAllowedMethod('timeout', [Map, Closure]) { Map m, Closure c -> c() }
        h.registerAllowedMethod('input', [Map]) { Map m -> inputs << m; trace << 'input'; null }
        h.registerAllowedMethod('checkout', [Object]) { Object s -> null }
        h.registerAllowedMethod('deleteDir', []) { trace << 'deleteDir' }
        jenkins.binding.setVariable('scm', [scm: true])
    }

    def fakeSh(Map m) {
        String script = m.script
        if (script.endsWith('mktemp -d\n')) return '/tmp/fake'
        def vault = script =~ /https:\/\/([a-z0-9-]+)\.vault\.azure\.net/
        if (vault.find()) trace << "vault ${vault.group(1)}".toString()
        (script =~ /vault\.azure\.net\/secrets\/([A-Za-z0-9-]+)/).each { secretNames << it[1] }
        def match = script =~ ~'databricks (.*?)( 2>.*)?\n'
        if (!match.find()) return null
        String cmd = match.group(1)
        commands << cmd
        trace << cmd
        String key = outputs.keySet().find { cmd.startsWith(it) }
        return m.returnStdout ? (key ? outputs[key] : '') : null
    }

    def run(String code) {
        jenkins.runScript(jenkins.loadInlineScript("result = { ${code} }()"))
        return jenkins.binding.getVariable('result')
    }

    List<String> getStages() {
        trace.findAll { it.startsWith('stage ') }*.substring(6)
    }
}
