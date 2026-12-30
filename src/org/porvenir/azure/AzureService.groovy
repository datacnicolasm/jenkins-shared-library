package org.porvenir.azure

import com.cloudbees.groovy.cps.NonCPS
import org.porvenir.Config
import org.porvenir.Shell

/**
 * Generic Azure access through the Azure CLI (expected in the 'azcli' container).
 * Account and Key Vault aliases are resolved with resources/azure.json.
 *
 *   def azure = new AzureService(this, 'PORV-PRD')
 *   azure.login()
 *   azure.getKeyVaultSecret('DEVOPS', 'MY-SECRET')
 */
class AzureService implements Serializable {

    private static final long serialVersionUID = 1L

    def pipeline
    String account
    Map config
    String configDir

    /** Constructors cannot call pipeline steps under CPS, so config loads in login(). */
    AzureService(pipeline, String account) {
        this.pipeline = pipeline
        this.account = account
    }

    /** Signs in with the service principal of the account, in a private CLI session. */
    void login() {
        config = Config.load(pipeline, 'azure')
        Map settings = (Map) Config.entry(config, 'accounts', account)
        String tenantId = Config.check(settings.tenantId, /[A-Za-z0-9.-]+/, 'tenantId')
        String credentialsId = Config.check(settings.credentialsId, /\S+/, 'credentialsId')
        String subscriptionId = settings.subscriptionId ?
            Config.check(settings.subscriptionId, /[A-Za-z0-9-]+/, 'subscriptionId') : ''

        logout()
        String dir = Shell.output(pipeline, 'mktemp -d')
        try {
            def binding = pipeline.usernamePassword(credentialsId: credentialsId,
                usernameVariable: 'AZURE_CLIENT_ID', passwordVariable: 'AZURE_CLIENT_SECRET')
            String command = loginCommand(dir, tenantId, subscriptionId)
            pipeline.withCredentials([binding]) {
                Shell.run(pipeline, command)
            }
            configDir = dir
        } catch (Exception e) {
            Shell.run(pipeline, 'rm -rf ' + Shell.quote(dir))
            throw e
        }
    }

    /** Returns the value of a secret. 'vault' is an alias from azure.json. */
    String getKeyVaultSecret(String vault, String secretName) {
        if (!configDir) {
            throw new IllegalStateException('Call login() before reading Key Vault secrets')
        }
        String vaultName = Config.check(Config.entry(config, 'keyVaults', vault),
            /[A-Za-z][A-Za-z0-9-]{1,22}[A-Za-z0-9]/, 'keyVault')
        Config.check(secretName, /[A-Za-z0-9-]{1,127}/, 'secret name')
        String value = Shell.output(pipeline, secretCommand(configDir, vaultName, secretName))
        if (!value) {
            throw new IllegalStateException("Key Vault secret '${secretName}' is empty".toString())
        }
        return value
    }

    /** Removes the private CLI session. */
    void logout() {
        if (configDir) {
            Shell.run(pipeline, 'rm -rf ' + Shell.quote(configDir))
            configDir = null
        }
    }

    @NonCPS
    static String loginCommand(String dir, String tenantId, String subscriptionId) {
        String secretFile = Shell.quote(dir + '/sp-secret')
        // The CLI reads '@file' arguments, so the secret stays out of the process list.
        String command = 'export AZURE_CONFIG_DIR=' + Shell.quote(dir) + '\n' +
            'trap ' + Shell.quote('rm -f ' + secretFile) + ' EXIT\n' +
            'printf \'%s\' "$AZURE_CLIENT_SECRET" > ' + secretFile + '\n' +
            'az login --service-principal --username "$AZURE_CLIENT_ID" --password ' +
            Shell.quote('@' + dir + '/sp-secret') + ' --tenant ' + Shell.quote(tenantId) +
            (subscriptionId ? '' : ' --allow-no-subscriptions') + ' --output none'
        if (subscriptionId) {
            command += '\naz account set --subscription ' + Shell.quote(subscriptionId)
        }
        return command
    }

    @NonCPS
    static String secretCommand(String dir, String vaultName, String secretName) {
        return 'export AZURE_CONFIG_DIR=' + Shell.quote(dir) + '\n' +
            'az keyvault secret show --vault-name ' + Shell.quote(vaultName) +
            ' --name ' + Shell.quote(secretName) + ' --query value --output tsv'
    }
}
