import org.company.auth.AzureAuth

/** Authenticates the Databricks CLI as an Azure service principal inside the block. */
def call(Map options, Closure body) {
    return new AzureAuth(this).authenticate(options, body)
}
