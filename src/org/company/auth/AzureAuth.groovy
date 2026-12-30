package org.company.auth

import com.cloudbees.groovy.cps.NonCPS
import org.company.core.Options

/**
 * Exposes a Microsoft Entra ID service principal to the Databricks CLI.
 *
 * Secrets are bound by the credentials-binding plugin straight into the
 * environment of the wrapped block. This code never reads their values.
 */
class AzureAuth implements Serializable {

    private static final long serialVersionUID = 1L

    static final List<String> KEYS = ['host', 'credentialsId', 'credentialsType', 'tenantId', 'tenantCredentialsId']

    static final String USERNAME_PASSWORD = 'usernamePassword'
    static final String AZURE_SERVICE_PRINCIPAL = 'azureServicePrincipal'

    private static final String HOST =
        /https:\/\/([a-z0-9-]+\.)+(azuredatabricks\.net|databricks\.azure\.us|databricks\.azure\.cn)/
    private static final String TENANT = /[A-Za-z0-9][A-Za-z0-9.-]*/

    Object steps

    AzureAuth(Object steps) {
        this.steps = steps
    }

    /** Runs {@code body} with the service principal available to the CLI. */
    Object authenticate(Map options, Closure body) {
        if (body == null) {
            throw new IllegalArgumentException('azureAuth: a closure body is required')
        }
        Map<String, Object> config = resolve(options)

        List bindings = []
        if (config.credentialsType == 'azureServicePrincipal') {
            bindings.add(steps.azureServicePrincipal(
                credentialsId: config.credentialsId,
                clientIdVariable: 'ARM_CLIENT_ID',
                clientSecretVariable: 'ARM_CLIENT_SECRET',
                tenantIdVariable: 'ARM_TENANT_ID',
                subscriptionIdVariable: 'ARM_SUBSCRIPTION_ID'))
        } else {
            bindings.add(steps.usernamePassword(
                credentialsId: config.credentialsId,
                usernameVariable: 'ARM_CLIENT_ID',
                passwordVariable: 'ARM_CLIENT_SECRET'))
            if (config.tenantCredentialsId) {
                bindings.add(steps.string(credentialsId: config.tenantCredentialsId, variable: 'ARM_TENANT_ID'))
            }
        }

        List<String> env = (List<String>) config.env
        return steps.withCredentials(bindings) {
            steps.withEnv(env) {
                body()
            }
        }
    }

    @NonCPS
    static Map<String, Object> resolve(Map options) {
        Options o = Options.of('azureAuth', options, KEYS)
        String host = normalizeHost(o)
        String credentialsId = o.required('credentialsId')
        String type = o.string('credentialsType', USERNAME_PASSWORD)
        String tenantId = o.matching('tenantId', TENANT, 'must be a tenant GUID or domain')
        String tenantCredentialsId = o.string('tenantCredentialsId')

        List<String> env = ['DATABRICKS_HOST=' + host, 'DATABRICKS_AUTH_TYPE=azure-client-secret']

        if (type == USERNAME_PASSWORD) {
            if ((tenantId == null) == (tenantCredentialsId == null)) {
                throw o.invalid('tenantId', "or 'tenantCredentialsId' is required (exactly one)")
            }
            if (tenantId != null) {
                env << 'ARM_TENANT_ID=' + tenantId
            }
        } else if (type == AZURE_SERVICE_PRINCIPAL) {
            if (tenantId != null || tenantCredentialsId != null) {
                throw o.invalid('tenantId', 'must be omitted: the azureServicePrincipal credential provides it')
            }
        } else {
            throw o.invalid('credentialsType', "must be '${USERNAME_PASSWORD}' or '${AZURE_SERVICE_PRINCIPAL}'")
        }

        Map<String, Object> config = new LinkedHashMap<String, Object>()
        config.put('credentialsId', credentialsId)
        config.put('credentialsType', type)
        config.put('tenantCredentialsId', tenantCredentialsId)
        config.put('env', env)
        return config
    }

    /** Only Azure Databricks hosts are accepted, so tokens cannot reach other servers. */
    @NonCPS
    private static String normalizeHost(Options o) {
        String host = o.required('host').toLowerCase(Locale.ROOT)
        if (host.endsWith('/')) {
            host = host.substring(0, host.length() - 1)
        }
        if (!(host ==~ HOST)) {
            throw o.invalid('host', 'must be an Azure Databricks URL such as https://adb-123.4.azuredatabricks.net')
        }
        return host
    }
}
