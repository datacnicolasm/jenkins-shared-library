# Databricks
# Script for building Clusters
# BPT <-|-> Cloud Lead <-|-> Andres Elias Carrascal Verona <-|-> v1.1

# Importación de otros archivos PS1
. "$PSScriptRoot\DatabricksFunctionsClusters.ps1"

# Campo obligatorio
$databricksHost = $env:DATABRICKS_HOST

# Campo obligatorio
$databricksToken = $env:DATABRICKS_ORIGIN_TOKEN

# Campo opcional
$renameJson = if ($env:ORIGIN_DATABRICKS_CLUSTERS_RENAME_JSON -eq '$(ORIGIN_DATABRICKS_CLUSTERS_RENAME_JSON)') { "" } else { $env:ORIGIN_DATABRICKS_CLUSTERS_RENAME_JSON }

# Campo opcional
$maximumAmountOfCpus = if ($env:ORIGIN_DATABRICKS_CLUSTERS_POLICIES_MAXIMUM_AMOUNT_OF_CPUS -eq '$(ORIGIN_DATABRICKS_CLUSTERS_POLICIES_MAXIMUM_AMOUNT_OF_CPUS)') { "" } else { $env:ORIGIN_DATABRICKS_CLUSTERS_POLICIES_MAXIMUM_AMOUNT_OF_CPUS }

# Campo opcional
$seriesOfPermittedMachinesData = if ($env:ORIGIN_DATABRICKS_CLUSTERS_POLICIES_SERIES_OF_PERMITTED_MACHINES -eq '$(ORIGIN_DATABRICKS_CLUSTERS_POLICIES_SERIES_OF_PERMITTED_MACHINES)') { "" } else { $env:ORIGIN_DATABRICKS_CLUSTERS_POLICIES_SERIES_OF_PERMITTED_MACHINES }

# Campo opcional
$validateAutoEndAtZeroData = if ($env:ORIGIN_DATABRICKS_CLUSTERS_POLICIES_VALIDATE_AUTO_END_AT_ZERO -eq '$(ORIGIN_DATABRICKS_CLUSTERS_POLICIES_VALIDATE_AUTO_END_AT_ZERO)') { "true" } else { $env:ORIGIN_DATABRICKS_CLUSTERS_POLICIES_VALIDATE_AUTO_END_AT_ZERO }

# Campo opcional
$listToDeploy = if ($env:ORIGIN_DATABRICKS_CLUSTERS_LIST_TO_DEPLOY -eq '$(ORIGIN_DATABRICKS_CLUSTERS_LIST_TO_DEPLOY)') { "" } else { $env:ORIGIN_DATABRICKS_CLUSTERS_LIST_TO_DEPLOY }

# Campo opcional
$tagsList = if ($env:ORIGIN_DATABRICKS_CLUSTERS_TAGS_JSON -eq '$(ORIGIN_DATABRICKS_CLUSTERS_TAGS_JSON)') { "" } else { $env:ORIGIN_DATABRICKS_CLUSTERS_TAGS_JSON }

# Campo opcional
$maxWorkers = if ($env:ORIGIN_DATABRICKS_CLUSTERS_POLICIES_MAX_WORKERS -eq '$(ORIGIN_DATABRICKS_CLUSTERS_POLICIES_MAX_WORKERS)') { "" } else { $env:ORIGIN_DATABRICKS_CLUSTERS_POLICIES_MAX_WORKERS }

# Campo opcional
$doNotAllowPhotonData = if ($env:ORIGIN_DATABRICKS_CLUSTERS_POLICIES_DO_NOT_ALLOW_PHOTON -eq '$(ORIGIN_DATABRICKS_CLUSTERS_POLICIES_DO_NOT_ALLOW_PHOTON)') { "false" } else { $env:ORIGIN_DATABRICKS_CLUSTERS_POLICIES_DO_NOT_ALLOW_PHOTON }

# Campo opcional
$clustersPermission = if ($env:ORIGIN_DATABRICKS_CLUSTERS_PERMISSION -eq '$(ORIGIN_DATABRICKS_CLUSTERS_PERMISSION)') { '' } else { $env:ORIGIN_DATABRICKS_CLUSTERS_PERMISSION }

