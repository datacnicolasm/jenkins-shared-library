package org.company

import org.company.core.DatabricksCli
import org.company.core.Json
import org.company.core.Shell
import spock.lang.Specification
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import spock.lang.Unroll

class CoreSpec extends Specification {

    @Rule
    TemporaryFolder tmp = new TemporaryFolder()

    @Unroll
    def "quoting round-trips #arg through a real shell"() {
        expect:
        exec("printf '%s' " + Shell.quote(arg)).out == arg

        where:
        arg << ['plain', '', 'a b', "it's", '$(id)', '`id`', 'a;b|c', '*', 'x"y', 'back\\slash', 'line1\nline2']
    }

    def "csv pairs escape quotes"() {
        expect:
        Shell.csvPair('k', 'a,"b"') == '"k=a,""b"""'
    }

    def "json helpers"() {
        expect:
        Json.parse(' ', []) == []
        Json.parse('null', [:]) == [:]
        Json.parse(Json.write([a: [1]])) == [a: [1]]

        when:
        Json.parse('nope')

        then:
        thrown(IllegalStateException)
    }

    def "raw CLI calls reject unsafe or empty input"() {
        when:
        DatabricksCli.checkRaw(args)

        then:
        thrown(IllegalArgumentException)

        where:
        args << [null, [], ['--debug'], ['jobs', '--debug=true'], ['auth', 'describe', '--sensitive'], [null]]
    }

    def "labels only include command words"() {
        expect:
        DatabricksCli.label(['bundle', 'deploy', '--target', 'x']) == 'databricks bundle deploy'
        DatabricksCli.label(['version', '--output']) == 'databricks version'
    }

    def "preamble runs the CLI without tracing secrets"() {
        given:
        fakeCli('echo "$@"')

        when:
        def r = exec(preamble('cli jobs list'), true, true)

        then:
        r.code == 0
        r.out == 'jobs list\n'
        !r.err.contains('s3cr3t')
    }

    def "preamble requires credentials"() {
        given:
        fakeCli('echo ran')

        when:
        def r = exec(preamble('cli jobs list'), false)

        then:
        r.code == 1
        r.out == ''
        r.err.contains('azureAuth')
    }

    def "preamble reports a missing CLI"() {
        when:
        def r = exec(preamble('cli_offline version'), false)

        then:
        r.code == 127
    }

    @Unroll
    def "lookup maps '#message' to exit #code"() {
        given:
        fakeCli("echo \"${message}\" >&2; exit 1")

        expect:
        exec(preamble('cli_lookup workspace get-status /x')).code == code

        where:
        message                              || code
        "Error: Path (/x) doesn't exist."    || 0
        'Error: RESOURCE_DOES_NOT_EXIST'     || 0
        'Error: PERMISSION_DENIED'           || 1
        'Error: application does not exist'  || 1
    }

    def "lookup returns output on success"() {
        given:
        fakeCli('echo "{}"')

        expect:
        exec(preamble('cli_lookup workspace get-status /x')).out == '{}\n'
    }

    private String preamble(String call) {
        return new File('resources', DatabricksCli.PREAMBLE).text + '\n' + call + '\n'
    }

    private void fakeCli(String body) {
        File f = new File(tmp.root, 'databricks')
        f.text = "#!/bin/sh\n${body}\n"
        f.setExecutable(true)
    }

    private Map exec(String script, boolean auth = true, boolean trace = false) {
        File file = File.createTempFile('script', '.sh')
        file.text = script
        List<String> cmd = ['/bin/sh'] + (trace ? ['-x'] : []) + [file.path]
        ProcessBuilder pb = new ProcessBuilder(cmd)
        Map env = pb.environment()
        env.clear()
        // Only the fake CLI plus the basic tools the preamble needs.
        ['mktemp', 'rm', 'grep', 'cat'].each { tool ->
            File link = new File(tmp.root, tool)
            if (!link.exists()) {
                java.nio.file.Files.createSymbolicLink(link.toPath(),
                    new File(['/usr/bin/', '/bin/'].collect { it + tool }.find { new File(it).exists() }).toPath())
            }
        }
        env.put('PATH', tmp.root.path)
        if (auth) {
            env.putAll([DATABRICKS_HOST: 'h', ARM_CLIENT_ID: 'c', ARM_CLIENT_SECRET: 's3cr3t', ARM_TENANT_ID: 't'])
        }
        Process p = pb.start()
        String out = p.inputStream.text
        String err = p.errorStream.text
        int code = p.waitFor()
        file.delete()
        return [out: out, err: err, code: code]
    }
}
