# Databricks
# Script for building Schemas
# BPT <-|-> Cloud Lead <-|-> Andres Elias Carrascal Verona <-|-> v1.1

# Campo obligatorio
$databricksHost = $env:DATABRICKS_HOST

# Campo obligatorio
$databricksToken = $env:DATABRICKS_ORIGIN_TOKEN

# Campo opcional
$renameJson = if ($env:ORIGIN_DATABRICKS_SCHEMAS_RENAME_JSON -eq '$(ORIGIN_DATABRICKS_SCHEMAS_RENAME_JSON)') { "" } else { $env:ORIGIN_DATABRICKS_SCHEMAS_RENAME_JSON }

# Campo opcional
$listToDeploy = if ($env:ORIGIN_DATABRICKS_SCHEMAS_LIST_TO_DEPLOY -eq '$(ORIGIN_DATABRICKS_SCHEMAS_LIST_TO_DEPLOY)') { "" } else { $env:ORIGIN_DATABRICKS_SCHEMAS_LIST_TO_DEPLOY }

# Se obtiene la diferencia de nombres en catalogos
$nameChangedFromCatalogsJson = if ($env:CATALOGS_NAMES -eq '$(SetCatalogsNames.CatalogsNames)') { "" } else { $env:CATALOGS_NAMES }

# Se convierte a JSON de PS1
$nameChangedFromCatalogs = $nameChangedFromCatalogsJson | ConvertFrom-Json

$schemas = @()

foreach ($data in $nameChangedFromCatalogs) {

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

# Verifica el estado de la respuesta y guarda la información de los esquemas en un archivo JSON
if ($schemas) {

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
    $filteredSchemas = @()
    if ($listToDeployArray.Count -eq 0) {
        $filteredSchemas = $schemas
    }
    else {
        $filteredSchemas = @($schemas | Where-Object { $listToDeployArray -contains $_.full_name })
    }

    # Se quitan los esquemas por defecto ("default", "information_schema")
    $filteredSchemasFinal = @()

    # Arreglo de esquemas a excluir
    $defaultSchemas = @("default", "information_schema")

    # Arreglo para guardar el antes y despues de los nombres de los esquemas
    $schemasInfo = @()

    if ($filteredSchemas) {
        # Renombra los esquemas según el mapa de renombres
        foreach ($schema in $filteredSchemas) {

            # Se valida si el esquema es uno de la lista por defecto
            if ($schema.name -notin $defaultSchemas) {

                $schemaName = $schema.name

                if ($renameMap.ContainsKey($schema.full_name)) {
                    $schema.name = $renameMap[$schema.full_name]
                }

                # Se cambia el nombre de catalogo por si el usuario le cambio el nombre
                $catalogName = $nameChangedFromCatalogs | Where-Object { $_.catalog_name -eq $schema.catalog_name } | Select-Object -ExpandProperty new_catalog_name

                # Se cambia el nombre de el catalogo
                $schema.catalog_name = $catalogName

                # Se cambia el nombre del full name
                $schema.full_name = "$($schema.catalog_name).$($schema.name)"
                $filteredSchemasFinal += $schema

                $newSchemaName = $schema.name

                # Se genera el antes y despues de los nombres y se guarda en arreglo
                $payload = @{
                    catalog_name    = $schema.catalog_name
                    schema_name     = $schemaName
                    new_schema_name = $newSchemaName
                }
                
                $schemasInfo += $payload
            }

        }
    }
    else {
        Write-Host "There are no schemas to process"
    }

    # Guarda la información de las librerías en un archivo JSON
    $filteredSchemasFinal | ConvertTo-Json -Depth 10 | Out-File -FilePath "schemas.json" -Encoding utf8

    $schemasInfoJson = $schemasInfo | ConvertTo-Json -Compress

    # Write-Host "##vso[task.setvariable variable=SchemasNames;isOutput=true]$schemasInfoJson"
    # Adaptacion para Jenkins
    Write-Host "SchemasNames=$schemasInfoJson"
    $schemasInfoJson | ConvertTo-Json -Depth 10 | Out-File -FilePath "schemasInfoJson.json" -Encoding utf8

    if ($filteredSchemasFinal) {
        Write-Host "Schemas information saved to schemas.json"
    }
    else {
        Write-Host "There are no schemas to process"
    }

}
else {
    Write-Host "Failed to get schemas"

    # Se crea un archivo vacío para que el publish no falle
    $schemasInfoJson = ""
    # Write-Host "##vso[task.setvariable variable=SchemasNames;isOutput=true]$schemasInfoJson"]
    # Adaptacion para Jenkins
    $schemasInfoJson | ConvertTo-Json -Depth 10 | Out-File -FilePath "schemasInfoJson.json" -Encoding utf8
    @() | ConvertTo-Json -Depth 10 | Out-File -FilePath "schemas.json" -Encoding utf8
}