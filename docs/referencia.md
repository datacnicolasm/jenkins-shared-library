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

Flujo:

1. Descarga el código y comprueba la versión de la CLI.
2. Ejecuta `testCommand`, si existe.
3. Para cada ambiente de `promotionOrder` cuya lista `branches` incluye la rama actual: valida, muestra el plan, pide aprobación si corresponde, despliega y ejecuta los jobs.
4. Si ningún ambiente coincide, o es un pull request, solo valida `validationEnvironment`.
5. Limpia el workspace de Jenkins.

El pipeline dura como máximo 120 minutos y cada aprobación espera hasta 60.

## `resources/azure.json`

| Campo | Descripción |
| --- | --- |
| `tenantId` | ID del tenant de Microsoft Entra ID. |
| `credentialsId` | ID de la credencial de Jenkins. |

## `resources/databricks.json`

| Campo | Descripción |
| --- | --- |
| `promotionOrder` | Orden en que se despliegan los ambientes. |
| `validationEnvironment` | Ambiente que se valida cuando no hay despliegue. |
| `environments` | Configuración de cada ambiente. |

Campos de cada ambiente:

| Campo | Descripción |
| --- | --- |
| `host` | URL del workspace (`https://...azuredatabricks.net`). |
| `target` | Target de `databricks.yml`. |
| `keyVault` | Nombre del Key Vault, sin `https://` ni dominio. |
| `clientIdSecretName` | Nombre del secreto con el client ID. |
| `clientSecretName` | Nombre del secreto con el secreto de cliente. |
| `branches` | Ramas que despliegan en este ambiente. |
| `requireApproval` | Si es `true`, pide aprobación manual. |
| `approvers` | Usuarios o grupos que pueden aprobar. Vacío permite a cualquiera. |
| `vars` | Variables del bundle. |
| `jobs` | Jobs del bundle que se ejecutan tras desplegar. |
