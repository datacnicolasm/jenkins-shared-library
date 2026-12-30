# Runs one script from scripts/ against an in-memory fake of the Databricks and
# Microsoft Entra APIs. Invoke-RestMethod is replaced, so nothing leaves the machine.
# Every request is appended to $env:MOCK_LOG as one JSON line.
param(
    [Parameter(Mandatory)][string]$Script,
    [string]$FilePathResources
)

$ErrorActionPreference = 'Stop'

function global:Invoke-RestMethod {
    param($Uri, $Method = 'Get', $Headers, $Body, $ContentType)

    $u = [uri]$Uri
    $path = $u.AbsolutePath
    $parsed = if ($Body -is [string] -and $Body) { $Body | ConvertFrom-Json } elseif ($Body) { $Body } else { $null }
    $entry = [ordered]@{ method = "$Method".ToUpper(); host = $u.Host; path = $path; query = $u.Query; auth = $(if ($Headers) { "$($Headers['Authorization'])" }); body = $parsed }
    Add-Content -Path $env:MOCK_LOG -Value ($entry | ConvertTo-Json -Depth 20 -Compress)


    $storage = 'abfss://data@originacct.dfs.core.windows.net/folder'
    $cluster = @{ cluster_id = 'c-origin'; cluster_name = 'etl'; node_type_id = 'Standard_D4s_v3'; autotermination_minutes = 30
        autoscale = @{ max_workers = 2 }; runtime_engine = 'STANDARD'; policy_id = 'p-origin' }
    $job = @{ job_id = 1; settings = @{ name = 'load'; parameters = @(@{ name = 'env'; default = 'dev' })
            tasks = @(@{ task_key = 't1'; existing_cluster_id = 'c-origin'; notebook_task = @{ notebook_path = '/Repos/dev/Live/nb' } })
            job_clusters = @(@{ job_cluster_key = 'jc'; new_cluster = @{ policy_id = 'p-origin' } }) } }
    $isTarget = $u.Host -eq 'target.invalid'

    $result = switch -Regex ("$($entry.method) $path") {
        '^POST .*/oauth2/v2.0/token$' { @{ access_token = 'fake-aad' }; break }
        '^POST /api/2.0/token/create$' { @{ token_value = 'fake-pat' }; break }
        '^GET .*/unity-catalog/catalogs$' {
            if ($isTarget) { @{ catalogs = @(@{ name = 'main' }) } }
            else { @{ catalogs = @(@{ name = 'main' }, @{ name = 'sales'; storage_root = $storage }) } }
            break
        }
        '^GET .*/unity-catalog/schemas$' {
            if ($isTarget) { @{} }
            else { @{ schemas = @(@{ name = 'raw'; catalog_name = 'sales'; full_name = 'sales.raw'; storage_root = $storage }) } }
            break
        }
        '^GET .*/unity-catalog/volumes$' {
            if ($isTarget) { @{} }
            else { @{ volumes = @(@{ name = 'files'; catalog_name = 'sales'; schema_name = 'raw'; full_name = 'sales.raw.files'; volume_type = 'MANAGED' }) } }
            break
        }
        '^GET .*/unity-catalog/external-locations$' {
            if ($isTarget) { @{} }
            else { @{ external_locations = @(@{ name = 'landing'; full_name = 'landing'; url = $storage; credential_name = 'old'; owner = 'someone' }) } }
            break
        }
        '^GET .*/storage-credentials$' { @{ storage_credentials = @(@{ name = 'target-cred' }) }; break }
        '^POST .*/unity-catalog/' { @{ name = $parsed.name }; break }
        '^GET /api/2.[01]/clusters/list$' { if ($isTarget) { @{} } else { @{ clusters = @($cluster) } }; break }
        '^GET /api/2.[01]/clusters/list-node-types$' { @{ node_types = @(@{ node_type_id = 'Standard_D4s_v3'; num_cores = 4 }) }; break }
        '^GET .*/libraries/cluster-status$' { @{ library_statuses = @(@{ library = @{ pypi = @{ package = 'requests' } } }) }; break }
        '^POST .*/libraries/install$' { @{}; break }
        '^GET .*/policies/clusters/list$' { if ($isTarget) { @{} } else { @{ policies = @(@{ policy_id = 'p-origin'; name = 'small'; definition = '{}' }) } }; break }
        '^POST .*/policies/clusters/create$' { @{ policy_id = 'p-target' }; break }
        '^POST /api/2.[01]/clusters/create$' { @{ cluster_id = 'c-target' }; break }
        '^PUT .*/permissions/clusters/' { @{}; break }
        '^GET .*/jobs/list$' { if ($isTarget) { @{ has_more = $false } } else { @{ jobs = @($job); has_more = $false } }; break }
        '^GET .*/jobs/get$' { $job; break }
        '^POST .*/jobs/create$' { @{ job_id = 2 }; break }
        '^GET .*/lakeview/dashboards$' { if ($isTarget) { @{} } else { @{ dashboards = @(@{ dashboard_id = 'd1'; display_name = 'kpis' }) } }; break }
        '^GET .*/lakeview/dashboards/d1$' { @{ display_name = 'kpis'; warehouse_id = 'w1'; etag = 'e'; serialized_dashboard = '{}'; parent_path = '/Shared/kpis' }; break }
        '^POST .*/lakeview/dashboards$' { @{ dashboard_id = 'd2' }; break }
        '^GET .*/workspace/list$' { @{ objects = @() }; break }
        '^POST .*/workspace/mkdirs$' { @{}; break }
        default { throw "Unmocked request: $_" }
    }
    return ($result | ConvertTo-Json -Depth 20 | ConvertFrom-Json)
}

if ($FilePathResources) { & $Script -FilePathResources $FilePathResources } else { & $Script }
