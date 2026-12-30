# Databricks
# Script for deploying Volumes
# BPT <-|-> Cloud Lead <-|-> Andres Elias Carrascal Verona <-|-> v1.1

param (
    [string]$FilePathResources
)

# Se obtiene el JSON de volumenes
$JsonFilePathVolumes = "$filePathResources/volumes.json"

# Campo obligatorio
$databricksToken = $env:DATABRICKS_DESTINATION_TOKEN

# Campo obligatorio
$databricksHost = $env:DEPLOY_DATABRICKS_HOST

# Lee el archivo JSON de volumenes
$jsonContentVolumes = Get-Content -Path $JsonFilePathVolumes | ConvertFrom-Json

$volumes = @()

foreach ($data in $jsonContentVolumes) {

    # Endpoint de la API de Databricks para listar los volumenes
    $url = "$databricksHost/api/2.1/unity-catalog/volumes?catalog_name=$($data.catalog_name)&schema_name=$($data.schema_name)&include_browse=true"
        
    # Realiza la solicitud para obtener los volumenes
    $response = Invoke-RestMethod -Method Get -Uri $url -Headers @{
        'Authorization' = "Bearer $databricksToken"
    }
    
    if (($null -ne $response) -and ($null -ne $response.volumes)) {
        $volumes += $response.volumes
    }

}

# Endpoint de la API de Databricks para gestión de Unity Catalog
$url = "$databricksHost/api/2.1/unity-catalog"

# Función para crear un esquema
function New-Volume {
    param (
        [PSObject]$volume
    )

    $bodyJson = $volume | ConvertTo-Json -Depth 10

    $response = Invoke-RestMethod -Uri "$url/volumes" -Method Post -Headers @{
        Authorization = "Bearer $databricksToken"
    } -Body $bodyJson

    return $response
}

if ($null -ne $jsonContentVolumes) {
    
    # Itera sobre cada esquema en el archivo JSON
    foreach ($volume in $jsonContentVolumes) {

        # Verifica si el esquema ya existe
        $matchingSchema = $volumes | Where-Object { $_.full_name -ieq $volume.full_name }

        if (-not $matchingSchema) {

            # En el caso que no exista se genera el formato para guardar el volumen
            $payload = @{
                catalog_name = $volume.catalog_name
                schema_name  = $volume.schema_name
                name         = $volume.name
                volume_type  = $volume.volume_type
            }

            # Se crea el esquema
            $result = New-Volume -volume $payload

            Write-Output "Volume created with name: $($result.name)"
        }
        else {
            Write-Output "The volume $($volume.name) already exists."
        }
    }

}
else {
    Write-Output "There are no volumes to create"
}