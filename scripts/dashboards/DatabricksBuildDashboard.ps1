# Campo obligatorio
$databricksHost = $env:DATABRICKS_HOST

# Campo obligatorio
$databricksToken = $env:DATABRICKS_ORIGIN_TOKEN

Write-Host "The process to obtain the Dashboard begins."
$dashboardsData = Invoke-RestMethod -Uri "$databricksHost/api/2.0/lakeview/dashboards" -Method Get -Headers @{
    Authorization = "Bearer $databricksToken"
}

$dashboards = $dashboardsData.dashboards

if ($dashboards.Count -gt 0) {
    Write-Host "Dashboards were successfully consulted."
    $dashboardsWithJson = @()
    foreach ($dashboard in $dashboards) {
        $response = Invoke-RestMethod -Uri "$databricksHost/api/2.0/lakeview/dashboards/$($dashboard.dashboard_id)" -Method Get -Headers @{
            Authorization = "Bearer $databricksToken"
        }
        $dashboardsWithJson += @{
            display_name         = $response.display_name
            warehouse_id         = $response.warehouse_id
            etag                 = $response.etag
            serialized_dashboard = $response.serialized_dashboard
            parent_path          = $response.parent_path
        }
    }
    $dashboardsWithJson | ConvertTo-Json -Depth 4 | Out-File -FilePath "dashboards.json" -Encoding utf8
    Write-Host "Dashboard information is saved in dashboards.json."
}
else {
    Write-Host "There are no Dashboards to deploy."
}