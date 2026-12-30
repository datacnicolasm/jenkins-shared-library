package org.porvenir

import com.cloudbees.groovy.cps.Continuable
import com.cloudbees.groovy.cps.CpsTransformer
import com.cloudbees.groovy.cps.Outcome
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import org.codehaus.groovy.control.CompilerConfiguration
import spock.lang.Specification

/**
 * Runs the library through the same CPS transformation Jenkins applies,
 * suspending the program at every shell call.
 */
class CpsSpec extends Specification {

    @Rule
    TemporaryFolder tmp = new TemporaryFolder()

    // Fake Jenkins steps, appended to each script under test. A custom script base
    // class would break assignments to @Field variables from inside closures.
    static final String STEPS = '''
import com.cloudbees.groovy.cps.Continuable
//SOURCE
def getEnv() { org.porvenir.CpsState.env }
def getOut() { org.porvenir.CpsState.out }
def getShared() { org.porvenir.CpsState.shared }
def getLog() { shared.log }
def getSteps() { org.porvenir.CpsState }
def getValuesFromPR(String k) { shared.getValuesFromPR.call(k) }
def libraryResource(String p) { new File('resources', p).text }
def readYaml(Map m) { [FOLDER_DESTINATION_PROJECT: '/Live/project'] }
def readJSON(Map m) { org.porvenir.Config.parse(m.text) }
def sh(String s) { out << s.toString(); null }
def sh(Map m) {
    String cmd = m.script
    out << cmd
    return Continuable.suspend(cmd)
}
def echo(String s) { out << s.toString(); null }
//ERROR
def usernamePassword(Map m) { m }
def withCredentials(List b, Closure c) { c() }
def wrap(Map w, Closure c) { out << 'wrap'; c() }
def withEnv(List e, Closure c) {
    for (String v : e) { binding.setVariable(v.substring(0, v.indexOf('=')), v.substring(v.indexOf('=') + 1)) }
    c()
}
def container(String n, Closure c) { c() }
'''

    static final String DRIVER = '''
def drive() {
    shared.environment.call()
    init()
    databricksOriginConnection()
    databricksDestinationConnection()
    azureService.logout()
    return [root: CONF_ROOT_ARTIFACT, environment: env.environment, out: out]
}
return drive()
'''

    def "library code runs under the CPS transformation"() {
        given:
        // A renamed copy keeps the plainly compiled classes from being reused.
        def config = new CompilerConfiguration()
        config.addCompilationCustomizers(new CpsTransformer())
        config.classpath = renamedSources().absolutePath
        def loader = new GroovyClassLoader(CpsSpec.classLoader, config)
        CpsState.reset()
        ['log', 'getValuesFromPR', 'environment'].each { name ->
            CpsState.shared[name] = compile(loader, name, new File("vars/${name}.groovy").text)
        }
        def c = new Continuable(compile(loader, 'databricks', KnownIssues.repaired() + DRIVER))
        def outcome = new Outcome(null, null)
        int suspensions = 0

        when:
        while (true) {
            outcome = c.run0(outcome)
            if (!c.isResumable()) break
            suspensions++
            outcome = new Outcome(respond(outcome.normal), null)
        }
        def result = outcome.replay()

        then:
        suspensions == 5
        result.root == 'Root'
        result.environment == 'release'
        result.out.count { it == 'wrap' } == 2
        result.out.any { it.contains('token = fake-token') }
        result.out.any { it.contains('FOLDER_DESTINATION_PROJECT: /Live/project') }
    }

    private static Script compile(GroovyClassLoader loader, String name, String source) {
        String error = name == 'log' ? '' : 'def error(String s) { throw new IllegalStateException(s) }'
        String code = STEPS.replace('//ERROR', error).replace('//SOURCE', source)
        return (Script) loader.parseClass(rename(code), "${name}.groovy").newInstance()
    }

    def "every library class is serializable"() {
        expect:
        libraryClasses().every { Serializable.isAssignableFrom(it) }
    }

    private static String rename(String source) {
        return source.replaceAll(/org\.porvenir(?!\.CpsState)/, 'cpscopy.porvenir')
    }

    private File renamedSources() {
        File root = tmp.newFolder('src')
        new File('src').eachFileRecurse(groovy.io.FileType.FILES) { File f ->
            File target = new File(root, f.path.substring(4).replace('org/porvenir', 'cpscopy/porvenir'))
            target.parentFile.mkdirs()
            target.text = rename(f.text)
        }
        return root
    }

    private static List<Class> libraryClasses() {
        def root = new File('src').toPath()
        def classes = []
        new File('src').eachFileRecurse { f ->
            if (f.name.endsWith('.groovy')) {
                classes << Class.forName(root.relativize(f.toPath()).toString()
                    .replace('.groovy', '').replace(File.separator, '.'))
            }
        }
        assert classes
        return classes
    }

    private static String respond(String cmd) {
        if (cmd.contains('mktemp -d')) return '/tmp/fake'
        if (cmd.contains('keyvault secret show')) return 'fake-token'
        return ''
    }
}

class CpsState {
    static Map env, shared
    static List out

    static void error(String s) { throw new IllegalStateException(s) }

    static void reset() {
        env = [BRANCH_NAME: 'release', PR_BODY: 'CONF_ROOT_ARTIFACT=Root']
        shared = [:]
        out = []
    }
}
