# Databricks
# Script for building Catalogs
# BPT <-|-> Cloud Lead <-|-> Andres Elias Carrascal Verona <-|-> v1.1

# Campo obligatorio
$databricksHost = $env:DATABRICKS_HOST

# Campo obligatorio
$databricksToken = $env:DATABRICKS_ORIGIN_TOKEN

# Campo opcional
$renameJson = if ($env:ORIGIN_DATABRICKS_CATALOGS_RENAME_JSON -eq '$(ORIGIN_DATABRICKS_CATALOGS_RENAME_JSON)') { "" } else { $env:ORIGIN_DATABRICKS_CATALOGS_RENAME_JSON }

# Campo opcional
$listToDeploy = if ($env:ORIGIN_DATABRICKS_CATALOGS_LIST_TO_DEPLOY -eq '$(ORIGIN_DATABRICKS_CATALOGS_LIST_TO_DEPLOY)') { "" } else { $env:ORIGIN_DATABRICKS_CATALOGS_LIST_TO_DEPLOY }

# Endpoint de la API de Databricks para listar los catalogos
$url = "$databricksHost/api/2.1/unity-catalog/catalogs?include_browse=true"

# Realiza la solicitud para obtener los catalogos
$response = Invoke-RestMethod -Method Get -Uri $url -Headers @{
    'Authorization' = "Bearer $databricksToken"
}

# Verifica el estado de la respuesta y guarda la información de los catalogos en un archivo JSON
if (($null -ne $response) -and ($null -ne $response.catalogs)) {
    $catalogs = $response.catalogs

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

    # Filtra los catalogos según el arreglo de exclusión
    $filteredCatalogs = @()
    if ($listToDeployArray.Count -eq 0) {
        $filteredCatalogs = $catalogs
    }
    else {
        $filteredCatalogs = @($catalogs | Where-Object { $listToDeployArray -contains $_.name })
    }

    # Se quitan los catalogos por defecto ("main", "system")
    $filteredCatalogsFinal = @()

    # Arreglo de catalogos a excluir
    $defaultCatalogs = @("main", "system")

    # Arreglo para guardar el antes y despues de los nombres de clusters
    $catalogsInfo = @()

    if ($filteredCatalogs) {
        # Renombra los catalogos según el mapa de renombres
        foreach ($catalog in $filteredCatalogs) {

            #Se valida si el catalogo es uno de la lista por defecto
            if ($catalog.name -notin $defaultCatalogs) {

                $catalogName = $catalog.name

                if ($renameMap.ContainsKey($catalog.name)) {
                    $catalog.name = $renameMap[$catalog.name]
                }

                $newCatalogName = $catalog.name

                $filteredCatalogsFinal += $catalog

                # Se genera el antes y despues de los nombres y se guarda en arreglo
                $payload = @{
                    catalog_name     = $catalogName
                    new_catalog_name = $newCatalogName
                }

                $catalogsInfo += $payload

            }
        }
    }
    else {
        Write-Host "There are no catalogs to process"
    }

    # Guarda la información de las librerías en un archivo JSON
    $filteredCatalogsFinal | ConvertTo-Json -Depth 10 | Out-File -FilePath "catalogs.json" -Encoding utf8
    
    $catalogsInfoJson = $catalogsInfo | ConvertTo-Json -Compress

    # Write-Host "##vso[task.setvariable variable=CatalogsNames;isOutput=true]$catalogsInfoJson"
    # Adaptacion para Jenkins
    Write-Host "CatalogsNames=$catalogsInfoJson"
    $catalogsInfoJson | ConvertTo-Json -Depth 10 | Out-File -FilePath "catalogsInfoJson.json" -Encoding utf8

    if ($filteredCatalogsFinal) {
        Write-Host "Catalog information saved to libraries.json"
    }
    else {
        Write-Host "There are no catalogs to process"
    }

}
else {
    Write-Host "Failed to get catalogs"

    # Se crea un archivo vacío para que el publish no falle
    $catalogsInfoJson = ""
    # Write-Host "##vso[task.setvariable variable=CatalogsNames;isOutput=true]$catalogsInfoJson"
    # Adaptacion para Jenkins
    $catalogsInfoJson | ConvertTo-Json -Depth 10 | Out-File -FilePath "catalogsInfoJson.json" -Encoding utf8
    @() | ConvertTo-Json -Depth 10 | Out-File -FilePath "catalogs.json" -Encoding utf8
}