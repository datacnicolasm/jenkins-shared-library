package org.company

import com.cloudbees.groovy.cps.NonCPS

/** Generic access to Azure Key Vault secrets. */
class KeyVault implements Serializable {

    private static final long serialVersionUID = 1L

    def steps
    AzureAuth auth

    KeyVault(steps) {
        this.steps = steps
        this.auth = new AzureAuth(steps)
    }

    /** Returns the Key Vault name configured as 'keyVault' in resources/azure.json. */
    String defaultVault() {
        return Config.load(steps, 'azure').keyVault
    }

    /**
     * Makes secrets available as environment variables to every Shell command
     * inside the block. Example: withSecrets('my-vault', [API_KEY: 'api-key']) { ... }
     *
     * Values stay in a private temporary folder on the agent, which is deleted
     * when the block ends. They are never stored in Groovy variables.
     */
    def withSecrets(String vault, Map<String, String> secrets, Closure body) {
        checkNames(vault, secrets)
        String dir = Shell.output(steps, 'mktemp -d')
        try {
            String tokenFile = dir + '/token'
            String secretsDir = dir + '/secrets'
            auth.withServicePrincipal {
                auth.saveToken('https://vault.azure.net/.default', tokenFile)
            }
            Shell.run(steps, fetchCommand(vault, secrets, tokenFile, secretsDir))
            return steps.withEnv(['KEYVAULT_SECRETS_DIR=' + secretsDir]) {
                body()
            }
        } finally {
            Shell.run(steps, 'rm -rf ' + Shell.quote(dir))
        }
    }

    @NonCPS
    static void checkNames(String vault, Map secrets) {
        // Only a vault name is accepted, so the token always goes to *.vault.azure.net.
        Config.check(vault, /[A-Za-z][A-Za-z0-9-]{1,22}[A-Za-z0-9]/, 'keyVault')
        if (!secrets) {
            throw new IllegalArgumentException('At least one Key Vault secret is required')
        }
        secrets.each { variable, name ->
            Config.check(variable, /[A-Z_][A-Z0-9_]*/, 'environment variable')
            Config.check(name, /[A-Za-z0-9-]{1,127}/, 'secret name')
        }
    }

    @NonCPS
    static String fetchCommand(String vault, Map secrets, String tokenFile, String secretsDir) {
        String token = Shell.quote(tokenFile)
        StringBuilder cmd = new StringBuilder('umask 077\nmkdir ' + Shell.quote(secretsDir) + '\n')
        secrets.each { variable, name ->
            cmd << 'printf \'Authorization: Bearer %s\\n\' "$(cat ' + token + ')" \\\n' +
                '  | curl -sS --fail -H @- ' + Shell.quote("https://${vault}.vault.azure.net/secrets/${name}?api-version=7.4") + ' \\\n' +
                '  | jq -jer .value > ' + Shell.quote(secretsDir + '/' + variable) + '\n'
        }
        cmd << 'rm -f ' + token
        return cmd.toString()
    }
}
