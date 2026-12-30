# Configuración de Jenkins

## Requisitos

- Jenkins LTS reciente.
- Agentes Linux o macOS con `sh`, `git`, `mktemp`, `grep`, `cat` y `rm`. Los agentes Windows no están soportados.
- [Databricks CLI](https://github.com/databricks/cli/releases) 1.x o superior en el `PATH` del agente. La librería se comprobó con la versión 1.34.0.
- Salida HTTPS desde los agentes hacia `login.microsoftonline.com` y hacia tus workspaces `*.azuredatabricks.net`.

## Plugins

| Plugin | ID | Uso |
| --- | --- | --- |
| Pipeline | `workflow-aggregator` | Ejecución de pipelines. Incluye los plugins de la tabla marcados como incluidos. |
| Pipeline: Groovy Libraries | `pipeline-groovy-lib` | Carga de librerías compartidas (incluido). |
| Pipeline: Nodes and Processes | `workflow-durable-task-step` | `node`, `sh`, `dir` (incluido). |
| Pipeline: Basic Steps | `workflow-basic-steps` | `withEnv`, `timeout`, `deleteDir` (incluido). |
| Pipeline: Input Step | `pipeline-input-step` | Aprobación manual (incluido). |
| Credentials Binding | `credentials-binding` | Inyección de credenciales como variables de entorno. |
| Plain Credentials | `plain-credentials` | Credenciales de tipo *Secret text* para `tenantCredentialsId`. |
| Git | `git` | Checkout del código y carga de la librería. |
| Azure Credentials | `azure-credentials` | Opcional. Solo para `credentialsType: 'azureServicePrincipal'`. |

No hace falta ningún plugin específico de Databricks.

## Preparar el service principal

1. Crea un registro de aplicación en Microsoft Entra ID y genera un secreto de cliente.
2. Añade ese service principal al workspace de Azure Databricks.
3. Concédele solo los permisos que necesite el despliegue: carpetas del workspace, jobs, clústeres o políticas, y catálogos de Unity Catalog.
4. Usa un service principal distinto por entorno.

## Crear las credenciales en Jenkins

Ve a **Manage Jenkins → Credentials → System → Global credentials → Add Credentials**.

### Opción recomendada: Username with password

| Campo | Valor |
| --- | --- |
| Kind | Username with password |
| Username | Application (client) ID |
| Password | Secreto de cliente |
| ID | Por ejemplo, `databricks-sp-dev` |

El tenant se indica con `tenantId` en el `Jenkinsfile`. Si prefieres guardarlo en Jenkins, crea una credencial **Secret text** y usa `tenantCredentialsId`.

### Alternativa: Microsoft Azure Service Principal

Con el plugin Azure Credentials instalado, crea una credencial de tipo **Microsoft Azure Service Principal** y usa `credentialsType: 'azureServicePrincipal'`. El tenant se toma de la credencial.

Guarda las credenciales de producción en una carpeta de Jenkins con acceso restringido. Cualquier persona que pueda editar el `Jenkinsfile` de un job puede usar las credenciales disponibles para ese job.

## Registrar la librería

1. Abre **Manage Jenkins → System → Global Trusted Pipeline Libraries → Add**.
2. En **Name** escribe `databricks-shared-library`, el nombre que usan los ejemplos.
3. En **Default version** indica una rama o, mejor, una etiqueta fija como `v1.0.0`.
4. En **Retrieval method** elige **Modern SCM → Git** e introduce la URL de este repositorio.
5. Guarda los cambios.

Configuración equivalente con JCasC:

```yaml
unclassified:
  globalLibraries:
    libraries:
      - name: "databricks-shared-library"
        defaultVersion: "main"
        retriever:
          modernSCM:
            scm:
              git:
                remote: "https://github.com/datacnicolasm/jenkins-shared-library.git"
```

Regístrala como librería global de confianza. Si la registras a nivel de carpeta, se ejecuta dentro del sandbox de Groovy y Jenkins puede pedir que apruebes firmas de métodos.

## Preparar los agentes

Instala la Databricks CLI en los agentes y asígnales una etiqueta, por ejemplo `databricks`. [`resources/org/company/Dockerfile`](../resources/org/company/Dockerfile) es un ejemplo de imagen de agente con la CLI fijada y verificada por checksum:

```bash
docker build -t jenkins-databricks-agent -f resources/org/company/Dockerfile .
```

Añade a la imagen las herramientas que necesiten tus pruebas o los artefactos del bundle, como Python.

## Crear el job

Crea un **Multibranch Pipeline** apuntando al repositorio de tu bundle, con el `Jenkinsfile` en la raíz. Consulta los ejemplos de [`docs/examples`](examples/).

También funciona un job **Pipeline** con *Pipeline script from SCM*. En ese caso la rama se obtiene del valor `GIT_BRANCH` que devuelve el checkout, quitando el prefijo `origin/`.

## Solución de problemas

| Mensaje | Causa probable |
| --- | --- |
| `Databricks CLI not found in PATH` | La CLI no está instalada en el agente. |
| `Azure credentials are not available` | La llamada está fuera de un bloque `azureAuth { }`. |
| `Could not find credentials entry` | El `credentialsId` no existe o no es accesible desde ese job. |
| `AADSTS...` | Client ID, secreto o tenant incorrectos, o secreto caducado. |
| `unknown option(s)` | Hay una opción mal escrita. El mensaje enumera las válidas. |
| `No such DSL method` | Falta un plugin o la librería no se cargó. |
