# Pendientes y seguridad

## Errores conocidos en `vars/databricks.groovy`

Las pruebas corrigen estos errores solo en una copia temporal.

| Línea | Problema | Corrección sugerida |
| --- | --- | --- |
| 95 | `readJSON test:` | `readJSON text:` |
| 98 | `== ~/` compara con un objeto `Pattern` y siempre es falso. | `==~ /` |
| 104 | `databricksOrigiinDetails` deja vacío `databricksOriginDetails`. | `databricksOriginDetails` |
| 142 | Se lee la clave `'ORIGIN'`. | `'ORIGIN_DATABRICKS_JOB_EXPAND_TASKS'` |
| 165 | `flase` | `false` |
| 194 | Se crea `~/.databrickscfs_dir`, pero se escribe en `/root/.databrickscfg_dir`. | Usar la misma carpeta. |

## Lo que falta

- El contenido de `getScripts()` y el origen desde el que se copian los scripts a `Databricks/scripts`.
- Los métodos que ejecutan la construcción y el despliegue, y el punto de entrada del pipeline.
- Los scripts del componente `WORKSPACE`.
- La implementación original de `getValuesFromPR`, el formato del cuerpo del pull request y cómo llega ese texto a Jenkins.
- El código que define `env.environment` y `env.branch`, y el ambiente que corresponde a `hotfix/*` y `fix-release/*`.
- Los nombres reales de los componentes en `CONF_COMPONENTS_EXCLUDE_LIST`.
- El valor de `serviceAccount`, hoy vacío.
- El tenant, la credencial y el nombre real del Key Vault en `azure.json`.
- La definición del pod de Kubernetes.

## Comportamientos dudosos

- El token y la configuración de origen se eligen con criterios distintos. En `main`, el token es de `release` y el host de `develop`.
- Al renombrar un catálogo, `DatabricksBuildVolumes.ps1` busca los volúmenes en el catálogo nuevo dentro del origen.
- `DatabricksDeployVolumes.ps1` no envía `storage_location`, que los volúmenes externos necesitan.
- `DatabricksDeployDashboard.ps1` sobrescribe la lista de dashboards existentes y conserva el `warehouse_id` de origen.
- `DatabricksBuildExtLocations.ps1` consulta `full_name`, un campo que la API de external locations no documenta.
- `GenerateDatabricksToken.ps1` fija siempre 3600 segundos e ignora `TOKEN_LIFETIME`.
- Los listados de Unity Catalog y de dashboards no paginan.

## Observaciones de seguridad

Sobre `vars/databricks.groovy`:

- Cualquier valor desconocido de `env.environment` usa el token de producción.
- Una sola identidad de Azure y un solo Key Vault dan acceso a los tokens de los tres ambientes.
- El token se inserta en el texto del comando `sh`. Jenkins lo escribe en un script temporal y lo imprime si el enmascarado falla. Es más seguro usar `$DATABRICKS_ORIGIN_TOKEN` expandido por la shell.
- Los tokens quedan en campos de Groovy, que Jenkins guarda en disco al pausar el pipeline.
- `.databrickscfg` se escribe sin restringir permisos y nunca se borra. La ruta bajo `/root` sugiere que el contenedor corre como root.
- `chmod 777 DatabricksFiles` permite a cualquier usuario modificar los artefactos antes del despliegue.
- Los parámetros salen del cuerpo del pull request, que puede editar cualquiera con acceso a él. Incluyen límites de clusters, permisos y componentes excluidos.
- `FOLDER_DESTINATION_PROJECT` solo se valida por prefijo, así que admite rutas como `/Live/../Users`.

Sobre `scripts/`:

- Una lista de despliegue vacía promueve todos los objetos visibles.
- Las definiciones de clusters y jobs se copian casi completas, incluidos `spark_env_vars`, init scripts, librerías y programaciones activas.
- Los permisos de clusters se aplican con `PUT`, que reemplaza los existentes.
- Las external locations usan la primera credencial de almacenamiento disponible.
- Se copian todas las políticas de clusters del origen.
- `CONF_ROOT_ARTIFACT` y `DEPLOY_DATABRICKS_SA_NAME` se usan como expresiones regulares sin escapar.
- Se imprimen en el log valores de parámetros de jobs y respuestas de la API.
- En Jenkins, `GenerateDatabricksToken.ps1` imprimiría el token en texto plano, porque la marca `isSecret=true` solo la entiende Azure DevOps.
