# Databricks
# Script for building External Locations
# BPT <-|-> Cloud Lead <-|-> Andres Elias Carrascal Verona <-|-> v1.1

# Campo obligatorio
$databricksHost = $env:DATABRICKS_HOST

# Campo obligatorio
$databricksToken = $env:DATABRICKS_ORIGIN_TOKEN

# Campo obligatorio
$renameExtLoc = if ($env:ORIGIN_DATABRICKS_EXTLOCATION_RENAME_JSON -eq '$(ORIGIN_DATABRICKS_EXTLOCATION_RENAME_JSON)') { "" } else { $env:ORIGIN_DATABRICKS_EXTLOCATION_RENAME_JSON }

# Campo opcional
$listToDeploy = if ($env:ORIGIN_DATABRICKS_EXTLOCATIONS_LIST_TO_DEPLOY -eq '$(ORIGIN_DATABRICKS_EXTLOCATIONS_LIST_TO_DEPLOY)') { "" } else { $env:ORIGIN_DATABRICKS_EXTLOCATIONS_LIST_TO_DEPLOY }

# Endpoint de la API de Databricks para listar los external locations
$url = "$databricksHost/api/2.1/unity-catalog/external-locations"

# Cabeceras de la solicitud
$headers = @{
    'Authorization' = "Bearer $databricksToken"
}

$response = Invoke-RestMethod -Method Get -Uri $url -Headers $headers

Write-Host $response.external_locations
# Verifica el estado de la respuesta y guarda la información de los external locations en un archivo JSON
if (($null -ne $response) -and ($null -ne $response.external_locations)) {
    $external_locations = $response.external_locations

    # Asignación vacía si no hay datos
    if (-not $renameExtLoc) {
        $renameExtLoc = "{}"
    }

    # Asignación vacía si no hay datos y en caso de existan
    if (-not $listToDeploy) {
        $listToDeploy = @()
    }

    # Se convierte a JSON de PS1
    $renameExtLoc = $renameExtLoc | ConvertFrom-Json

    # Convertir PSCustomObject a Hash Table
    $renameMap = @{}
    foreach ($property in $renameExtLoc.PSObject.Properties) {
        $renameMap[$property.Name] = $property.Value
    }

    # Convertir JSON a un arreglo de PowerShell
    $listToDeployArray = $listToDeploy | ConvertFrom-Json

    # Filtra los external locations según el arreglo de exclusión
    $filteredExtLocation = @()
    if ($listToDeployArray.Count -eq 0) {
        $filteredExtLocation = $external_locations
    }
    else {
        $filteredExtLocation = @($external_locations | Where-Object { $listToDeployArray -contains $_.name })
    }

    # Se quitan los external location por defecto ("metastore_root_location")
    $filteredExternalLocationFinal = @()

    # Arreglo de externallocations a excluir
    $defaultExternalLocation = @("metastore_root_location")

    if ($filteredExtLocation) {
        # Renombra los external locations según el mapa de renombres
        foreach ($extlocation in $filteredExtLocation) {

            #Se valida si el catalogo es uno de la lista por defecto
            if ($extlocation.name -notin $defaultExternalLocation) {

                if ($renameMap.ContainsKey($extlocation.name)) {
                    $extlocation.name = $renameMap[$extlocation.name]
                }
                if ($renameMap.ContainsKey($extlocation.full_name)) {
                    $extlocation.full_name = $renameMap[$extlocation.full_name]
                }
                
                # Lista de propiedades que quieres eliminar
                $propertyNames = @("owner", "credential_id", "metastore_id", "isolation_mode")
    
                foreach ($propertyName in $propertyNames) {
                    # Verificar si la propiedad existe y eliminarla
                    if ($extlocation.PSObject.Properties[$propertyName]) {
                        $extlocation.PSObject.Properties.Remove($propertyName)
                    }
                }

                $filteredExternalLocationFinal += $extlocation

            }
        }      
    }

    else {
        Write-Host "There are no external locations to process"
    }
    
    # Guarda la información de los External locations en un archivo JSON
    $filteredExternalLocationFinal | ConvertTo-Json -Depth 4 | Out-File -FilePath "extlocations.json" -Encoding utf8
    
    if ($filteredExternalLocationFinal) {
        Write-Host "External locations information stored in extlocations.json"
    }
    else {
        Write-Host "There are no External Location to process" 
    }
}
else {
    @() | ConvertTo-Json -Depth 10 | Out-File -FilePath "extlocations.json" -Encoding utf8
    Write-Host "Failed to get external locations"
}