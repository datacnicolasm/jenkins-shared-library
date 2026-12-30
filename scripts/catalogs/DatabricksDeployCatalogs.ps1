# Databricks
# Script for deploying Catalogs
# BPT <-|-> Cloud Lead <-|-> Andres Elias Carrascal Verona <-|-> v1.1

param (
    [string]$FilePathResources
)

# Se obtiene el JSON de catalogos
$JsonFilePathCatalogs = "$filePathResources/catalogs.json"

# Campo obligatorio
$databricksToken = $env:DATABRICKS_DESTINATION_TOKEN

# Campo obligatorio
$databricksHost = $env:DEPLOY_DATABRICKS_HOST

# Campo obligatorio
$storageAccountName = $env:DEPLOY_DATABRICKS_SA_NAME

# Lee el archivo JSON de catalogos
$jsonContentCatalogs = Get-Content -Path $JsonFilePathCatalogs | ConvertFrom-Json

# Endpoint de la API de Databricks para gestión de Unity Catalog
$url = "$databricksHost/api/2.1/unity-catalog"

# Función para crear un Catalogos
function New-Catalog {
    param (
        [PSObject]$catalog
    )

    $bodyJson = $catalog | ConvertTo-Json -Depth 10

    $response = Invoke-RestMethod -Uri "$url/catalogs" -Method Post -Headers @{
        Authorization = "Bearer $databricksToken"
    } -Body $bodyJson

    return $response
}

if ($null -ne $jsonContentCatalogs) {

    $response = Invoke-RestMethod -Uri "$url/catalogs?include_browse=true" -Method Get -Headers @{
        Authorization = "Bearer $databricksToken"
    }
    
    # Itera sobre cada catalogo en el archivo JSON
    foreach ($catalog in $jsonContentCatalogs) {

        # Verifica si el catalogo ya existe
        $matchingCatalog = $response.catalogs | Where-Object { $_.name -ieq $catalog.name }

        if (-not $matchingCatalog) {

            # En el caso que no exista se genera el formato para guardar el catálogo
            if ($catalog.storage_root) {
                $payload = @{
                    name         = $catalog.name
                    storage_root = $catalog.storage_root -replace "@(.*?)\.dfs", "@$storageAccountName.dfs" -replace "(\.net/.*|\.\net/)", ".net/"
                }
            }
            else {
                $payload = @{
                    name = $catalog.name
                }
            }

            # Se crea el catalogo
            $result = New-Catalog -catalog $payload

            Write-Output "Catalog created with name: $($result.name)"

        }
        else {
            Write-Output "The catalog $($catalog.name) already exists."
        }
    }

}
else {
    Write-Output "There are no catalogs to create"
}