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
import org.company.auth.AzureAuth
import org.company.core.DatabricksCli
import org.company.databricks.*
import org.company.pipeline.DatabricksPipeline

class FakeSteps implements Serializable {
    Map env = [:]
    Map scm = [:]
    List<String> log = []
    def libraryResource(String p) { '#!/bin/sh' }
    def sh(Map m) {
        String cmd = m.script.trim().readLines().last()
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
    def checkout(Object s) { [GIT_BRANCH: 'origin/main'] }
    def deleteDir() { log << 'deleteDir' }
}

def s = new FakeSteps()
def auth = [host: 'https://adb-1.2.azuredatabricks.net', credentialsId: 'sp', tenantId: 't']
new DatabricksPipeline(s).start([bundleDir: 'b', testCommand: 'make test',
    environments: [auth + [target: 'prod', branches: ['main'], runJobs: ['a', [key: 'b', params: [x: 1]]]]]])
new DatabricksPipeline(s).start([environments: [auth + [target: 'dev']]])
def r = new AzureAuth(s).authenticate(auth) {
    new Bundle(s).summary([target: 'dev', dir: 'b'])
    new Jobs(s).runNow([name: 'nightly'])
    new Workspace(s).importDir([source: 'a', target: '/Shared/a'])
    new Workspace(s).syncRepo([url: 'https://github.com/a/b', path: '/Repos/new', branch: 'main'])
    new Workspace(s).syncRepo([url: 'https://github.com/a/b', path: '/Repos/old', branch: 'main'])
    new DatabricksCli(s).raw(['clusters', 'list'], true)
}
return [result: r, log: s.log]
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
        def c = parent.loadClass(Continuable.name).newInstance(loader.parseClass(HARNESS).newInstance())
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
        result.result == 'ok'
        result.log.contains('input')
        result.log.contains('cli repos update 5 --branch main')
        result.log.contains('cli repos update 6 --branch main')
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
        assert classes.size() >= 10
        return classes
    }

    private static String respond(String cmd) {
        if (cmd.contains('version')) return '{"Major":1,"Version":"1.34.0"}'
        if (cmd.contains('jobs list')) return '[{"job_id":1}]'
        if (cmd.contains('run-now')) return '{"run_id":2,"state":{"result_state":"SUCCESS"}}'
        if (cmd.contains('get-status /Repos/new')) return ''
        if (cmd.contains('get-status')) return '{"object_id":6}'
        if (cmd.contains('repos create')) return '{"id":5}'
        if (cmd.contains('repos get')) return '{"url":"https://github.com/a/b"}'
        if (cmd.contains('clusters')) return 'ok\n'
        return '{}'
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
