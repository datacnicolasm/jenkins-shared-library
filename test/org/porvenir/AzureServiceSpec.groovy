package org.porvenir

import org.junit.Rule
import org.junit.rules.TemporaryFolder
import org.porvenir.azure.AzureService
import spock.lang.Specification
import spock.lang.Unroll

/** Runs the real shell commands with a fake 'az' standing in for the Azure CLI. */
class AzureServiceSpec extends Specification {

    @Rule
    TemporaryFolder tmp = new TemporaryFolder()

    FakeSteps steps
    Map azure = Config.parse(new File('resources/azure.json').text)

    def setup() {
        File az = tmp.newFile('az')
        az.text = '''#!/bin/sh
echo "$@" >> "$FAKE_DIR/az-args"
echo "$AZURE_CONFIG_DIR" > "$FAKE_DIR/az-dir"
[ -f "$FAKE_DIR/fail" ] && exit 1
case "$1" in
  login)
    for arg in "$@"; do
      case "$arg" in @*) cat "${arg#@}" > "$FAKE_DIR/az-secret" ;; esac
    done ;;
  keyvault) [ -f "$FAKE_DIR/empty" ] || echo 's3cr3t-value' ;;
esac
'''
        az.setExecutable(true)
        steps = new FakeSteps(dir: tmp.root)
    }

    def "login uses the configured account and keeps the secret out of arguments"() {
        when:
        def service = new AzureService(steps, 'PORV-PRD')
        service.login()
        String args = new File(tmp.root, 'az-args').text

        then:
        steps.credentialsId == azure.accounts['PORV-PRD'].credentialsId
        args.contains('login --service-principal --username client-id')
        args.contains("--tenant ${azure.accounts['PORV-PRD'].tenantId}")
        new File(tmp.root, 'az-secret').text == 'client-secret'
        !args.contains('client-secret')
        !new File(service.configDir, 'sp-secret').exists()
        steps.scripts.every { it.startsWith('#!/bin/sh\nset +x\n') }

        cleanup:
        service?.logout()
    }

    def "a configured subscription is selected"() {
        given:
        steps.override = '{"accounts":{"A":{"tenantId":"t","credentialsId":"c","subscriptionId":"sub-1"}},"keyVaults":{}}'

        when:
        def service = new AzureService(steps, 'A')
        service.login()

        then:
        new File(tmp.root, 'az-args').text.contains('account set --subscription sub-1')

        cleanup:
        service?.logout()
    }

    def "secrets come from the vault behind the alias"() {
        given:
        def service = new AzureService(steps, 'PORV-PRD')
        service.login()
        String dir = service.configDir

        when:
        String value = service.getKeyVaultSecret('DEVOPS', 'MY-SECRET')
        service.logout()

        then:
        value == 's3cr3t-value'
        new File(tmp.root, 'az-args').text.contains("--vault-name ${azure.keyVaults.DEVOPS} --name MY-SECRET")
        !steps.scripts.any { it.contains('s3cr3t-value') }
        !new File(dir).exists()
    }

    def "a failed login removes the session folder"() {
        given:
        tmp.newFile('fail')

        when:
        new AzureService(steps, 'PORV-PRD').login()

        then:
        thrown(IllegalStateException)
        !new File(new File(tmp.root, 'az-dir').text.trim()).exists()
    }

    def "unknown accounts and missing login fail"() {
        when:
        new AzureService(steps, 'OTHER').login()

        then:
        thrown(IllegalArgumentException)

        when:
        new AzureService(steps, 'PORV-PRD').getKeyVaultSecret('DEVOPS', 'X')

        then:
        thrown(IllegalStateException)
    }

    @Unroll
    def "rejects vault #vault and secret #secret"() {
        given:
        def service = new AzureService(steps, 'PORV-PRD')
        service.login()

        when:
        service.getKeyVaultSecret(vault, secret)

        then:
        thrown(IllegalArgumentException)

        cleanup:
        service?.logout()

        where:
        vault    | secret
        'OTHER'  | 'X'
        'DEVOPS' | 'a;b'
        'DEVOPS' | ''
    }

    def "an empty secret fails"() {
        given:
        tmp.newFile('empty')
        def service = new AzureService(steps, 'PORV-PRD')
        service.login()

        when:
        service.getKeyVaultSecret('DEVOPS', 'X')

        then:
        thrown(IllegalStateException)

        cleanup:
        service?.logout()
    }

    @Unroll
    def "quoting keeps '#arg' literal"() {
        expect:
        Shell.output(steps, "printf '%s|' " + Shell.quote(arg)) == arg + '|'

        where:
        arg << ['plain', '', 'a b', "it's", '$(id)', 'a;b', '*']
    }
}

class FakeSteps {
    File dir
    String override
    List<String> scripts = []
    String credentialsId

    String libraryResource(String name) { override ?: new File('resources', name).text }

    def usernamePassword(Map m) { m }

    def withCredentials(List bindings, Closure body) {
        credentialsId = bindings[0].credentialsId
        body()
    }

    def sh(Map m) {
        scripts << m.script
        def builder = new ProcessBuilder('/bin/sh', '-c', m.script).redirectErrorStream(true)
        builder.environment().putAll([PATH: dir.path + ':' + System.getenv('PATH'), FAKE_DIR: dir.path,
                                      AZURE_CLIENT_ID: 'client-id', AZURE_CLIENT_SECRET: 'client-secret'])
        def process = builder.start()
        String output = process.inputStream.text
        if (process.waitFor() != 0) throw new IllegalStateException(output)
        return m.returnStdout ? output : null
    }
}
