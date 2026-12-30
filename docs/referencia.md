# Referencia de los módulos

Todos los módulos, salvo `databricksPipeline`, se ejecutan dentro de un `node` o de un bloque `script { }` de un pipeline declarativo. Todas las operaciones con Databricks, salvo `databricks.version()`, deben ir dentro de `azureAuth`.

Las opciones desconocidas provocan un error. Los mensajes de error de la librería están en inglés.

## `azureAuth`

```groovy
azureAuth(host: 'https://adb-123.4.azuredatabricks.net',
          credentialsId: 'databricks-sp-dev',
          tenantId: '00000000-0000-0000-0000-000000000000') {
    // llamadas a Databricks
}
```

| Opción | Obligatoria | Descripción |
| --- | --- | --- |
| `host` | Sí | URL HTTPS del workspace (`*.azuredatabricks.net`, `*.databricks.azure.us` o `*.databricks.azure.cn`). |
| `credentialsId` | Sí | ID de la credencial en Jenkins. |
| `credentialsType` | No | `usernamePassword` (por defecto) o `azureServicePrincipal`. |
| `tenantId` | Condicional | GUID o dominio del tenant. |
| `tenantCredentialsId` | Condicional | ID de una credencial *Secret text* con el tenant. |

Con `usernamePassword` indica exactamente una de `tenantId` o `tenantCredentialsId`. Con `azureServicePrincipal` no indiques ninguna. El bloque devuelve el valor de su última expresión.

## `databricks`

| Método | Descripción |
| --- | --- |
| `version()` | Devuelve la versión de la CLI. Falla si no está instalada o es anterior a 1.0. |
| `currentUser()` | Devuelve la identidad autenticada (`Map`). |
| `cli(List args)` | Ejecuta cualquier comando de la CLI. |
| `cliOutput(List args)` | Ejecuta cualquier comando y devuelve su salida como texto. |

```groovy
def clusters = databricks.cliOutput(['clusters', 'list', '--output', 'json'])
```

Cada elemento de la lista es un argumento. Las opciones `--debug` y `--sensitive` están bloqueadas.

## `databricksBundle`

Opciones comunes a todos los métodos:

| Opción | Obligatoria | Descripción |
| --- | --- | --- |
| `target` | Sí | Target definido en `databricks.yml`. |
| `dir` | No | Directorio del bundle. Por defecto, el directorio actual. |
| `vars` | No | Variables del bundle (`Map` de valores simples). |

| Método | Opciones adicionales |
| --- | --- |
| `validate` | `strict`: trata las advertencias como errores. |
| `plan` | `select`: lista de recursos o patrones, p. ej. `['jobs.*']`. |
| `deploy` | `select`, `autoApprove`, `failOnActiveRuns`, `force`, `forceLock`. |
| `runJob` | `key` (obligatoria), `params` (`Map`), `only` (lista de tareas), `noWait`. |
| `summary` | `forcePull`. Devuelve un `Map`. |
| `destroy` | `confirm: true` (obligatoria), `forceLock`. |

```groovy
databricksBundle.deploy(target: 'dev', dir: 'bundles/sales', vars: [catalog: 'dev'])
databricksBundle.runJob(target: 'dev', dir: 'bundles/sales', key: 'etl', params: [date: '2026-01-31'])
```

- `runJob` ejecuta `databricks bundle run`, así que también sirve para pipelines de Lakeflow. Espera a que termine y falla si la ejecución falla.
- `params` se envía como `-- --clave=valor`, lo que conserva comas y comillas.
- `autoApprove` está desactivado por defecto. Actívalo solo si aceptas que la CLI borre o recree recursos sin preguntar.
- Los targets, las claves de recursos y los nombres de variables y parámetros admiten letras, dígitos, `_`, `.` y `-`.

## `databricksJob`

| Método | Descripción |
| --- | --- |
| `runNow(...)` | Lanza un job y devuelve la ejecución (`Map`). |
| `findId(String name)` | Devuelve el ID del único job con ese nombre. |
| `getRun(runId)` | Devuelve los datos de una ejecución (`Map`). |
| `cancelRun(runId)` | Solicita la cancelación sin esperar a que termine. |

