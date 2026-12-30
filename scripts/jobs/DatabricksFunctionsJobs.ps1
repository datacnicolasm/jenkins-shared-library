# Obtener el listado de Jobs
function Get-List-Jobs {
    param (
        [string]$ExpandTasks,
        [string]$DatabricksUrl,
        [string]$DatabricksToken
    )
    
    $responseJobs = @()
    $hasMore = $true
    $query = "$DatabricksUrl/list?expand_tasks=$ExpandTasks&limit=100"
    $url = $query

    # Mientras existan más datos se realiza la consulta
    while ($hasMore) {
            
        $response = Invoke-RestMethod -Uri $query -Method Get -Headers @{
            Authorization = "Bearer $DatabricksToken"
        }
    
        if ($response.jobs) {
            $responseJobs += $response.jobs
        }
    
        $hasMore = $response.has_more
    
        if ($hasMore) {
            $query = "$url&page_token=$($response.next_page_token)"
        }
    
    }
    
    return $responseJobs
}