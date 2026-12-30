package org.porvenir

import com.lesfurets.jenkins.unit.BasePipelineTest
import com.lesfurets.jenkins.unit.global.lib.LibraryConfiguration
import com.lesfurets.jenkins.unit.global.lib.ProjectSource
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import spock.lang.Specification

/** Loads this repository as a shared library with mocked Jenkins steps. */
abstract class PipelineSpec extends Specification {

    @Rule
    TemporaryFolder tmp = new TemporaryFolder()

    BasePipelineTest jenkins
    List<String> commands = []
    List<String> trace = []
    List<String> logs = []
    List<String> envVars = []
    List<Map> masked = []
    Map yaml = [FOLDER_DESTINATION_PROJECT: '/Live/project']

    /** Source of vars/databricks.groovy used by the tests. */
    String databricksSource() {
        return KnownIssues.repaired()
    }

    def setup() {
        File library = KnownIssues.libraryCopy(tmp.newFolder('library'), databricksSource())
        jenkins = new BasePipelineTest() {}
        jenkins.setUp()
        def h = jenkins.helper
        h.registerSharedLibrary(LibraryConfiguration.library()
            .name('shared').defaultVersion('main').allowOverride(true).implicit(true)
            .targetPath(new File(tmp.root, 'libs').path)
            .retriever(ProjectSource.projectSource(library.path)).build())

        h.registerAllowedMethod('libraryResource', [String]) { String p -> new File('resources', p).text }
        h.registerAllowedMethod('sh', [Map]) { Map m -> this.fakeSh(m) }
        h.registerAllowedMethod('sh', [String]) { String s -> commands << s; null }
        h.registerAllowedMethod('echo', [String]) { String s -> logs << s; null }
        h.registerAllowedMethod('error', [String]) { String s -> throw new IllegalStateException(s) }
        jenkins.binding.setVariable('steps', [error: { String s -> throw new IllegalStateException(s) }])
        h.registerAllowedMethod('usernamePassword', [Map]) { Map m -> m }
        h.registerAllowedMethod('withCredentials', [List, Closure]) { List b, Closure c ->
            trace << "credentials ${b[0].credentialsId}".toString(); c()
        }
        h.registerAllowedMethod('wrap', [Map, Closure]) { Map w, Closure c ->
            assert w.$class == 'MaskPasswordsBuildWrapper'
            masked.addAll(w.varPasswordPairs); c()
        }
        h.registerAllowedMethod('withEnv', [List, Closure]) { List e, Closure c ->
            e.each { String v ->
                envVars << v
                int i = v.indexOf('=')
                jenkins.binding.setVariable(v.substring(0, i), v.substring(i + 1))
            }
            c()
        }
        h.registerAllowedMethod('container', [String, Closure]) { String n, Closure c -> trace << "container ${n}".toString(); c() }
        h.registerAllowedMethod('readYaml', [Map]) { Map m -> trace << "yaml ${m.file}".toString(); yaml }
        h.registerAllowedMethod('readJSON', [Map]) { Map m ->
            // Same contract as the Pipeline Utility Steps plugin.
            if (!m.text && !m.file) throw new IllegalArgumentException('At least one of file or text needs to be provided')
            Config.parse(m.text)
        }
    }

    def fakeSh(Map m) {
        String script = m.script
        commands << script
        if (script.contains('mktemp -d')) return '/tmp/fake-az'
        if (script.contains('az login')) trace << 'az login'
        def secret = script =~ /--vault-name (\S+) --name (\S+)/
        if (secret.find()) {
            trace << "secret ${secret.group(1)}/${secret.group(2)}".toString()
            return "\"fake-${secret.group(2)}\"\n".toString()
        }
        return m.returnStdout ? '' : null
    }

    void env(Map<String, String> values) {
        values.each { k, v -> jenkins.addEnvVar(k, v) }
    }

    /** JenkinsPipelineUnit stores @Field assignments made inside closures in the binding. */
    void syncFields(Object script) {
        script.getClass().declaredFields.each { f ->
            if (jenkins.binding.variables.containsKey(f.name)) {
                f.accessible = true
                f.set(script, jenkins.binding.variables[f.name])
            }
        }
    }

    def run(String code) {
        jenkins.runScript(jenkins.loadInlineScript("result = { ${code} }()"))
        return jenkins.binding.getVariable('result')
    }
}
