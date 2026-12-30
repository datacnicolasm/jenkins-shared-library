package org.company

import org.company.auth.AzureAuth
import spock.lang.Unroll

class AzureAuthSpec extends PipelineSpec {

    def "binds a username/password credential to the CLI environment"() {
        when:
        def result = run("azureAuth(auth) { 'done' }")

        then:
        result == 'done'
        bindings == [[type: 'usernamePassword', credentialsId: 'sp-dev',
                      usernameVariable: 'ARM_CLIENT_ID', passwordVariable: 'ARM_CLIENT_SECRET']]
        envVars == ['DATABRICKS_HOST=https://adb-123.4.azuredatabricks.net',
                    'DATABRICKS_AUTH_TYPE=azure-client-secret', 'ARM_TENANT_ID=tenant-1']
        commands.isEmpty()
    }

    def "can read the tenant from a secret text credential"() {
        when:
        run("azureAuth(host: auth.host, credentialsId: 'sp', tenantCredentialsId: 'tenant') { }")

        then:
        bindings[1] == [type: 'string', credentialsId: 'tenant', variable: 'ARM_TENANT_ID']
        !envVars.any { it.startsWith('ARM_TENANT_ID') }
    }

    def "supports the Azure Credentials plugin"() {
        when:
        run("azureAuth(host: auth.host, credentialsId: 'sp', credentialsType: 'azureServicePrincipal') { }")

        then:
        bindings.size() == 1
        bindings[0].type == 'azureServicePrincipal'
        bindings[0].clientSecretVariable == 'ARM_CLIENT_SECRET'
        bindings[0].tenantIdVariable == 'ARM_TENANT_ID'
    }

    def "normalizes the host"() {
        expect:
        AzureAuth.resolve(AUTH + [host: 'HTTPS://ADB-1.2.azuredatabricks.net/']).env[0] ==
            'DATABRICKS_HOST=https://adb-1.2.azuredatabricks.net'
    }

    @Unroll
    def "rejects invalid input: #override"() {
        when:
        AzureAuth.resolve(AUTH + override)

        then:
        thrown(IllegalArgumentException)

        where:
        override << [
            [host: null],
            [host: 'http://adb-1.azuredatabricks.net'],
            [host: 'https://evil.example.com'],
            [host: 'https://adb-1.azuredatabricks.net.evil.com'],
            [host: 'https://evil.com/.azuredatabricks.net'],
            [credentialsId: ''],
            [tenantId: null],
            [tenantCredentialsId: 'x'],
            [credentialsType: 'azureServicePrincipal'],
            [credentialsType: 'pat'],
            [clientSecret: 'inline'],
        ]
    }
}
