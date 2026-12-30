package org.company

import com.cloudbees.groovy.cps.NonCPS

/**
 * Generic Azure authentication with a service principal.
 * The tenant and the Jenkins credential ID come from resources/azure.json.
 */
class AzureAuth implements Serializable {

    private static final long serialVersionUID = 1L

    def steps
    String tenantId
    String credentialsId

    AzureAuth(steps) {
        this.steps = steps
    }

    /** Loads and validates resources/azure.json. */
    AzureAuth load() {
        Map config = Config.load(steps, 'azure')
        tenantId = Config.check(config.tenantId, /[A-Za-z0-9.-]+/, 'tenantId')
        credentialsId = Config.check(config.credentialsId, /\S+/, 'credentialsId')
        return this
    }

    /** Exposes the service principal as environment variables inside the block. */
    def withServicePrincipal(Closure body) {
        if (!credentialsId) {
            load()
        }
        def binding = steps.usernamePassword(credentialsId: credentialsId,
            usernameVariable: 'AZURE_CLIENT_ID', passwordVariable: 'AZURE_CLIENT_SECRET')
        return steps.withCredentials([binding]) {
            steps.withEnv(['AZURE_TENANT_ID=' + tenantId]) {
                body()
            }
        }
    }

    /**
     * Requests an OAuth token for an Azure service and saves it to a file.
     * Call it inside withServicePrincipal. The token never reaches Groovy.
     */
    void saveToken(String scope, String tokenFile) {
        Shell.run(steps, tokenCommand(scope, tokenFile))
    }

    @NonCPS
    static String tokenCommand(String scope, String tokenFile) {
        // The secret goes through stdin, so it is not visible in the process list.
        return 'umask 077\n' +
            'printf \'%s\' "$AZURE_CLIENT_SECRET" | curl -sS --fail \\\n' +
            '  --data-urlencode grant_type=client_credentials \\\n' +
            '  --data-urlencode "client_id=$AZURE_CLIENT_ID" \\\n' +
            '  --data-urlencode client_secret@- \\\n' +
            '  --data-urlencode ' + Shell.quote('scope=' + scope) + ' \\\n' +
            '  "https://login.microsoftonline.com/$AZURE_TENANT_ID/oauth2/v2.0/token" \\\n' +
            '  | jq -er .access_token > ' + Shell.quote(tokenFile)
    }
}