$doNotAllowPhoton = $doNotAllowPhotonData.ToLower()

# Verificar si es diferente de "true" o "false" para la validación de permitir Photon
if ($doNotAllowPhoton -ne "true" -and $doNotAllowPhoton -ne "false") {
    # Lanzar una excepción si no es "true" o "false"
    throw "The value '$doNotAllowPhoton' is not a valid boolean for ORIGIN_DATABRICKS_CLUSTERS_POLICIES_DO_NOT_ALLOW_PHOTON. 'true' or 'false' was expected."
}

$validateAutoEndAtZero = $validateAutoEndAtZeroData.ToLower()
# Verificar si es diferente de "true" o "false" para la validación de permitir auto terminación en 0
if ($validateAutoEndAtZero -ne "true" -and $validateAutoEndAtZero -ne "false") {
    # Lanzar una excepción si no es "true" o "false"
    throw "The value '$validateAutoEndAtZero' is not a valid boolean for ORIGIN_DATABRICKS_CLUSTERS_POLICIES_VALIDATE_AUTO_END_AT_ZERO. 'true' or 'false' was expected."
}

# Endpoint de la API de Databricks para listar los clusters
$url = "$databricksHost/api/2.0/clusters/list"

# Convierte PSCustomObject a Hash Table
function Get-Libraries {
    param([string]$clusterId)
    # Define el endpoint del API para obtener el estado de las librerías
    $apiUrl = "$databricksHost/api/2.0/libraries/cluster-status?cluster_id=$clusterId"

    # Realiza la solicitud GET al API
    $response = Invoke-RestMethod -Uri $apiUrl -Method Get -Headers @{
        'Authorization' = "Bearer $databricksToken"
    }

    return $response.library_statuses
}

function Get-Letter-Machine {
    param([string]$machine)

    # Dividir el string en base al guion bajo "_"
    $parts = $machine -split "_"

    # Obtener la primera letra del segundo elemento
    $letter = $parts[1][0]

    return $([string]$letter).ToUpper()
}

# Función para construir el formato de permiso del cluster
function Get-Cluster-Permissions {
    param (
        [array]$permissionList,
        [string]$permissionLevel,
        [string]$permissionType
    )

    $permissions = @()

    foreach ($data in $permissionList) {
        switch ($permissionType) {
            "user_name" {
                $permissions += @{
                    user_name        = $data
                    permission_level = $permissionLevel
                }
            }
            "group_name" {
                $permissions += @{
                    group_name       = $data
                    permission_level = $permissionLevel
                }
            }
            "service_principal_name" {
                $permissions += @{
                    service_principal_name = $data
                    permission_level       = $permissionLevel
                }
            }
            Default {
                throw "The $($permissionType) field is not correct, it should be: [user_name, group_name, service_principal_name, permission_level]"
            }
        }
    }
    return @{
        "access_control_list" = @(
            $permissions
        )
    }
}

# Cabeceras de la solicitud
$headers = @{
    'Authorization' = "Bearer $databricksToken"
}

# Realiza la solicitud para obtener los clusters
$response = Get-List-Clusters -DatabricksUrl "$databricksHost/api/2.1/clusters" -DatabricksToken $databricksToken

