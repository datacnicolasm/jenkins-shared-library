param (
    [string]$FilePathResources
)

# Campo obligatorio
$JsonFilePathDashboards = "$filePathResources/dashboards.json"

# Campo obligatorio
$databricksHost = $env:DEPLOY_DATABRICKS_HOST

# Campo obligatorio
$databricksToken = $env:DATABRICKS_DESTINATION_TOKEN

# Verificar si el archivo existe
if (Test-Path -Path $JsonFilePathDashboards) {
    # Lee el archivo JSON de los dashboards
    $jsonContentDashboards = Get-Content -Path $JsonFilePathDashboards | ConvertFrom-Json

    Write-Host "It starts with the process of creating dashboards."

    function New-Folder {
        Write-Host "The folder does not exist. Creating..."
    
        # Crear el folder
        $createUri = "$databricksHost/api/2.0/workspace/mkdirs"
        $body = @{
            path = $folderPath
        } | ConvertTo-Json

        $createResponse = Invoke-RestMethod -Uri $createUri -Method Post -Headers @{
            Authorization = "Bearer $databricksToken"
        } -Body $body -ContentType "application/json"

        if ($createResponse) {
            Write-Host "Folder created successfully: $folderPath."
        }
        else {
            Write-Host "There was an error creating the folder."
        }
    }

    function Find-Folder-Existence {
        param(
            [String]$folderPath
        )

        Write-Host "The process to validate the folder for the Dashboard begins."

        # Validar si el folder existe
        try {
            $uri = "$databricksHost/api/2.0/workspace/list?path=$folderPath"
            $response = Invoke-RestMethod -Uri $uri -Method Get -Headers @{
                Authorization = "Bearer $databricksToken"
            }
            if ($null -ne $response) {
                Write-Host "The folder exists: $folderPath."
            }
            else {
                New-Folder
            }
        }
        catch {
            New-Folder
        }

    }

    # Valdia que existan datos en el JSON
    if ($null -ne $jsonContentDashboards) {

        Write-Host "The source dashboards are consulted to validate stocks."
        $response = Invoke-RestMethod -Uri "$databricksHost/api/2.0/lakeview/dashboards" -Method Get -Headers @{
            Authorization = "Bearer $databricksToken"
        }
    
        # Almacenará los paths que se validaron si existen para no volver a validar paths ya validados (Paths para los Dashboard)
        $parentpath = @()

        # Itera sobre cada dashboard en el archivo JSON
        foreach ($dashboard in $jsonContentDashboards) {

            # Verifica si el dashboard ya existe
            $matchingDashboard = $response.dashboards | Where-Object { $_.display_name -ieq $dashboard.display_name }

            if (-not $matchingDashboard) {

                $response = $parentpath | Where-Object { $_ -eq $dashboard.parent_path }
                # En caso de que exista valida que exista el folder donde va a quedar
                if ($response) {
                    Write-Output "The path for the Dashboard $($dashboard.display_name) has already been validated."
                }
                else {
                    Find-Folder-Existence -folderPath $dashboard.parent_path
                    Write-Output "The path for the dashboard $($dashboard.display_name) is validated."
                    $parentpath += $dashboard.parent_path
                }

                # Se convierte para luego guardarlo
                $dashboardToSave = $dashboard | ConvertTo-Json -Depth 2

                # Si no existe, crea el dashboard
                $response = Invoke-RestMethod -Uri "$databricksHost/api/2.0/lakeview/dashboards" -Method Post -Headers @{
                    Authorization = "Bearer $databricksToken"
                } -Body $dashboardToSave

                Write-Host "Dashboard $($dashboard.display_name) was created, result: $response."
            }
            else {
                Write-Output "The dashboard $($dashboard.display_name) already exists."
            }
        }

    }
    else {
        Write-Output "There are no dashboards to create."
    }
}
else {
    Write-Host "There is no dashboard to process"
}