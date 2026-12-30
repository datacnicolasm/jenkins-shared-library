# Obtener listado de clusters
function Get-List-CLusters {
    param (
        [string]$DatabricksUrl,
        [string]$DatabricksToken
    )

    $responseClusters = @()
    $hasMore = $true
    $query = "$DatabricksUrl/list?page_size=100"
    $url = $query

    # Mientras existan más datos se realiza la consulta
    while ($hasMore) {
        
        $response = Invoke-RestMethod -Uri $query -Method Get -Headers @{
            Authorization = "Bearer $databricksToken"
        }

        if ($response.clusters) {
            $responseClusters += $response.clusters 
        }

        $hasMore = if ($response.next_page_token) { $true } else { $false }

        if ($hasMore) {
            $query = "$url&page_token=$($response.next_page_token)"
        }

    }

    return $responseClusters

}