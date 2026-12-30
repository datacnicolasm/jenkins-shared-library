# Databricks
# Script for building Jobs
# BPT <-|-> Cloud Lead <-|-> Andres Elias Carrascal Verona <-|-> v1.1

# Importación de otros archivos PS1
. "$PSScriptRoot\DatabricksFunctionsJobs.ps1"

# Campo obligatorio
$databricksHost = $env:DATABRICKS_HOST

# Campo obligatorio
$databricksToken = $env:DATABRICKS_ORIGIN_TOKEN

# Campo opcional
$expandTask = if ($env:ORIGIN_DATABRICKS_JOB_EXPAND_TASKS -eq '$(ORIGIN_DATABRICKS_JOB_EXPAND_TASKS)') { "true" } else { $env:ORIGIN_DATABRICKS_JOB_EXPAND_TASKS }

# Campo opcional
$renameJobsJson = if ($env:ORIGIN_DATABRICKS_JOB_RENAME_JSON -eq '$(ORIGIN_DATABRICKS_JOB_RENAME_JSON)') { "" } else { $env:ORIGIN_DATABRICKS_JOB_RENAME_JSON }

# Campo opcional
$renameParametersJson = if ($env:ORIGIN_DATABRICKS_JOB_RENAME_PARAMETERS -eq '$(ORIGIN_DATABRICKS_JOB_RENAME_PARAMETERS)') { "" } else { $env:ORIGIN_DATABRICKS_JOB_RENAME_PARAMETERS }

# Campo opcional
$listToDeploy = if ($env:ORIGIN_DATABRICKS_JOBS_LIST_TO_DEPLOY -eq '$(ORIGIN_DATABRICKS_JOBS_LIST_TO_DEPLOY)') { "" } else { $env:ORIGIN_DATABRICKS_JOBS_LIST_TO_DEPLOY }

# Campo opcional #
$tagsList = if ($env:ORIGIN_DATABRICKS_JOBS_TAGS_JSON -eq '$(ORIGIN_DATABRICKS_JOBS_TAGS_JSON)') { "" } else { $env:ORIGIN_DATABRICKS_JOBS_TAGS_JSON }

# Campo opcional
$componetsExcludeList = if ($env:CONF_COMPONENTS_EXCLUDE_LIST -eq '$(CONF_COMPONENTS_EXCLUDE_LIST)') { "" } else { $env:CONF_COMPONENTS_EXCLUDE_LIST }

# Campo obligatorio
$folderDestinationName = $env:CONF_FOLDER_DESTINATION_NAME

# Campo obligatorio
$rootArtifact = $env:CONF_ROOT_ARTIFACT

# Convertir el texto a minúsculas
$expandTaskValue = $expandTask.ToLower()

# Verificar si es diferente de "true" o "false"
if ($expandTaskValue -ne "true" -and $expandTaskValue -ne "false") {
    # Lanzar una excepción si no es "true" o "false"
    throw "The value '$expandTaskValue' is not a valid boolean. 'true' or 'false' was expected."
}

# Endpoint de la API de Databricks para listar los jobs
$url = "$databricksHost/api/2.1/jobs/list?expand_tasks=$expandTaskValue"

# Realiza la solicitud para obtener los jobs
$response = Get-List-Jobs -ExpandTasks $expandTaskValue -DatabricksUrl "$databricksHost/api/2.1/jobs" -DatabricksToken $databricksToken

