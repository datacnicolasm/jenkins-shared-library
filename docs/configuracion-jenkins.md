# Configuración de Jenkins

## Requisitos

- Jenkins LTS reciente con agentes en Kubernetes.
- Un contenedor llamado `azcli` con Azure CLI y `sh`.
- PowerShell 7 (`pwsh`) para ejecutar los scripts.
- Un contenedor que pueda escribir en `/root/.databrickscfg_dir/`.
- Salida HTTPS hacia `login.microsoftonline.com`, `*.vault.azure.net` y `*.azuredatabricks.net`.

## Plugins

| Plugin | ID | Uso |
| --- | --- | --- |
| Pipeline | `workflow-aggregator` | Librerías compartidas, `sh` y `withEnv`. |
| Pipeline Utility Steps | `pipeline-utility-steps` | `readYaml` y `readJSON`. |
| Kubernetes | `kubernetes` | `container('azcli')`. |
| Credentials Binding | `credentials-binding` | Credencial del service principal. |
| Mask Passwords | `mask-passwords` | Oculta los valores de `WithSecretEnv` en el log. |
| Git | `git` | Descarga el código y la librería. |

## Preparar Azure

1. Crea un service principal para Jenkins.
2. Crea un Key Vault y guarda en él los tokens de Databricks con estos nombres: `KV-DEVOPS-AZU-DATABRICKS-PT` (dev), `KV-DEVOPS-AZU-DATABRICKS-QA` (qa) y `KV-DEVOPS-AZU-DATABRICKS-PRD` (prod).
3. Concede al service principal el rol **Key Vault Secrets User**.

## Crear la credencial en Jenkins

En **Manage Jenkins → Credentials → System → Global credentials → Add Credentials**:

| Campo | Valor |
| --- | --- |
| Kind | Username with password |
| Username | Application (client) ID |
| Password | Secreto de cliente |
| ID | `azure-porv-prd` |

Después completa `tenantId` y el nombre del Key Vault en `resources/azure.json`.

## Registrar la librería

1. Abre **Manage Jenkins → System → Global Trusted Pipeline Libraries → Add**.
2. En **Name** escribe `databricks-shared-library`.
3. En **Retrieval method** elige **Modern SCM → Git** e introduce la URL del repositorio.

Regístrala como librería global de confianza para evitar bloqueos del sandbox de Groovy.

## Crear el job

Crea un **Multibranch Pipeline** sobre el repositorio del proyecto, con `Jenkinsfile` y `Jenkinsfile.yaml` en la raíz. Hay ejemplos en [examples](examples/).

Jenkins no expone el cuerpo completo del pull request. Para usar `getValuesFromPR`, asigna ese texto a `env.PR_BODY` antes de llamar a `databricks.init()`. También se lee `ghprbPullRequestLongDescription`, del plugin GitHub Pull Request Builder.

## Solución de problemas

| Mensaje | Causa probable |
| --- | --- |
| `Could not find credentials entry` | `credentialsId` no existe en Jenkins. |
| `Missing configuration 'accounts.…'` | El alias no está en `azure.json`. |
| `No environment configured for branch` | La rama no está en `pipeline.json`. |
| `EJEN001` | `Jenkinsfile.yaml` está vacío o falta algún dato. |
| `EJEN002` | `FOLDER_DESTINATION_PROJECT` falta o no empieza por `/Live/`. |
| `Empty value for` o `Unsafe characters in` | `WithSecretEnv` recibió un valor vacío o con caracteres peligrosos en la shell. |
| `No such DSL method 'readYaml'` | Falta Pipeline Utility Steps. |
