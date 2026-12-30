package org.company

import org.junit.Rule
import org.junit.rules.TemporaryFolder
import spock.lang.Specification
import spock.lang.Unroll

/** Runs the real shell commands with a fake curl standing in for Azure. */
class AzureSpec extends Specification {

    @Rule
    TemporaryFolder tmp = new TemporaryFolder()

    FakeSteps steps

    def setup() {
        File curl = tmp.newFile('curl')
        curl.text = '''#!/bin/sh
echo "$@" >> "$FAKE_DIR/curl-args"
cat >> "$FAKE_DIR/curl-stdin"; echo >> "$FAKE_DIR/curl-stdin"
[ -f "$FAKE_DIR/fail" ] && exit 22
case "$*" in
  *oauth2/v2.0/token*) echo '{"access_token":"fake-token"}' ;;
  *) echo '{"value":"s3cr3t value"}' ;;
esac
'''
        curl.setExecutable(true)
        steps = new FakeSteps(dir: tmp.root)
    }

    def "AzureAuth exposes the service principal from azure.json"() {
        when:
        def result = new AzureAuth(steps).withServicePrincipal { new HashMap(steps.env) }

        then:
        steps.credentialsId == 'azure-service-principal'
        result.AZURE_TENANT_ID == '00000000-0000-0000-0000-000000000000'
        result.AZURE_CLIENT_ID == 'client-id'
        steps.env.isEmpty()
    }

    def "KeyVault makes secrets available only inside the block"() {
        given:
        String seen

        when:
        def result = new KeyVault(steps).withSecrets('kv-example', [API_KEY: 'api-key']) {
            seen = steps.env.KEYVAULT_SECRETS_DIR
            assert !steps.env.AZURE_CLIENT_SECRET
            Shell.output(steps, '[ "$API_KEY" = "s3cr3t value" ] && echo match')
        }

        then:
        result == 'match'
        !new File(seen).exists()
        Shell.output(steps, 'echo "${API_KEY:-none}"') == 'none'
    }

    def "KeyVault reads the default vault from azure.json"() {
        expect:
        new KeyVault(steps).defaultVault() == Config.parse(new File('resources/azure.json').text).keyVault
    }

    def "secrets travel through stdin and never appear in commands"() {
        when:
        new KeyVault(steps).withSecrets('kv-example', [API_KEY: 'api-key']) { }
        String args = new File(tmp.root, 'curl-args').text
        String stdin = new File(tmp.root, 'curl-stdin').text

        then:
        args.contains('https://login.microsoftonline.com/00000000-0000-0000-0000-000000000000/oauth2/v2.0/token')
        args.contains('https://kv-example.vault.azure.net/secrets/api-key?api-version=7.4')
        stdin.contains('client-secret') && stdin.contains('Bearer fake-token')
        ['client-secret', 'fake-token', 's3cr3t'].every { secret ->
            !args.contains(secret) && !steps.scripts.any { it.contains(secret) }
        }
        steps.scripts.every { it.startsWith('#!/bin/sh\nset +x\n') }
    }

    def "temporary files are removed when a request fails"() {
        given:
        tmp.newFile('fail')

        when:
        new KeyVault(steps).withSecrets('kv-example', [API_KEY: 'api-key']) { }

        then:
        thrown(IllegalStateException)
        steps.scripts.last().contains('rm -rf ')
        !new File(steps.scripts.last().readLines().last().replace('rm -rf ', '')).exists()
    }

    @Unroll
    def "KeyVault rejects #vault #secrets"() {
        when:
        new KeyVault(steps).withSecrets(vault, secrets) { }

        then:
        thrown(IllegalArgumentException)
        steps.scripts.isEmpty()

        where:
        vault          | secrets
        'evil.com/x'   | [A: 'b']
        'kv-example'   | [:]
        'kv-example'   | ['a;b': 'b']
        'kv-example'   | [A: '../x']
    }

    @Unroll
    def "quoting keeps #arg literal"() {
        expect:
        Shell.output(steps, Shell.command(['printf', '%s|', arg])) == arg + '|'

        where:
        arg << ['plain', '', 'a b', "it's", '$(id)', 'a;b', '*']
    }

    def "config helpers"() {
        expect:
        Config.parse(Config.toJson([a: 1])) == [a: 1]
        Config.parse('') == null
    }
}

class FakeSteps {
    File dir
    Map<String, String> env = [:]
    List<String> scripts = []
    String credentialsId

    String libraryResource(String name) { new File('resources', name).text }

    def usernamePassword(Map m) { m }

    def withCredentials(List bindings, Closure body) {
        credentialsId = bindings[0].credentialsId
        withEnv(["${bindings[0].usernameVariable}=client-id", "${bindings[0].passwordVariable}=client-secret"], body)
    }

    def withEnv(List vars, Closure body) {
        Map before = new HashMap(env)
        vars.each { String v -> def (k, val) = v.split('=', 2); env[k] = val }
        try { return body() } finally { env = before }
    }

    def sh(Map m) {
        scripts << m.script
        File file = new File(dir, 'script.sh')
        file.text = m.script
        def pb = new ProcessBuilder('/bin/sh', '-x', file.path)
        pb.environment().clear()
        pb.environment().putAll(env + [PATH: dir.path + ':/usr/bin:/bin', FAKE_DIR: dir.path])
        def p = pb.start()
        String out = p.inputStream.text
        String err = p.errorStream.text
        assert !err.contains('client-secret') && !err.contains('s3cr3t')
        if (p.waitFor() != 0) throw new IllegalStateException(err)
        return m.returnStdout ? out : null
    }
}
