# Referencia

## `vars/databricks.groovy`

| Método | Qué hace |
| --- | --- |
| `init()` | Prepara tokens, configuración y parámetros. |
| `databricksOriginConnection()` | Escribe `.databrickscfg` con el ambiente de origen. |
| `databricksDestinationConnection()` | Escribe `.databrickscfg` con el ambiente de destino. |
| `configContainerConnection(host, token)` | Implementa las dos anteriores. |
| `getScripts()` | Vacío. Se espera que deje los scripts en `Databricks/scripts`. |

Selección de ambientes prevista por el código:

| Entrada | Token de origen | Configuración de origen | Destino |
| --- | --- | --- | --- |
| `develop` | `develop` | `develop` | `develop` |
| `release` | `develop` | `release` | `release` |
| `main` | `release` | `develop` | `main` |
| `hotfix/*` o `fix-release/*` | según `env.environment` | `release` | según `env.environment` |

El token depende de `env.environment` y la configuración de origen de `env.branch`. Por eso pueden no coincidir.

## Pasos globales genéricos

| Paso | Qué hace |
| --- | --- |
| `environment()` | Define `env.environment` y `env.branch` y devuelve el ambiente. |
| `getValuesFromPR(key)` | Devuelve el valor de `key` en el cuerpo del pull request, o `''`. |
| `log.info(msg)`, `log.warn(msg)` | Escriben en el log. |
| `log.error(msg, abort = true)` | Detiene el build. Con `false` solo escribe el mensaje. |

En un pull request, el ambiente sale de `CHANGE_TARGET` y `env.branch` de `CHANGE_BRANCH`. En una rama normal ambos salen de `BRANCH_NAME`.

`getValuesFromPR` acepta un parámetro por línea, como `CLAVE=valor` o `CLAVE: valor`. Ignora viñetas, comillas invertidas y negritas. El JSON debe ir en una sola línea.

## Clases

| Clase | Métodos |
| --- | --- |
| `org.porvenir.azure.AzureService(pipeline, account)` | `login()`, `getKeyVaultSecret(alias, name)`, `logout()` |
| `org.porvenir.pipelineUtility()` | `WithSecretEnv([[var: 'X', password: 'y']]) { }` |
| `org.porvenir.Environment` | `init(pipeline)`, `resolve(environments, branch)` |
| `org.porvenir.PullRequestValues` | `get(pipeline, key)`, `find(body, key)` |
| `org.porvenir.Config` | `load(pipeline, name)`, `parse`, `check`, `entry` |
| `org.porvenir.Shell` | `run`, `output`, `quote` |

`WithSecretEnv` rechaza valores vacíos o que contengan `"`, `$`, `` ` ``, `\` o saltos de línea, porque quien lo llama los inserta entre comillas dobles en la shell.

## `resources/azure.json`

| Campo | Descripción |
| --- | --- |
| `accounts.<alias>.tenantId` | ID del tenant de Microsoft Entra ID. |
| `accounts.<alias>.credentialsId` | ID de la credencial de Jenkins. |
| `accounts.<alias>.subscriptionId` | Suscripción opcional. |
| `keyVaults.<alias>` | Nombre real del Key Vault. |

## `resources/databricks.json`

El objeto `databricks` tiene las entradas `develop` (dev), `release` (qa) y `main` (prod).

| Campo | Descripción |
| --- | --- |
| `host` | URL del workspace. |
| `serviceAccount` | Se copia a `DEPLOY_DATABRICKS_SA_NAME`. Los scripts lo usan como nombre de la cuenta de almacenamiento de destino. |

## `resources/pipeline.json`

| Campo | Descripción |
| --- | --- |
| `environments.<clave>.name` | Nombre descriptivo del ambiente. |
| `environments.<clave>.branches` | Ramas exactas, o prefijos terminados en `*`. |
| `pullRequestBodyVariables` | Variables donde buscar el cuerpo del pull request, en orden. |

## `resources/databricks-scripts.json`

Se explica en [Scripts de PowerShell](scripts.md).
