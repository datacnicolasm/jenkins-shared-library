# Databricks
# Script for deploying Clusters
# BPT <-|-> Cloud Lead <-|-> Andres Elias Carrascal Verona <-|-> v1.1

param (
    [string]$FilePathResources
)

# Importación de otros archivos PS1
. "$PSScriptRoot\DatabricksFunctionsClusters.ps1"

# Se obtienen todos los JSON que se utilizan en la construcción de clusters
$JsonFilePathClusters = "$filePathResources/clusters.json"
$JsonFilePathLibraries = "$filePathResources/libraries.json"
$JsonFilePathClusterPermissions = "$filePathResources/cluster_permissions.json"
$JsonFilePathClusterPolicies = "$filePathResources/cluster_policies.json"

# Obtén el token desde la variable de entorno

# Campo obligatorio
$databricksToken = $env:DATABRICKS_DESTINATION_TOKEN

# Campo obligatorio
$databricksHost = $env:DEPLOY_DATABRICKS_HOST

# Lee el archivo JSON de clusters y librerías
$jsonContentClusters = Get-Content -Path $JsonFilePathClusters | ConvertFrom-Json
$jsonContentLibraries = Get-Content -Path $JsonFilePathLibraries | ConvertFrom-Json
$jsonContentClusterPermissions = Get-Content -Path $JsonFilePathClusterPermissions | ConvertFrom-Json
$jsonContentClusterPolicies = Get-Content -Path $JsonFilePathClusterPolicies | ConvertFrom-Json

# Definir la URL base de la API de Databricks
$databricksUrl = "$databricksHost/api/2.0/clusters"

# Función para crear librerías en un ClusterID específico
function Add-Libraries {
    param (
        [string]$clusterId,
        [PSObject]$librariesConf
    )

    # Arreglo que va a contener todos las librerías
    $librariesArray = @()

    # Se recorre cada librería y se obtiene solo al información del library, los otros componentes no se necesitan
    foreach ($library in $librariesConf) {
        $librariesArray += $library.library
    }

    # Define el payload para crear la librería
    $payload = @{
        cluster_id = $clusterId
        libraries  = $librariesArray
    }

    # Convierte el payload a JSON
    $jsonPayload = $payload | ConvertTo-Json -Depth 4

    # Define el endpoint del API para agregar librerías al cluster
    $apiUrl = "$databricksHost/api/2.0/libraries/install"

    # Realiza la solicitud POST al API para agregar la librería
    try {
        Invoke-RestMethod -Uri $apiUrl -Method Post -Headers @{
            "Authorization" = "Bearer $databricksToken"
            "Content-Type"  = "application/json"
        } -Body $jsonPayload
        
        Write-Output "Library added to cluster $clusterId"
    }
    catch {
        $errorMessage = $_
        Write-Error "Failed to create libraries for cluster $($cluterId): $errorMessage"
    }
}

# Función para crear un Cluster
function New-Cluster {
    param (
        [PSObject]$clusterConfig
    )
    $bodyJson = $clusterConfig | ConvertTo-Json -Depth 10
    $response = Invoke-RestMethod -Uri "$databricksUrl/create" -Method Post -Headers @{
        Authorization = "Bearer $databricksToken"
    } -Body $bodyJson
    return $response
}

# Función para asignar permisos
function Add-Permission-For-Cluster {
    param (
        [PSObject]$permission,
        [PSObject]$cluterId
    )
    try {
        $bodyJson = $permission | ConvertTo-Json -Depth 10
        $response = Invoke-RestMethod -Uri "$databricksHost/api/2.0/permissions/clusters/$cluterId" -Method Put -Headers @{
            Authorization = "Bearer $databricksToken"
        } -Body $bodyJson
        return $response
    }
    catch {
        $errorMessage = $_
        Write-Error "Failed to create permissions for cluster $($cluterId): $errorMessage"
        return ''
    }
}

function Add-Policy {
    param (
        [PSObject]$policy
    )

    $data = @{
        definition = $policy.definition
        name       = $policy.name
    }

    try {
        $bodyJson = $data | ConvertTo-Json -Depth 2
        $response = Invoke-RestMethod -Uri "$databricksHost/api/2.0/policies/clusters/create" -Method Post -Headers @{
            Authorization = "Bearer $databricksToken"
        } -Body $bodyJson
        return $response
    }
    catch {
        $errorMessage = $_
        Write-Error "Failed to create permissions for cluster $($cluterId): $errorMessage"
        return ''
    }
}

