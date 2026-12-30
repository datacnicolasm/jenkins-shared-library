# Databricks
# Script for deploying Jobs
# BPT <-|-> Cloud Lead <-|-> Andres Elias Carrascal Verona <-|-> v1.1

param (
    [string]$FilePathResources
)

# Importación de otros archivos PS1
. "$PSScriptRoot\DatabricksFunctionsJobs.ps1"

# Obtén el token desde la variable de entorno

# Campo obligatorio
$databricksToken = $env:DATABRICKS_DESTINATION_TOKEN

# Campo obligatorio
$databricksHost = $env:DEPLOY_DATABRICKS_HOST

# Campo opcional
$expandTask = if ($env:ORIGIN_DATABRICKS_JOB_EXPAND_TASKS -eq '$(ORIGIN_DATABRICKS_JOB_EXPAND_TASKS)') { "true" } else { $env:ORIGIN_DATABRICKS_JOB_EXPAND_TASKS }

# Campo obligatorio
$JsonFileClustersIds = if ($env:CLUSTERS_ID -eq '$(SetClustersId.ClustersId)') { "" } else { $env:CLUSTERS_ID }

# Se obtienen las rutas de los archivos a usar
$JsonFilePathJobs = "$filePathResources/jobs.json"

# Se obtiene la ruta de las politicas
$JsonFilePathClusterPolicies = "$filePathResources/cluster_policies.json"

# Convertir el texto a minúsculas
$expandTaskValue = $expandTask.ToLower()

# Verificar si es diferente de "true" o "false"
if ($expandTaskValue -ne "true" -and $expandTaskValue -ne "false") {
    # Lanzar una excepción si no es "true" o "false"
    throw "The value '$expandTaskValue' is not a valid boolean. 'true' or 'false' was expected."
}

# Lee el archivo JSON de clusters y librerías
$jsonContentJobs = Get-Content -Path $JsonFilePathJobs | ConvertFrom-Json

# Lee el archivod e politicas
$jsonContentClusterPolicies = Get-Content -Path $JsonFilePathClusterPolicies | ConvertFrom-Json

# Definir la URL base de la API de Databricks
$databricksUrl = "$databricksHost/api/2.1/jobs"

# Función para crear un Job
function New-Job {
    param (
        [PSObject]$jobConfig
    )
    $bodyJson = $jobConfig | ConvertTo-Json -Depth 10
    $response = Invoke-RestMethod -Uri "$databricksUrl/create" -Method Post -Headers @{
        Authorization = "Bearer $databricksToken"
    } -Body $bodyJson
    return $response
}

# Función para crear políticas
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

# Función encargada de crear en caso de ser necesario una política o usar políticas existente para asignarlo a un Job con el nuevo ID
function Get-Policy-Clusters {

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
            Write-Host "Policy is created for Clusters with ID $($savedPolicy.policy_id)"
            $clusterPolicies += @{
                name      = $policy.name
                id        = $policy.policy_id
                deploy_id = $savedPolicy.policy_id
            }
        }

    }

    return $clusterPolicies
}

if ($null -ne $jsonContentJobs -and $null -ne $JsonFileClustersIds) {

    # Antes de convertir los ID de los clusters se valida que si vengan
    Write-Host $JsonFileClustersIds
    Write-Host $JsonFileClustersIds
    Write-Host $JsonFileClustersIds
    if ($null -ne $JsonFileClustersIds) {
        $jsonContentClustersIds = $JsonFileClustersIds | ConvertFrom-Json
    }

    # Realiza la solicitud para obtener los jobs
    $responseJobs = Get-List-Jobs -ExpandTasks $expandTaskValue -DatabricksUrl $databricksUrl -DatabricksToken $databricksToken
    
    $jobsToCreated = @()
    
    # Itera sobre cada Jobs en el archivo JSON y valida la asignación de un ID de cluster 
    foreach ($job in $jsonContentJobs) {

        # Verifica si el Jobs ya existe
        if (-not ($responseJobs | Where-Object { $_.settings.name -ieq $job.settings.name })) {
            
            # Si el usuario exportó toda la configuración de los Jobs, se realiza el cambio del ID del Cluster origin al ID del CLuster de destino
            if ($expandTask -eq "true") {
                Write-Output "Cluster validation process starts in Jobs"
                foreach ($task in $job.settings.tasks) {
                    # Se valida que tenga un Cluster asociado
                    if ((-not [string]::IsNullOrEmpty($task.existing_cluster_id))) {
                        if ($jsonContentClustersIds) {
                            $clusterIdDestination = $jsonContentClustersIds | Where-Object { $_.cluster_id_origin -eq $task.existing_cluster_id } | Select-Object -ExpandProperty cluster_id_destination
                            if ($clusterIdDestination) {
                                Write-Output "Job $($job.settings.name) has changed the Cluster ID from $($task.existing_cluster_id) to $clusterIdDestination"
                                $task.existing_cluster_id = $clusterIdDestination
                            }
                            else {
                                throw "The Job $($job.settings.name) is associated with a Cluster that was not deployed"
                            }
                        }
                        else {
                            throw "The Job $($job.settings.name) is associated with a Cluster that was not deployed"
                        }
                    }
                    else {
                        Write-Output "The job has no Cluster to change"
                    }
                }
            }
            else {
                Write-Output "No changes were made to the CLuster IDs due to the export settings"
            }
            $jobsToCreated += $job
        }
        else {
            Write-Output "Job $($job.settings.name) already exists."
        }
    }

    $clusterPolicies = @()

    # Itera sobre cada Jobs y valida si necesitan un policy o no para asignarla y luego crea los Jobs
    foreach ($job in $jobsToCreated) {
        # Se valida que policy tiene asociado y se cambia el id que tiene la policy en el databricks de despliegue
        if ($job.settings -and $job.settings.job_clusters -and $job.settings.job_clusters.Count -gt 0) {
            foreach ($cluster in $job.settings.job_clusters) {
                if ($cluster.new_cluster -and $cluster.new_cluster.policy_id) {
                    if ($clusterPolicies.Count -eq 0) {
                        $clusterPolicies = Get-Policy-Clusters
                        $data = $clusterPolicies | Where-Object { $_.id -eq $cluster.new_cluster.policy_id }
                        $cluster.new_cluster.policy_id = $data.deploy_id
                    }
                    else {
                        $data = $clusterPolicies | Where-Object { $_.id -eq $cluster.new_cluster.policy_id }
                        $cluster.new_cluster.policy_id = $data.deploy_id
                    }
                }
            }
        }
        $result = New-Job -jobConfig $job.settings
        Write-Output "Job with ID: $($result.job_id) was created"
    }
}
else {
    Write-Output "There are no Jobs to create"
}