# Verifica el estado de la respuesta y guarda la información de los jobs en un archivo JSON
if ($null -ne $response) {
    
    $jobsList = $response

    # Asignación vacía si no hay datos y en caso de existan
    if (-not $listToDeploy) {
        $listToDeploy = @()
    }

    # Asignación vacía si no hay datos
    if (-not $renameJobsJson) {
        $renameJobsJson = "{}"
    }

    # Se convierte a arreglo
    if (-not $componetsExcludeList) {
        $componetsExcludeList = @()
    }

    # Se convierte a JSON de PS1
    $renameObject = $renameJobsJson | ConvertFrom-Json
    
    # Convertir PSCustomObject a Hash Table
    $renameMap = @{}
    foreach ($property in $renameObject.PSObject.Properties) {
        $renameMap[$property.Name] = $property.Value
    }

    # Convertir JSON a un arreglo de PowerShell
    $listToDeployArray = $listToDeploy | ConvertFrom-Json

    # Convertir JSON a un arreglo de PowerShell
    $componetsExcludeListArray = $componetsExcludeList | ConvertFrom-Json

    # Filtra los jobs según el arreglo de exclusión
    $filteredJobs = @()
    if ($listToDeployArray.Count -eq 0) {
        $filteredJobs = $jobsList
    }
    else {
        $filteredJobs = @($jobsList | Where-Object { $listToDeployArray -contains $_.settings.name })
    }

    $jobs = @()

    # Debido a que los parámetros de run_as_owner, webhook_notifications y parameters no vienen en el listado se consultan los jobs uno a uno por aparte
    foreach ($job in $filteredJobs) {
        $response = Invoke-RestMethod -Uri "$databricksHost/api/2.1/jobs/get?job_id=$($job.job_id)" -Method Get -Headers @{
            Authorization = "Bearer $DatabricksToken"
        }
        $jobs += $response
    }

    $filteredJobs = $jobs

    # Proceso para el cambio de nombre en parametros
    if (-not $renameParametersJson) {
        $renameParametersJson = "{}"
    }

    # Se convierte a JSON de PS1
    $renameObjectParameters = $renameParametersJson | ConvertFrom-Json

    # Convertir PSCustomObject a Hash Table
    $renameMapParameters = @{}
    foreach ($property in $renameObjectParameters.PSObject.Properties) {
        $renameMapParameters[$property.Name] = $property.Value
    }

    if ($filteredJobs) {
        foreach ($job in $filteredJobs) {

            # Se valida el cambio nombres en parametros
            if ($renameMapParameters.ContainsKey($job.settings.name)) {
                $parametersToChange = $renameMapParameters[$job.settings.name]
                if ($parametersToChange) {
                    $hashTable = @{}
                    $parametersToChange.PSObject.Properties | ForEach-Object { $hashTable[$_.Name] = $_.Value }
                    foreach ($item in $job.settings.parameters) {                     
                        if ($hashTable.ContainsKey($item.name)) {
                            Write-Host "Changed parameter $($item.name) from $($item.default) to $($hashTable[$item.name]) in Job $($job.settings.name)"
                            $item.default = $hashTable[$item.name]
                        }
                    }
                }
            }

            Write-Host "Processing the Job $($job.settings.name)"

            # Se realiza la asignación del run as
            <#             if (-not $job.settings.PSObject.Properties['run_as']) {
                $job.settings | Add-Member -MemberType NoteProperty -Name "run_as" -Value @{
                    user_name = $job.run_as_user_name
                }
            } #>
    
            if (-not [string]::IsNullOrEmpty($tagsList)) {
                $tagsListJson = $tagsList | ConvertFrom-Json
                # Verifica si 'custom_tags' existe, y si no, la añade
                if (-not $job.settings.PSObject.Properties['tags']) {
                    Write-Host "Parameterized tags are added"
                    $job.settings | Add-Member -MemberType NoteProperty -Name 'tags' -Value $tagsListJson
                }
                else {
                    Write-Host "Tags are replaced by parameterized ones"
                    $job.settings.tags = $tagsListJson
                }
            }
            else {
                Write-Host "There are no tags to add"
            }
    
            # Se realiza el cambio de nombres si el usuario realizó la configuración para el cambio
            if ($renameMap.ContainsKey($job.settings.name)) {
                $job.settings.name = $renameMap[$job.settings.name]
            }
    
            # Se modifica la ruta de los path en caso de ser necesarios
            if ($expandTaskValue -eq "true") {
                if (($null -ne $job) -and ($null -ne $job.settings) -and ($null -ne $job.settings.tasks)) {
                    $tasks = $job.settings.tasks
                    if ($null -ne $tasks) {                                
                        foreach ($task in $tasks) {
                            if ($task.PSObject.Properties['for_each_task']) {
                                if ($task.for_each_task.task.PSObject.Properties['notebook_task']) {
                                    $task.for_each_task.task.notebook_task.notebook_path = "$folderDestinationName/$rootArtifact/" + ($task.for_each_task.task.notebook_task.notebook_path -replace ".*$rootArtifact/", "")
                                }
                                else {
                                    Write-Host "for_each_task doesn't have a notebook"
                                }
                            }
                            else {
                                if ($task.PSObject.Properties['notebook_task']) {
                                    $task.notebook_task.notebook_path = "$folderDestinationName/$rootArtifact/" + ($task.notebook_task.notebook_path -replace ".*$rootArtifact/", "")
                                }
                                else {
                                    Write-Host "The task doesn't have a notebook"
                                }
                            } 
                        }
                    }
                }
            }
    
        }
        Write-Host "Job information stored in jobs.json"
    }
    else {
        Write-Host "There are no Jobs to process"
    }

    # Se valida que en caso de que los clusters fueran excluidos, se generen las políticas de Clusters por si se llegan a necesitar en los Jobs
    if ($componetsExcludeListArray -and ($componetsExcludeListArray -contains "CLUSTERS")) {
        # Endpoint de la API de Databricks para listar las políticas
        $url = "$databricksHost/api/2.0/policies/clusters/list"
        $clusterPolicies = @()

        $response = Invoke-RestMethod -Method Get -Uri $url -Headers @{
            'Authorization' = "Bearer $databricksToken"
        }

        # Se valida que existan políticas
        if (($null -ne $response) -and ($null -ne $response.policies)) {
            $clusterPolicies = $response.policies
        }

        # Guarda la información de las librerías en un archivo JSON
        $clusterPolicies | ConvertTo-Json -Depth 4 | Out-File -FilePath "cluster_policies.json" -Encoding utf8
        Write-Host "Cluster Policies information saved to cluster_policies.json"
    }

    if ($filteredJobs.Count -eq 0) {
        $filteredJobs = @()
    }

    # Guarda la información de los jobs en un archivo JSON
    $filteredJobs | ConvertTo-Json -Depth 10 | Out-File -FilePath "jobs.json" -Encoding utf8

}
else {
    # Se guardan los datos vacíos
    @() | ConvertTo-Json -Depth 10 | Out-File -FilePath "jobs.json" -Encoding utf8
    if ($componetsExcludeListArray -and ($componetsExcludeListArray -contains "CLUSTERS")) {
        @() | ConvertTo-Json -Depth 4 | Out-File -FilePath "cluster_policies.json" -Encoding utf8
    }
    Write-Host "Failed to get jobs"
}