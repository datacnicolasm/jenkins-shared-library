# Databricks
# Script for deploying External Locations
# BPT <-|-> Cloud Lead <-|-> Andres Elias Carrascal Verona <-|-> v1.1

param (
    [string]$FilePathResources
)

$JsonFilePathExtLocations = "$filePathResources/extlocations.json"

# Obtén el token desde la variable de entorno

# Campo obligatorio
$databricksToken = $env:DATABRICKS_DESTINATION_TOKEN

# Campo obligatorio
$databricksHost = $env:DEPLOY_DATABRICKS_HOST

# Campo obligatorio
$storageAccountName = $env:DEPLOY_DATABRICKS_SA_NAME

# Lee el archivo JSON de external locations
$jsonContentExtLocations = Get-Content -Path $JsonFilePathExtLocations | ConvertFrom-Json

# Definir la URL base de la API de Databricks
$databricksUrl = "$databricksHost/api/2.1/unity-catalog/external-locations"

# URL de la API
$apiUrlSC = "$databricksHost/api/2.1/unity-catalog/storage-credentials"

# Hacer la solicitud a la API
$responses = Invoke-RestMethod -Uri "$apiUrlSC" -Method Get -Headers @{
    Authorization = "Bearer $databricksToken"
}

# Verificar si la respuesta no es nula
if (($null -ne $responses) -and ($null -ne $responses.storage_credentials) -and ($responses.storage_credentials.Count -ge 0)) {
    $credentialName = $responses.storage_credentials[0].name
} else {
    Write-Output "No storage credentials found."
}

# Función para crear un External location
function New-ExtLocation {
    param (
        [PSObject]$ExtLocationConfig
    )
    $bodyJson = $ExtLocationConfig | ConvertTo-Json -Depth 10
    $response = Invoke-RestMethod -Uri "$databricksUrl" -Method Post -Headers @{
        Authorization = "Bearer $databricksToken"
    } -Body $bodyJson
    return $response
}

if ($null -ne $jsonContentExtLocations) {
    $response = Invoke-RestMethod -Uri "$databricksUrl" -Method Get -Headers @{
        Authorization = "Bearer $databricksToken"
    }

    # Arreglo de hashtables
    $extLocationsInfo = @()
    
    # Arreglo de hashtables
    $extLocationsInfo = @()
    
    # Itera sobre cada External location en el archivo JSON
    foreach ($extlocation in $jsonContentExtLocations) {
        # Verifica si el external location ya existe
        $matchingExtLocation = $response.external_locations | Where-Object { $_.name -ieq $extlocation.name }

        # Modificar la propiedad credential_name
        $extlocation.credential_name = $credentialName
        # Modificar la URL reemplazando la parte entre el '@' y el primer '.'
        $extlocation.url = $extlocation.url -replace '(?<=@)[^.]+', $storageAccountName
        if (-not $matchingExtLocation) {
            # Si no existe, crea el external location
            $result = New-ExtLocation -ExtLocationConfig $extlocation
            Write-Output "External location created with name: $($result.name)"

            # Se genera un hashtables para saber cual es el ID nuevo y el ID anterior en la creación de los external locations
            $payload = @{
                extlocation_id_origin      = $extlocation.name
                extlocation_id_destination = $result.name
            }

            $extLocationsInfo += $payload

        }
        else {
            Write-Output "The external location $($extlocation.name) already exists."
        }
    }

}
else {
    Write-Output "There are no External locations to create"
}