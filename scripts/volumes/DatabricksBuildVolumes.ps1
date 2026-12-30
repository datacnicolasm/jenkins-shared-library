# Databricks
# Script for building Volumes
# BPT <-|-> Cloud Lead <-|-> Andres Elias Carrascal Verona <-|-> v1.1

# Campo obligatorio
$databricksHost = $env:DATABRICKS_HOST

# Campo obligatorio
$databricksToken = $env:DATABRICKS_ORIGIN_TOKEN

# Campo opcional
$renameJson = if ($env:ORIGIN_DATABRICKS_VOLUMES_RENAME_JSON -eq '$(ORIGIN_DATABRICKS_VOLUMES_RENAME_JSON)') { "" } else { $env:ORIGIN_DATABRICKS_VOLUMES_RENAME_JSON }

# Campo opcional
$listToDeploy = if ($env:ORIGIN_DATABRICKS_VOLUMES_LIST_TO_DEPLOY -eq '$(ORIGIN_DATABRICKS_VOLUMES_LIST_TO_DEPLOY)') { "" } else { $env:ORIGIN_DATABRICKS_VOLUMES_LIST_TO_DEPLOY }

# Se obtiene la diferencia de nombres en catalogos
$nameChangedFromCatalogsJson = if ($env:CATALOGS_NAMES -eq '$(SetCatalogsNames.CatalogsNames)') { "" } else { $env:CATALOGS_NAMES }

# Se obtiene la diferencia de nombres en esquemas
$nameChangedFromSchemasJson = if ($env:SCHEMAS_NAMES -eq '$(SetSchemasNames.SchemasNames)') { "" } else { $env:SCHEMAS_NAMES }

# Se convierte a JSON de PS1
$nameChangedFromCatalogs = $nameChangedFromCatalogsJson | ConvertFrom-Json
$nameChangedFromSchemas = $nameChangedFromSchemasJson | ConvertFrom-Json

$volumes = @()

foreach ($data in $nameChangedFromSchemas) {

    $catalog_name = $data.catalog_name
    $schema_name = $data.schema_name

    # Endpoint de la API de Databricks para listar los voluemenes
    $url = "$databricksHost/api/2.1/unity-catalog/volumes?catalog_name=$catalog_name&schema_name=$schema_name&include_browse=true"

    # Realiza la solicitud para obtener los esquemas
    $response = Invoke-RestMethod -Method Get -Uri $url -Headers @{
        'Authorization' = "Bearer $databricksToken"
    }

    if (($null -ne $response) -and ($null -ne $response.volumes)) {
        $volumes += $response.volumes
    }
}

# Verifica el estado de la respuesta y guarda la información de los volumenes en un archivo JSON
if ($volumes) {

    # Asignación vacía si no hay datos
    if (-not $renameJson) {
        $renameJson = "{}"
    }

    # Asignación vacía si no hay datos y en caso de existan
    if (-not $listToDeploy) {
        $listToDeploy = @()
    }

    # Se convierte a JSON de PS1
    $renameObject = $renameJson | ConvertFrom-Json
    
    # Convertir PSCustomObject a Hash Table
    $renameMap = @{}
    foreach ($property in $renameObject.PSObject.Properties) {
        $renameMap[$property.Name] = $property.Value
    }

    # Convertir JSON a un arreglo de PowerShell
    $listToDeployArray = $listToDeploy | ConvertFrom-Json

    # Filtra los esquemas según el arreglo de exclusión
    $filteredVolumes = @()
    if ($listToDeployArray.Count -eq 0) {
        $filteredVolumes = $volumes
    }
    else {
        $filteredVolumes = @($volumes | Where-Object { $listToDeployArray -contains $_.full_name })
    }

    if ($filteredVolumes) {
        # Renombra los esquemas según el mapa de renombres
        foreach ($volume in $filteredVolumes) {

            if ($renameMap.ContainsKey($volume.full_name)) {
                $volume.name = $renameMap[$volume.full_name]
            }

            # Se cambia el nombre del catalogo por si el usuario le cambio el nombre
            $catalogName = $nameChangedFromCatalogs | Where-Object { $_.catalog_name -eq $volume.catalog_name } | Select-Object -ExpandProperty new_catalog_name

            # Se cambia el nombre del esquema por si el usuario le cambio el nombre
            $schemaName = $nameChangedFromSchemas | Where-Object { ($_.catalog_name -eq $volume.catalog_name) -and ($_.schema_name -eq $volume.schema_name) } | Select-Object -ExpandProperty new_schema_name

            # Se cambia el nombre de el catalogo
            $volume.catalog_name = $catalogName

            # Se cambio el nombre del esquema
            $volume.schema_name = $schemaName

            # Se cambia el nombre del full name
            $volume.full_name = "$($volume.catalog_name).$($volume.schema_name).$($volume.name)"
        }
    }
    else {
        Write-Host "There are no volumes to process"
    }

    # Si no hay información se asigna un arreglo vacío
    if ($filteredVolumes.Count -eq 0) {
        $filteredVolumes = @()
    }

    # Guarda la información de las librerías en un archivo JSON
    $filteredVolumes | ConvertTo-Json -Depth 10 | Out-File -FilePath "volumes.json" -Encoding utf8
    
    if ($filteredVolumes) {
        Write-Host "Volumes information saved to volumes.json"
    }
    else {
        Write-Host "There are no volumes to process"
    }

}
else {
    Write-Host "Failed to get volumes"

    # Se crea un archivo vacío para que el publish no falle
    @() | ConvertTo-Json -Depth 10 | Out-File -FilePath "volumes.json" -Encoding utf8
}