# Databricks
# Script to generate tokens
# BPT <-|-> Cloud Lead <-|-> Andres Elias Carrascal Verona <-|-> v1.1
 
$tenantId = $env:TENANT_ID_SP
$clientId = $env:CLIENT_ID_SP
$clientSecret = $env:CLIENT_SECRET_SP
$databricksHost = $env:DATABRICKS_HOST
$optionalAccessToken = $env:OPTIONAL_ACCESS_TOKEN
$tokenLifetime = $env:TOKEN_LIFETIME = 3600 # Tiempo de vida del token en segundos (por defecto es 3600 segundos)
 
function Remove-TrailingSlash {
    param (
        [string]$url
    )
   
    if ($url.EndsWith("/")) {
        $url = $url.TrimEnd("/")
    }
   
    return $url
}
 
if ([string]::IsNullOrWhiteSpace($optionalAccessToken) -or $optionalAccessToken -like '$(*)') {
 
    Write-Host "Se inicia el proceso de generación del token de acceso para Databricks."
    $dtbkUrl = Remove-TrailingSlash -url $databricksHost
 
    # Autenticar con el service principal y obtener el token de acceso
    $loginUrl = "https://login.microsoftonline.com/$tenantId/oauth2/v2.0/token"
    $body = @{
        grant_type    = "client_credentials"
        client_id     = $clientId
        client_secret = $clientSecret
        scope         = "2ff814a6-3304-4ab8-85cb-cd0e6f879c1d/.default" # Identificador programático de Azure Databricks
    }
 
    $response = Invoke-RestMethod -Method Post -Uri $loginUrl -ContentType "application/x-www-form-urlencoded" -Body $body
    $accessToken = $response.access_token
 
    # Generar el token de acceso personal para Databricks
    $databricksTokenUrl = "$dtbkUrl/api/2.0/token/create"
 
    $databricksHeaders = @{
        "Authorization" = "Bearer $accessToken"
    }
    $databricksBody = @{
        "lifetime_seconds" = $tokenLifetime # Opcional: tiempo de vida del token en segundos
    }
    $databricksResponse = Invoke-RestMethod -Method Post -Uri $databricksTokenUrl -Headers $databricksHeaders -Body ($databricksBody | ConvertTo-Json) -ContentType "application/json"
    $databricksToken = $databricksResponse.token_value
} else {
    Write-Host "Se proporcionó un token de acceso opcional."
    $databricksToken = $optionalAccessToken
}
 
# Generar variable con token
Write-Host "##vso[task.setvariable variable=token;isOutput=true;isSecret=true]$databricksToken"