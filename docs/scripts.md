# Scripts de PowerShell

Cada componente tiene un script `DatabricksBuild*.ps1`, que exporta desde el workspace de origen, y un `DatabricksDeploy*.ps1`, que crea en el destino lo que no existe. Los objetos existentes no se actualizan.

`resources/databricks-scripts.json` recoge este contrato. `ScriptsSpec` lo usa para ejecutar los scripts y sirve de ejemplo de invocación.

## Orden de ejecución

| Componente | Carpeta | Archivos generados |
| --- | --- | --- |
| `EXTERNAL_LOCATIONS` | `ext_locations` | `extlocations.json` |
| `CATALOGS` | `catalogs` | `catalogs.json` |
| `SCHEMAS` | `schemas` | `schemas.json` |
| `VOLUMES` | `volumes` | `volumes.json` |
| `CLUSTERS` | `clusters` | `clusters.json`, `libraries.json`, `cluster_permissions.json`, `cluster_policies.json` |
| `JOBS` | `jobs` | `jobs.json` |
| `DASHBOARDS` | `dashboards` | `dashboards.json` |

Solo los nombres `EXTERNAL_LOCATIONS` y `CLUSTERS` aparecen en el código. Los demás son supuestos. `WORKSPACE` se menciona como componente, pero no tiene scripts.

## Cómo se invocan

- **Construcción:** se ejecuta dentro de la carpeta de trabajo (`DatabricksFiles`), con `DATABRICKS_HOST` y `DATABRICKS_ORIGIN_TOKEN`.
- **Despliegue:** recibe `-FilePathResources <carpeta>`, `DEPLOY_DATABRICKS_HOST` y `DATABRICKS_DESTINATION_TOKEN`. Conviene ejecutarlo también dentro de esa carpeta, porque el de clusters escribe ahí.
- **Variables opcionales vacías:** hay que pasar el texto literal `$(NOMBRE)`. Los scripts vienen de Azure DevOps y solo así aplican sus valores por defecto. Sin él, clusters y jobs fallan.
- **Errores:** varios scripts siguen adelante tras un error de la API. Activa `$ErrorActionPreference = 'Stop'` al invocarlos.

## Datos entre scripts

| Variable | Archivo | La consumen | Si no hay datos |
| --- | --- | --- | --- |
| `CATALOGS_NAMES` | `catalogsInfoJson.json` | schemas, volumes | `$(SetCatalogsNames.CatalogsNames)` |
| `SCHEMAS_NAMES` | `schemasInfoJson.json` | volumes | `$(SetSchemasNames.SchemasNames)` |
| `CLUSTERS_ID` | `clustersInfoJson.json` | jobs | `$(SetClustersId.ClustersId)` |

Estos archivos guardan el JSON codificado dos veces, como una cadena. `JsonSlurperClassic` no acepta una cadena suelta, así que hay que envolverla en `[ ]` antes de leerla. Si `CLUSTERS_ID` no se define, el script de jobs no crea nada y no da error.

## Parámetros

| Variable | Formato |
| --- | --- |
| `*_LIST_TO_DEPLOY` | Lista JSON de nombres. Vacía significa todos. En schemas y volumes se usa el nombre completo. |
| `*_RENAME_JSON` | Objeto JSON `{"actual":"nuevo"}`. |
| `*_TAGS_JSON` | Objeto JSON con etiquetas que reemplazan las existentes. |
| `ORIGIN_DATABRICKS_CLUSTERS_POLICIES_MAX_WORKERS`, `..._MAXIMUM_AMOUNT_OF_CPUS` | Entero. |
| `..._DO_NOT_ALLOW_PHOTON` | `true` o `false`. Por defecto `false`. |
| `..._VALIDATE_AUTO_END_AT_ZERO` | `true` o `false`. Por defecto `true`. |
| `..._SERIES_OF_PERMITTED_MACHINES` | Lista JSON de letras de serie, como `["D","E"]`. |
| `ORIGIN_DATABRICKS_CLUSTERS_PERMISSION` | Lista de objetos con `CLUSTER_NAME`, `PERMISSION_LEVEL` (solo `CAN_RESTART`), `PERMISSION_TYPE` y `PERMISSION_LIST`. |
| `ORIGIN_DATABRICKS_JOB_EXPAND_TASKS` | `true` o `false`. Por defecto `true`. |
| `ORIGIN_DATABRICKS_JOB_RENAME_PARAMETERS` | `{"job":{"parametro":"valor"}}`. |
| `CONF_COMPONENTS_EXCLUDE_LIST` | Lista JSON de componentes. |
| `CONF_FOLDER_DESTINATION_NAME`, `CONF_ROOT_ARTIFACT` | Las rutas de notebooks pasan a `<destino>/<raíz>/...`. |
| `DEPLOY_DATABRICKS_SA_NAME` | Cuenta de almacenamiento que reemplaza a la de origen en las rutas `abfss`. |

## Generación de tokens

`security/GenerateDatabricksToken.ps1` cambia `TENANT_ID_SP`, `CLIENT_ID_SP` y `CLIENT_SECRET_SP` por un token de una hora, o reutiliza `OPTIONAL_ACCESS_TOKEN`. Entrega el resultado con una orden `##vso[...]` de Azure DevOps. `databricks.groovy` no lo usa, porque lee los tokens de Key Vault.
