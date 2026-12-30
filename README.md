# jenkins-shared-library

Librería compartida de Jenkins, escrita en Groovy, para promover componentes entre ambientes de **Azure Databricks**.

El proyecto se reconstruyó alrededor de `vars/databricks.groovy`, `scripts/` y `resources/databricks.json`. Esos archivos se conservan sin cambios. Las demás piezas se dedujeron de lo que ellos necesitan.

> **Estado:** a `vars/databricks.groovy` le faltan partes y tiene errores conocidos, así que todavía no se puede ejecutar en un Jenkins real. Consulta [Pendientes y seguridad](docs/pendientes.md).

## Estructura

```text
├── src/org/porvenir/
│   ├── azure/AzureService.groovy   Inicio de sesión en Azure y lectura de Key Vault
│   ├── pipelineUtility.groovy      Variables de entorno enmascaradas
│   ├── Environment.groovy          Traducción de rama a ambiente
│   ├── PullRequestValues.groovy    Lectura de valores del cuerpo del pull request
│   ├── Config.groovy               Carga de JSON y validación de valores
│   └── Shell.groovy                Ejecución de comandos sin traza
├── vars/
│   ├── databricks.groovy           Lógica de Databricks (incompleta)
│   ├── log.groovy                  Mensajes y errores
│   ├── environment.groovy          Define env.environment y env.branch
│   └── getValuesFromPR.groovy      Devuelve un valor del pull request
├── resources/
│   ├── azure.json                  Cuentas de Azure y alias de Key Vault
│   ├── databricks.json             Workspace y serviceAccount por ambiente
│   ├── pipeline.json               Ramas por ambiente y origen del cuerpo del PR
│   └── databricks-scripts.json     Contrato de los scripts de PowerShell
├── scripts/                        Scripts de PowerShell por componente
├── docs/                           Documentación y ejemplos
└── test/                           Pruebas
```

## Cómo funciona

1. `environment()` calcula `env.environment` y `env.branch`.
2. `databricks.init()` lee `Jenkinsfile.yaml`, obtiene de Key Vault los tokens de origen y destino, carga `databricks.json` y toma los parámetros del pull request.
3. `databricksOriginConnection()` y `databricksDestinationConnection()` escriben `.databrickscfg`.
4. Los pasos que faltan deberían copiar los scripts y ejecutar, por componente, un script de construcción contra el origen y uno de despliegue contra el destino.

| Rama | Ambiente | Origen del token | Destino |
| --- | --- | --- | --- |
| `develop` | `dev` | `develop` | `develop` |
| `release` | `qa` | `develop` | `release` |
| `main` | `prod` | `release` | `main` |

## Uso previsto

```groovy
@Library('databricks-shared-library@main') _

node('kubernetes-azcli') {   // Agente con un contenedor 'azcli'
    checkout scm
    environment()
    databricks.init()
}
```

## Documentación

- [Arquitectura](docs/arquitectura.md)
- [Configuración de Jenkins](docs/configuracion-jenkins.md)
- [Referencia](docs/referencia.md)
- [Scripts de PowerShell](docs/scripts.md)
- [Pendientes y seguridad](docs/pendientes.md)
- Ejemplos: [Jenkinsfile](docs/examples/Jenkinsfile), [Jenkinsfile.yaml](docs/examples/Jenkinsfile.yaml) y [cuerpo del pull request](docs/examples/pull-request-body.md)

## Pruebas

Necesitas JDK 21 y `sh`. Con PowerShell 7 (`pwsh`) también se ejecutan los scripts contra una API simulada.

```bash
./gradlew test
./gradlew knownIssues --quiet   # Lista los errores conocidos que siguen presentes
```

Las pruebas no se conectan a Azure ni a Databricks. El informe queda en `build/reports/tests/test/index.html`.
