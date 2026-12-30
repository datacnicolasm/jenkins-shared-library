package org.company

import com.cloudbees.groovy.cps.Continuable
import com.cloudbees.groovy.cps.CpsTransformer
import com.cloudbees.groovy.cps.Outcome
import org.codehaus.groovy.control.CompilerConfiguration
import spock.lang.Specification


/**
 * Runs the library through the same CPS transformation Jenkins applies,
 * suspending and serializing the program at every shell call.
 */
class CpsSpec extends Specification {

    static final String HARNESS = '''
import com.cloudbees.groovy.cps.Continuable

class FakeSteps implements Serializable {
    Map env = [BRANCH_NAME: 'main']
    Map scm = [:]
    List<String> log = []
    def libraryResource(String p) { new File('resources', p).text }
    def sh(String s) { log << s }
    def sh(Map m) {
        String cmd = m.script
        log << cmd
        return Continuable.suspend(cmd)
    }
    def echo(String s) { log << s }
    def error(String s) { throw new IllegalStateException(s) }
    def usernamePassword(Map m) { m }
    def withCredentials(List b, Closure c) { c() }
    def withEnv(List e, Closure c) { c() }
    def dir(String d, Closure c) { c() }
    def node(String n, Closure c) { c() }
    def stage(String s, Closure c) { c() }
    def timeout(Map m, Closure c) { c() }
    def input(Map m) { log << 'input' }
    def checkout(Object s) { [:] }
    def deleteDir() { log << 'deleteDir' }

    def drive() {
// DRIVER
    }
// METHODS
}
return new FakeSteps().drive()
'''

    static final String DRIVER = '''
pipeline(testCommand: 'make test', approvers: 'ops', jobs: ['smoke'])
runBundleJob('dev', 'etl', [a: 1])
runJob('dev', 1)
importDir('dev', 'nb', '/Workspace/app')
syncRepo('dev', 'https://github.com/a/b', '/Repos/new', 'main')
def r = syncRepo('dev', 'https://github.com/a/b', '/Repos/old', 'main')
return [result: r.id, log: log]
'''

    def "library code survives CPS transformation and serialization"() {
        given:
        def config = new CompilerConfiguration()
        config.addCompilationCustomizers(new CpsTransformer())
        config.classpath = new File('src').absolutePath
        // Hide the plainly compiled classes so the CPS-compiled ones are used.
        def jars = System.getProperty('java.class.path').split(File.pathSeparator)
            .findAll { it.endsWith('.jar') }.collect { new File(it).toURI().toURL() } as URL[]
        def parent = new URLClassLoader(jars, ClassLoader.systemClassLoader.parent)
        def loader = new GroovyClassLoader(parent, config)
        def outcomeClass = parent.loadClass(Outcome.name)
        // The methods of vars/databricks.groovy are compiled into FakeSteps,
        // which stands in for the Jenkins pipeline script.
        List lines = new File('vars/databricks.groovy').readLines()
        String imports = lines.findAll { it.startsWith('import ') }.join('\n')
        String methods = lines.findAll { !it.startsWith('import ') }.join('\n')
        String harness = HARNESS.replace('// METHODS', methods).replace('// DRIVER', DRIVER)
        def script = loader.parseClass(imports + '\n' + harness)
        def c = parent.loadClass(Continuable.name).newInstance(script.newInstance())
        def outcome = outcomeClass.newInstance(null, null)
        int suspensions = 0

        when:
        while (true) {
            outcome = c.run0(outcome)
            if (!c.isResumable()) break
            suspensions++
            c = roundTrip(c, loader)
            outcome = outcomeClass.newInstance(respond(outcome.normal), null)
        }
        def result = outcome.replay()

        then:
        suspensions > 10
        result.result == 6
        result.log.contains('input')
        result.log.any { it.contains('bundle run smoke --target prod') }
        result.log.any { it.contains('repos update 5 --branch main') }
        result.log.any { it.contains('repos update 6 --branch main') }
    }

    def "every library class is serializable"() {
        expect:
        libraryClasses().every { Serializable.isAssignableFrom(it) }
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
        assert classes.size() == 4
        return classes
    }

    private static String respond(String cmd) {
        if (cmd.contains('mktemp -d')) return '/tmp/fake'
        if (cmd.contains('databricks version')) return '{"Major":1}'
        if (cmd.contains('run-now')) return '{"run_id":2,"state":{"result_state":"SUCCESS"}}'
        if (cmd.contains('get-status /Repos/new')) return ''
        if (cmd.contains('get-status')) return '{"object_id":6}'
        if (cmd.contains('repos create')) return '{"id":5}'
        if (cmd.contains('repos get')) return '{"id":6,"url":"https://github.com/a/b"}'
        return ''
    }

    private static Object roundTrip(Object o, ClassLoader loader) {
        def bytes = new ByteArrayOutputStream()
        new ObjectOutputStream(bytes).withStream { it.writeObject(o) }
        return new LoaderInputStream(new ByteArrayInputStream(bytes.toByteArray()), loader).readObject()
    }
}

class LoaderInputStream extends ObjectInputStream {
    ClassLoader loader

    LoaderInputStream(InputStream input, ClassLoader loader) {
        super(input)
        this.loader = loader
    }

    @Override
    protected Class resolveClass(ObjectStreamClass desc) {
        Class primitive = [boolean, byte, char, short, int, long, float, double].find { it.name == desc.name }
        return primitive ?: Class.forName(desc.name, false, loader)
    }
}