Opciones de `runNow`:

| Opción | Descripción |
| --- | --- |
| `jobId` o `name` | Exactamente uno. `name` debe identificar un solo job. |
| `params` | Parámetros del job (`job_parameters`). |
| `wait` | Esperar el resultado. Por defecto `true`. |
| `timeoutMinutes` | Espera máxima. Por defecto `60`. |
| `idempotencyToken` | Evita ejecuciones duplicadas al reintentar (máximo 64 caracteres). |

La CLI termina con código 0 aunque el job falle, por lo que la librería revisa el resultado y falla si no es `SUCCESS`. Si se agota `timeoutMinutes`, el build falla pero el job sigue ejecutándose en Databricks.

## `databricksWorkspace`

Las rutas del workspace deben ser absolutas.

| Método | Descripción |
| --- | --- |
| `mkdirs(String path)` | Crea un directorio y sus padres. |
| `list(String path)` | Lista el contenido (`List`). |
| `importDir(source:, target:, overwrite:)` | Sube un directorio local. `overwrite` es `true` por defecto. |
| `delete(path:, recursive:, confirm:)` | Borra contenido. Exige `confirm: true` y al menos dos niveles de ruta. |
| `getRepo(String path)` | Devuelve los datos de una carpeta Git (`Map`). |
| `syncRepo(...)` | Crea o actualiza una carpeta Git y devuelve sus datos. |

Opciones de `syncRepo`: `url` (HTTPS) y `path` son obligatorias, junto con exactamente una de `branch` o `tag`. `provider` y `gitCredentialId` son opcionales.

```groovy
databricksWorkspace.syncRepo(
    url     : 'https://dev.azure.com/my-org/data/_git/notebooks',
    provider: 'azureDevOpsServices',
    path    : '/Workspace/deployments/notebooks',
    tag     : 'v1.2.0'
)
```

Si la carpeta ya existe y apunta a otro repositorio, la operación falla. Para repositorios privados, configura antes una credencial Git en Databricks para el service principal.

## `databricksPipeline`

| Opción | Por defecto | Descripción |
| --- | --- | --- |
| `environments` | — | Lista obligatoria de entornos, en orden de despliegue. |
| `agent` | cualquiera | Etiqueta del agente. |
| `bundleDir` | raíz | Directorio del bundle. |
| `testCommand` | — | Comando de shell que se ejecuta antes de validar, sin credenciales. |
| `validationTarget` | primer entorno | Target que se valida cuando no hay despliegue. |
| `strict` | `false` | Validación estricta. |
| `plan` | `true` | Muestra el plan antes de desplegar. |
| `timeoutMinutes` | `120` | Duración máxima total, incluidas las aprobaciones. |

Cada entorno admite las opciones de `azureAuth` y además:

| Opción | Por defecto | Descripción |
| --- | --- | --- |
| `target` | — | Target del bundle (obligatorio). |
| `branches` | `[]` | Ramas que despliegan. Nombre exacto o prefijo terminado en `*`. |
| `vars` | `[:]` | Variables del bundle. |
| `approval` | `true` en `prod`, `production` y `prd` | Pide aprobación manual. |
| `approvers` | cualquiera | Usuarios o grupos que pueden aprobar, separados por comas. |
| `approvalTimeoutMinutes` | `60` | Tiempo máximo para aprobar. |
| `autoApprove`, `failOnActiveRuns` | `false` | Opciones de despliegue. |
| `runJobs` | `[]` | Claves de recursos, o mapas con `key`, `params` y `only`. |

### Flujo

1. Valida toda la configuración antes de reservar un agente.
2. Hace checkout y comprueba la versión de la CLI.
3. Ejecuta `testCommand`, si existe.
4. Para cada entorno cuya lista `branches` coincide: valida y planifica, pide aprobación, despliega y ejecuta los jobs.
5. Si ningún entorno coincide, o el build es de un pull request, solo valida `validationTarget`.
6. Limpia el workspace de Jenkins al terminar.

La aprobación mantiene ocupado el agente. Define siempre `approvers` en producción.
