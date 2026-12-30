# Databricks
# Script for deploying Schemas
# BPT <-|-> Cloud Lead <-|-> Andres Elias Carrascal Verona <-|-> v1.1

param (
    [string]$FilePathResources
)

# Se obtiene el JSON de esquemas
$JsonFilePathSchemas = "$filePathResources/schemas.json"

# Campo obligatorio
$databricksToken = $env:DATABRICKS_DESTINATION_TOKEN

# Campo obligatorio
$databricksHost = $env:DEPLOY_DATABRICKS_HOST

# Campo obligatorio
$storageAccountName = $env:DEPLOY_DATABRICKS_SA_NAME

# Lee el archivo JSON de esquemas
$jsonContentSchemas = Get-Content -Path $JsonFilePathSchemas | ConvertFrom-Json

$schemas = @()

foreach ($data in $jsonContentSchemas) {

    # Endpoint de la API de Databricks para listar los esquemas
    $url = "$databricksHost/api/2.1/unity-catalog/schemas?catalog_name=$($data.catalog_name)&include_browse=true"

    # Realiza la solicitud para obtener los esquemas
    $response = Invoke-RestMethod -Method Get -Uri $url -Headers @{
        'Authorization' = "Bearer $databricksToken"
    }

    if (($null -ne $response) -and ($null -ne $response.schemas)) {
        $schemas += $response.schemas
    }
}

# Endpoint de la API de Databricks para gestión de Unity Catalog
$url = "$databricksHost/api/2.1/unity-catalog"

# Función para crear un esquema
function New-Schema {
    param (
        [PSObject]$schema
    )

    $bodyJson = $schema | ConvertTo-Json -Depth 10

    $response = Invoke-RestMethod -Uri "$url/schemas" -Method Post -Headers @{
        Authorization = "Bearer $databricksToken"
    } -Body $bodyJson

    return $response
}

if ($null -ne $jsonContentSchemas) {
    
    # Itera sobre cada esquema en el archivo JSON
    foreach ($schema in $jsonContentSchemas) {

        # Verifica si el esquema ya existe
        $matchingSchema = $schemas | Where-Object { $_.full_name -ieq $schema.full_name }

        if (-not $matchingSchema) {

            # En el caso que no exista se genera el formato para guardar el esquema
            if ($schema.storage_root) {
                $payload = @{
                    name         = $schema.name
                    catalog_name = $schema.catalog_name
                    storage_root = $schema.storage_root -replace "@(.*?)\.dfs", "@$storageAccountName.dfs" -replace "(\.net/.*|\.\net/)", ".net/"
                }
            }
            else {
                $payload = @{
                    name         = $schema.name
                    catalog_name = $schema.catalog_name
                }
            }

            # Se crea el esquema
            $result = New-Schema -schema $payload

            Write-Output "Schema created with name: $($result.name)"

        }
        else {
            Write-Output "The schema $($schema.name) already exists."
        }
    }

}
else {
    Write-Output "There are no schemas to create"
}