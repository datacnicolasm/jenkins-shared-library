package org.company

import com.lesfurets.jenkins.unit.BasePipelineTest
import com.lesfurets.jenkins.unit.global.lib.LibraryConfiguration
import com.lesfurets.jenkins.unit.global.lib.ProjectSource
import spock.lang.Specification

/** Base spec that loads this repository as an implicit shared library. */
abstract class PipelineSpec extends Specification {

    static final Map AUTH = [host: 'https://adb-123.4.azuredatabricks.net', credentialsId: 'sp-dev', tenantId: 'tenant-1']

    BasePipelineTest jenkins
    /** CLI invocations, without the preamble. */
    List<String> commands = []
    /** Ordered trace of relevant steps. */
    List<String> trace = []
    List<Map> bindings = []
    List<String> envVars = []
    List<Map> inputs = []
    /** Prefix of a command mapped to its stdout. */
    Map<String, String> outputs = ['version': '{"Major":1,"Version":"1.34.0"}']

    def setup() {
        jenkins = new BasePipelineTest() {}
        jenkins.setUp()
        def h = jenkins.helper
        h.registerSharedLibrary(LibraryConfiguration.library()
            .name('shared').defaultVersion('main').allowOverride(true).implicit(true)
            .targetPath('build/libs-under-test').retriever(ProjectSource.projectSource('.')).build())

        h.registerAllowedMethod('libraryResource', [String]) { String p -> new File('resources', p).text }
        h.registerAllowedMethod('sh', [Map]) { Map m ->
            String cmd = m.script.toString().trim().readLines().last()
            commands << cmd
            trace << cmd
            String key = outputs.keySet().find { cmd.replaceFirst(/^cli(_offline|_lookup)? /, '').startsWith(it) }
            return m.returnStdout ? (key ? outputs[key] : '') : null
        }
        h.registerAllowedMethod('echo', [String]) { String s -> }
        h.registerAllowedMethod('error', [String]) { String s -> throw new IllegalStateException(s) }
        ['usernamePassword', 'string', 'azureServicePrincipal'].each { type ->
            h.registerAllowedMethod(type, [Map]) { Map m -> [type: type] + m }
        }
        h.registerAllowedMethod('withCredentials', [List, Closure]) { List b, Closure c ->
            bindings.addAll(b)
            trace << 'auth+'
            try { return c() } finally { trace << 'auth-' }
        }
        h.registerAllowedMethod('withEnv', [List, Closure]) { List e, Closure c -> envVars.addAll(e); c() }
        h.registerAllowedMethod('dir', [String, Closure]) { String d, Closure c -> trace << "dir ${d}".toString(); c() }
        h.registerAllowedMethod('node', [String, Closure]) { String n, Closure c -> trace << "node ${n}".toString(); c() }
        h.registerAllowedMethod('stage', [String, Closure]) { String s, Closure c -> trace << "stage ${s}".toString(); c() }
        h.registerAllowedMethod('timeout', [Map, Closure]) { Map m, Closure c -> c() }
        h.registerAllowedMethod('input', [Map]) { Map m -> inputs << m; trace << 'input'; null }
        h.registerAllowedMethod('checkout', [Object]) { Object s -> trace << 'checkout' }
        h.registerAllowedMethod('deleteDir', []) { trace << 'deleteDir' }
        jenkins.binding.setVariable('scm', [scm: true])
    }

    /** Runs a snippet as a Jenkinsfile and returns its result. */
    def run(String code) {
        jenkins.binding.setVariable('auth', new LinkedHashMap(AUTH))
        jenkins.runScript(jenkins.loadInlineScript("result = { ${code} }()"))
        return jenkins.binding.getVariable('result')
    }

    List<String> getStages() {
        return trace.findAll { it.startsWith('stage ') }*.substring(6)
    }
}