# Verifica el estado de la respuesta y guarda la información de los clusters en un archivo JSON
if ($null -ne $response) {
    $clusters = $response

    # Asignación vacía si no hay datos
    if (-not $renameJson) {
        $renameJson = "{}"
    }

    # Asignación vacía si no hay datos y en caso de existan
    if (-not $listToDeploy) {
        $listToDeploy = @()
    }

    # Asignación vacía si no hay datos y en caso de existan
    if (-not $clustersPermission) {
        $clustersPermission = @()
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

    # Convertir JSON a un arreglo de PowerShell
    $clustersPermissionArray = $clustersPermission | ConvertFrom-Json

    # Filtra los clusters según el arreglo de exclusión
    $filteredClusters = @()
    if ($listToDeployArray.Count -eq 0) {
        $filteredClusters = $clusters
    } else {
        $filteredClusters = @($clusters | Where-Object { $listToDeployArray -contains $_.cluster_name })
    }

    $clusterLibraries = @{}
    $clusterPermissions = @()

    if ($filteredClusters) {

        $seriesOfPermittedMachines = $seriesOfPermittedMachinesData | ForEach-Object { $_.ToString().ToUpper() }
        $seriesOfPermittedMachinesJson = $seriesOfPermittedMachines | ConvertFrom-Json

        if ($seriesOfPermittedMachinesJson) {
            # Se valida si las máquinas se encuentran en las máquinas de la política
            $filter = @($filteredClusters | Where-Object { $seriesOfPermittedMachinesJson -notcontains $(Get-Letter-Machine -machine $_.node_type_id) })
            if ($filter) {
                throw "Machine Series Policy: There is at least one Cluster that is not using one of the allowed machines: $seriesOfPermittedMachines"
            }
        }

        if (-not [string]::IsNullOrEmpty($maxWorkers)) {
            # Se realiza la primera validación que es la cantidad de workers
            $clustersWithMaxWorkers = $filteredClusters | Where-Object { $([int]$_.autoscale.max_workers) -gt $([int]$maxWorkers) }

            if ($clustersWithMaxWorkers) {
                throw "Workers policy: There are clusters that exceed the maximum number of workers which is $maxWorkers"
            }
        }

        if ($doNotAllowPhoton -eq "true") {
            # Se realiza la segunda validación que es validar si está habilitado el PHOTON
            $clustersWithMaxWorkers = $filteredClusters | Where-Object { $_.runtime_engine -eq "PHOTON" }

            if ($clustersWithMaxWorkers) {
                throw "PHOTON Policy: There is at least one Cluster that has PHOTON active"
            }
        }

        if ($validateAutoEndAtZero -eq "true") {
            # Se realiza la segunda validación que es validar si está habilitado el PHOTON
            $clustersWithMaxWorkers = $filteredClusters | Where-Object { $_.autotermination_minutes -eq 0 }

            if ($clustersWithMaxWorkers) {
                throw "Auto-end policy at 0: There is at least one Cluster that has the auto-end policy at 0"
            }
        }

        if (-not [string]::IsNullOrEmpty($maximumAmountOfCpus)) {
            # Se realiza la tercera validación para no sobrepasar la cantidad de CPUS
            $responseNodeTypes = Invoke-RestMethod -Method Get -Uri "$databricksHost/api/2.1/clusters/list-node-types" -Headers $headers
            $nodeTypes = $responseNodeTypes.node_types
            foreach ($cluster in $filteredClusters) {
                $nodeType = $nodeTypes | Where-Object { $_.node_type_id -eq $cluster.node_type_id }
                # Si la CPUS (cores) supera la cantidad de CPUS parametrizadas se lanza error
                if ($([int]$nodeType.num_cores) -gt $([int]$maximumAmountOfCpus)) {
                    throw "CPUS Policy: Cluster $($cluster.cluster_name) exceeds the maximum CPUS which is $maximumAmountOfCpus"
                }
            }
        }

        # Generar un arreglo de los permisos para los Clusters
        if ($clustersPermissionArray) {
            foreach ($permission in $clustersPermissionArray) {

                if ($permission.CLUSTER_NAME) {
                    # Se valida que exista el ID para el nombre del CLuster dado
                    $filteredClustersFilter = $filteredClusters | Where-Object { $_.cluster_name -ieq $permission.CLUSTER_NAME }

                    $clusterId = $filteredClustersFilter.cluster_id

                    if ($permission.PERMISSION_LEVEL -ne "CAN_RESTART") {
                        throw "Permission levels other than CAN_RESTART cannot be set in the permissions settings."
                    }
    
                    # Si existe el nombre, se guarda el permiso con el id del cluster para luego guardar toda la información
                    if ($clusterId) {
                        $permissionToSave = Get-Cluster-Permissions -permissionList $permission.PERMISSION_LIST -permissionLevel $permission.PERMISSION_LEVEL -permissionType $permission.PERMISSION_TYPE
                        $clusterPermissions += @{
                            cluster_id = $clusterId
                            data       = $permissionToSave
                        }
                    }
                    else {
                        throw "There is no cluster with name: $($permission.CLUSTER_NAME)"
                    }
                }
                else {
                    throw "There is at least one permission that Cluster does not have"
                }
    
            }
        }

        # Renombra los clusters según el mapa de renombres
        foreach ($cluster in $filteredClusters) {
        
            if ($renameMap.ContainsKey($cluster.cluster_name)) {
                $cluster.cluster_name = $renameMap[$cluster.cluster_name]
            }

            if (-not [string]::IsNullOrEmpty($tagsList)) {
                $tagsListJson = $tagsList | ConvertFrom-Json
                # Verifica si 'custom_tags' existe, y si no, la añade
                if (-not $cluster.PSObject.Properties['custom_tags']) {
                    Write-Host "Parameterized tags are added"
                    $cluster | Add-Member -MemberType NoteProperty -Name 'custom_tags' -Value $tagsListJson
                }
                else {
                    Write-Host "Custom_tags are replaced by parameterized ones"
                    $cluster.custom_tags = $tagsListJson
                }
            }
            else {
                Write-Host "There are no tags to add in cluster $($cluster.cluster_name)"
            }
        }

        # Generar un arreglo de las librerías
        foreach ($cluster in $filteredClusters) {

            $libraries = Get-Libraries -clusterId $cluster.cluster_id

            if ($libraries) {
                $clusterLibraries[$cluster.cluster_id] = $libraries
            }
        }
    }
    else {
        Write-Host "There are no Clusters to process"
    }

    #Proceso para guardar las policy de los Cluster

    # Endpoint de la API de Databricks para listar las políticas
    $url = "$databricksHost/api/2.0/policies/clusters/list"
    $clusterPolicies = @()

    $response = Invoke-RestMethod -Method Get -Uri $url -Headers $headers
    
    Write-Host $response

    # Se valida que existan políticas
    if (($null -ne $response) -and ($null -ne $response.policies)) {
        $clusterPolicies = $response.policies
    }

    # Guarda la información de las librerías en un archivo JSON
    $clusterPolicies | ConvertTo-Json -Depth 4 | Out-File -FilePath "cluster_policies.json" -Encoding utf8
    Write-Host "Cluster Policies information saved to cluster_policies.json"

    # Guarda la información de las librerías en un archivo JSON
    if ($clusterLibraries.Count -eq 0) {
        $clusterLibraries = @()
    }
    $clusterLibraries | ConvertTo-Json -Depth 4 | Out-File -FilePath "libraries.json" -Encoding utf8
    Write-Host "Libraries information saved to libraries.json"

    # Guarda la información de las librerías en un archivo JSON
    if ($clusterPermissions.Count -eq 0) {
        $clusterPermissions = @()
    }
    $clusterPermissions | ConvertTo-Json -Depth 4 | Out-File -FilePath "cluster_permissions.json" -Encoding utf8
    Write-Host "Cluster permissions saved to cluster_permissions.json"

    # Guarda la información de los clusters en un archivo JSON
    if ($filteredClusters.Count -eq 0) {
        $filteredClusters = @()
    }
    $filteredClusters | ConvertTo-Json -Depth 4 | Out-File -FilePath "clusters.json" -Encoding utf8
    Write-Host "Cluster information stored in clusters.json"

}
else {

    # Se guardan los datos vacíos
    @() | ConvertTo-Json -Depth 4 | Out-File -FilePath "cluster_policies.json" -Encoding utf8
    @() | ConvertTo-Json -Depth 4 | Out-File -FilePath "libraries.json" -Encoding utf8
    @() | ConvertTo-Json -Depth 4 | Out-File -FilePath "cluster_permissions.json" -Encoding utf8
    @() | ConvertTo-Json -Depth 4 | Out-File -FilePath "clusters.json" -Encoding utf8

    Write-Host "Could not get clusters"
}