# Arquitectura

## Responsabilidades

| Carpeta | Qué contiene | Regla |
| --- | --- | --- |
| `src/org/porvenir/` | Clases genéricas | Nada específico de Databricks. |
| `vars/databricks.groovy` | Lógica de Databricks | Es el único archivo con esa lógica. |
| Resto de `vars/` | Pasos globales genéricos | Registro, ambiente y valores del pull request. |
| `resources/` | Configuración en JSON | Solo datos, sin secretos. |
| `scripts/` | Scripts de PowerShell | Un par construcción/despliegue por componente. |

`vars/databricks.groovy`, `scripts/` y `resources/databricks.json` son la base del proyecto y se mantienen tal como se recibieron.

## Qué se dedujo

| Uso observado | Pieza creada | Supuesto |
| --- | --- | --- |
| `new pipelineUtility()` y `WithSecretEnv([...]) { }` | `pipelineUtility` | Combina `withEnv` con el plugin Mask Passwords, cuyo formato `[var:, password:]` coincide. |
| `new AzureService(this, 'PORV-PRD')` dentro de `container('azcli')` | `AzureService` y `azure.json` | Usa Azure CLI. `PORV-PRD` y `DEVOPS` son alias. |
| `log.info(msg)` y `log.error(msg, flag)` | `vars/log.groovy` | `log.error` detiene el build salvo que reciba `false`. |
| `env.environment` y `env.branch` | `environment()` y `pipeline.json` | El ambiente sale de la rama destino y `env.branch` es la rama origen. |
| `getValuesFromPR('CLAVE')` | `vars/getValuesFromPR.groovy` | Lee líneas `CLAVE=valor` y devuelve `''` si no existe. |
| Variables y archivos de los scripts | `databricks-scripts.json` | Describe cómo invocarlos. Ningún código Groovy lo consume todavía. |

## Recorrido de `databricks.init()`

1. Lee `Jenkinsfile.yaml` del repositorio del proyecto.
2. Elige las claves de origen y destino según `env.environment`.
3. En el contenedor `azcli`, `AzureService` inicia sesión y lee los dos tokens de Key Vault.
4. Carga `databricks.json` y selecciona la configuración de origen y destino.
5. Crea la carpeta `DatabricksFiles`.
6. Valida que `FOLDER_DESTINATION_PROJECT` empiece por `/Live/`.
7. Copia los parámetros del pull request a campos que se llaman igual que las variables de entorno de los scripts.

## Decisiones

- **`pipelineUtility` sin argumentos.** Como se crea sin recibir el pipeline, encuentra los pasos de Jenkins a través del dueño del bloque que recibe.
- **Sesión privada de Azure CLI.** Cada inicio de sesión usa su propia carpeta temporal. El secreto del service principal se pasa con un archivo temporal para que no aparezca en la lista de procesos. `init()` no llama a `logout()`, así que la sesión dura lo que dure el pod.
- **Ramas desconocidas.** `environment()` falla si la rama no tiene ambiente, porque `init()` trata cualquier valor desconocido como producción.
- **Orquestación de scripts.** La ejecución de los scripts corresponde a la parte que falta de `databricks.groovy`. Para respetar la separación, solo se documenta su contrato.

## Compatibilidad con CPS

Jenkins transforma el código Groovy para poder pausar pipelines. Las clases implementan `Serializable`, los constructores no llaman a pasos de Jenkins y la lógica pura lleva `@NonCPS`. Usa solo sintaxis de Groovy 2.4.

## Pruebas con un archivo incompleto

`vars/databricks.groovy` compila, pero falla al ejecutarse. Para que CI siga siendo útil sin editarlo:

- `OriginalDatabricksSpec` compila el archivo original y comprueba que `init()` llega a leer Key Vault.
- `DatabricksSpec` y `CpsSpec` prueban el flujo completo sobre una copia temporal con los errores conocidos corregidos. Las correcciones están en `test/org/porvenir/KnownIssues.groovy`.
- Cada corrección se aplica solo mientras el error exista. Cuando se corrige el original, las pruebas siguen pasando.
- `./gradlew knownIssues` publica en CI un aviso por cada error pendiente.
- `ScriptsSpec` compara el manifiesto con los scripts y los ejecuta con `Invoke-RestMethod` simulado.