if ($null -ne $jsonContentClusters) {

    # Se genera la estructura de policies para clusters
    $data = Invoke-RestMethod -Uri "$databricksHost/api/2.0/policies/clusters/list" -Method Get -Headers @{
        Authorization = "Bearer $databricksToken"
    }

    $policies = $data.policies

    $clusterPolicies = @()

    foreach ($policy in $jsonContentClusterPolicies) {

        # Se valida si la política existe
        $filter = $policies | Where-Object { $_.name -ieq $policy.name }

        # Si existe se toma el ID de despliegue para remplazarlo en los clusters
        # Si no existe, se crea y se toma el ID de despliegue para remplazarlo en los clusters
        if ($filter) {
            $clusterPolicies += @{
                name      = $policy.name
                id        = $policy.policy_id
                deploy_id = $filter.policy_id
            }
        }
        else {
            $savedPolicy = Add-Policy -policy $policy
            Write-Host "Se crea política para Clusters con ID $($savedPolicy.policy_id)"
            $clusterPolicies += @{
                name      = $policy.name
                id        = $policy.policy_id
                deploy_id = $savedPolicy.policy_id
            }
        }

    }

    # Realiza la solicitud para obtener los jobs
    $responseClusters = Get-List-Clusters -DatabricksUrl $databricksUrl -DatabricksToken $databricksToken

    # Arreglo de hashtables
    $clustersInfo = @()
    
    # Itera sobre cada Cluster en el archivo JSON
    foreach ($cluster in $jsonContentClusters) {
        # Verifica si el Cluster ya existe
        $matchingCluster = $responseClusters | Where-Object { $_.cluster_name -ieq $cluster.cluster_name }
        if (-not $matchingCluster) {

            # Se valida que policy tiene asociado y se cambia el id que tiene la policy en el databricks de despliegue
            if ($cluster.policy_id) {
                $data = $clusterPolicies | Where-Object { $_.id -eq $cluster.policy_id }
                $cluster.policy_id = $data.deploy_id
            }

            # Si no existe, crea el Cluster
            $result = New-Cluster -clusterConfig $cluster
            Write-Output "Cluster with ID: $($result.cluster_id) was created"

            # Se inicia el proceso para crear las librerías
            $libraries = $jsonContentLibraries.$($cluster.cluster_id)

            if ($libraries) {
                # Llama a la función para agregar las librerías al ClusterID actual
                Add-Libraries -clusterId $result.cluster_id -libraries $libraries
            }

            # Se genera un hashtables para saber cual es el ID nuevo y el ID anterior en la creación de los Clusters
            $payload = @{
                cluster_id_origin      = $cluster.cluster_id
                cluster_id_destination = $result.cluster_id
            }

            $clustersInfo += $payload

        }
        else {
            # Se genera un hashtables para saber cual es el ID nuevo y el ID anterior en la creación de los Clusters
            $payload = @{
                cluster_id_origin      = $cluster.cluster_id
                cluster_id_destination = $matchingCluster.cluster_id
            }
            
            $clustersInfo += $payload
            
            Write-Output "Cluster $($cluster.cluster_name) already exists."
        }
    }

    if ($jsonContentClusterPermissions) {
       
        foreach ($permission in $jsonContentClusterPermissions) {

            $result = $clustersInfo | Where-Object { $_.cluster_id_origin -eq $permission.cluster_id }

            $clusterId = $result.cluster_id_destination
            
            if ($clusterId) {
                Add-Permission-For-Cluster -permission $permission.data -cluterId $clusterId
                Write-Output "Permissions created for Cluster $clusterId"
            }

        }
    }

    $clustersInfoJson = $clustersInfo | ConvertTo-Json -Compress

    # Write-Host "##vso[task.setvariable variable=ClustersId;isOutput=true]$clustersInfoJson"
    # Adaptacion para Jenkins
    Write-Host "ClustersId=$clustersInfoJson"
    $clustersInfoJson | ConvertTo-Json -Depth 4 | Out-File -FilePath "clustersInfoJson.json" -Encoding utf8

}
else {
    Write-Output "There are no Clusters to create"
}