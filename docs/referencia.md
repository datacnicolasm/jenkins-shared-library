# Referencia

## Métodos de `vars/databricks.groovy`

Cada método recibe el ambiente (`'dev'`, `'qa'` o `'prod'`) y se autentica por sí mismo. Salvo `pipeline`, todos se usan dentro de un `node` o de un bloque `script { }`.

| Método | Qué hace |
| --- | --- |
| `databricks.pipeline(options)` | Ejecuta el pipeline completo. |
| `databricks.validate(env)` | Valida el bundle. |
| `databricks.plan(env)` | Muestra los cambios que haría el despliegue. |
| `databricks.deploy(env)` | Despliega el bundle. |
| `databricks.runBundleJob(env, jobKey, params)` | Ejecuta un job del bundle. `params` es opcional. |
| `databricks.runJob(env, jobId, params)` | Ejecuta un job existente por ID y devuelve el resultado. `params` es opcional. |
| `databricks.importDir(env, source, target)` | Sube una carpeta local al workspace y sobrescribe archivos. |
| `databricks.syncRepo(env, url, path, branch)` | Crea o actualiza una carpeta Git y devuelve sus datos. |

- `runJob` espera hasta 60 minutos y falla si el resultado no es `SUCCESS`. Si se agota el tiempo, el job sigue corriendo en Databricks.
- `syncRepo` falla si la carpeta existe y apunta a otro repositorio. Para repositorios privados, configura antes una credencial Git en Databricks.
- Los métodos de la sección *Internal helpers* son de uso interno.

Databricks llama ahora *Declarative Automation Bundles* a los antiguos *Databricks Asset Bundles*. Los comandos son los mismos.

### `databricks.pipeline`

| Opción | Por defecto | Descripción |
| --- | --- | --- |
| `agent` | cualquiera | Etiqueta del agente. |
| `bundleDir` | `.` | Carpeta del bundle. |
| `testCommand` | — | Comando de pruebas, ejecutado sin credenciales. |
| `approvers` | cualquiera | Usuarios o grupos, separados por comas, que pueden aprobar `prod`. |
| `jobs` | ninguno | Lista de jobs del bundle que se ejecutan tras desplegar. |

Flujo:

1. Descarga el código y comprueba la versión de la CLI.
2. Ejecuta `testCommand`, si existe.
3. Elige el ambiente según la rama: valida, muestra el plan, pide aprobación si es `prod`, despliega y ejecuta los `jobs`.
4. Si la rama no corresponde a ningún ambiente, o es un pull request, solo valida `dev`.
5. Limpia el workspace de Jenkins.

El pipeline dura como máximo 120 minutos y cada aprobación espera hasta 60.

## `resources/azure.json`

| Campo | Descripción |
| --- | --- |
| `tenantId` | ID del tenant de Microsoft Entra ID. |
| `credentialsId` | ID de la credencial de Jenkins. |
| `keyVault` | Nombre del Key Vault, sin `https://` ni dominio. |

## `resources/databricks.json`

El objeto `databricks` tiene una entrada por rama. La correspondencia con los ambientes está en `configKeys()`, dentro de `vars/databricks.groovy`.

| Clave | Ramas que despliegan | Ambiente y target | Aprobación manual |
| --- | --- | --- | --- |
| `develop` | `develop` | `dev` | No |
| `release` | `release` y `release/*` | `qa` | No |
| `main` | `main` | `prod` | Sí |

Los nombres de rama distinguen mayúsculas y minúsculas. El target de `databricks.yml` se llama igual que el ambiente. Define ahí las variables propias de cada ambiente.

Campos de cada entrada:

| Campo | Descripción |
| --- | --- |
| `host` | URL del workspace (`https://...azuredatabricks.net`). |
| `serviceAccount` | Identificador de la cuenta de servicio. Puede ir vacío. |

### `serviceAccount`

Es el nombre con el que se buscan las credenciales en el Key Vault de `azure.json`: `<serviceAccount>-client-id` y `<serviceAccount>-client-secret`. No escribas el secreto en este campo.

- Admite letras, números y `-`, `_`, `.` y `@`, hasta 113 caracteres.
- En los nombres de los secretos, `_`, `.` y `@` se cambian por `-`. Por ejemplo, `svc_qa` busca `svc-qa-client-id`.
- Si está vacío, se usa `databricks-<ambiente>`, por ejemplo `databricks-qa-client-id`.
