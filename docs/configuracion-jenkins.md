# Configuración de Jenkins

## Requisitos

- Jenkins LTS reciente.
- Agentes Linux o macOS con `sh`, `git`, `curl` (7.55 o superior) y `jq`.
- [Databricks CLI](https://github.com/databricks/cli/releases) 1.x o superior en el `PATH`.
- Salida HTTPS desde los agentes hacia `login.microsoftonline.com`, `*.vault.azure.net` y `*.azuredatabricks.net`.

## Plugins

| Plugin | ID | Uso |
| --- | --- | --- |
| Pipeline | `workflow-aggregator` | Ejecuta pipelines e incluye el soporte de librerías compartidas, `sh`, `withEnv`, `input` y `timeout`. |
| Credentials Binding | `credentials-binding` | Inyecta la credencial de Jenkins con `withCredentials`. |
| Git | `git` | Descarga el código y la librería. |

No hacen falta plugins de Azure ni de Databricks.

## Preparar Azure

1. Crea un service principal para Jenkins en Microsoft Entra ID.
2. Crea un Key Vault y un service principal de Databricks por ambiente.
3. Añade cada service principal de Databricks a su workspace con los permisos mínimos necesarios.
4. Guarda en el Key Vault dos secretos por cuenta: `<serviceAccount>-client-id` y `<serviceAccount>-client-secret`. Por ejemplo, para `svc-dev` son `svc-dev-client-id` y `svc-dev-client-secret`.
5. Concede al service principal de Jenkins el rol **Key Vault Secrets User** en el Key Vault.

Si dejas `serviceAccount` vacío, la librería busca los secretos con el prefijo `databricks-dev`, `databricks-qa` o `databricks-prod`, por ejemplo `databricks-dev-client-id`.

## Crear la credencial en Jenkins

Ve a **Manage Jenkins → Credentials → System → Global credentials → Add Credentials**:

| Campo | Valor |
| --- | --- |
| Kind | Username with password |
| Username | Application (client) ID del service principal de Jenkins |
| Password | Secreto de cliente |
| ID | `azure-service-principal` |

## Completar la configuración

Edita `resources/azure.json` y `resources/databricks.json` con tus valores reales. Cada campo se explica en la [referencia](referencia.md). Los archivos JSON solo guardan identificadores y nombres. Los secretos se quedan en Jenkins y en Key Vault.

## Registrar la librería

1. Abre **Manage Jenkins → System → Global Trusted Pipeline Libraries → Add**.
2. En **Name** escribe `databricks-shared-library`.
3. En **Default version** indica una rama o una etiqueta, por ejemplo `main`.
4. En **Retrieval method** elige **Modern SCM → Git** e introduce la URL del repositorio.
5. Guarda.

Regístrala como librería global de confianza. A nivel de carpeta se ejecuta en el sandbox de Groovy y Jenkins puede pedir aprobaciones de métodos.

## Crear el job

Crea un **Multibranch Pipeline** sobre el repositorio de tu bundle, con el `Jenkinsfile` en la raíz. El descubrimiento de ramas debe incluir `develop`, `release` o `release/*` y `main`. En `databricks.yml`, define los targets `dev`, `qa` y `prod`. Si usas la opción `agent`, asigna esa etiqueta a tus agentes.

## Solución de problemas

| Mensaje | Causa probable |
| --- | --- |
| `Could not find credentials entry` | `credentialsId` de `azure.json` no existe en Jenkins. |
| `curl: (22) ... 400` o `401` | Tenant, client ID o secreto incorrectos o caducados. |
| `curl: (22) ... 403` | El service principal de Jenkins no tiene permiso en el Key Vault. |
| `curl: (22) ... 404` | El secreto no existe en el Key Vault. |
| `Unknown environment` | El ambiente indicado no es `dev`, `qa` ni `prod`. |
| `Missing 'databricks.<clave>'` | Falta esa entrada en `databricks.json`. |
| `Invalid value for 'serviceAccount'` | `serviceAccount` tiene caracteres no admitidos o es demasiado largo. |
| `No deployment for branch` | La rama no es `develop`, `release`, `release/*` ni `main`, o es un pull request. |
| `databricks: not found` | Falta la Databricks CLI en el agente. |
