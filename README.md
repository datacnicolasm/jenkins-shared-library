# jenkins-shared-library

Librería compartida de Jenkins, escrita en Groovy, para integración y despliegue continuos (CI/CD) en **Azure Databricks**.

Un solo repositorio reúne varios módulos que cubren la autenticación con un service principal de Microsoft Entra ID, los bundles de Databricks, la ejecución de jobs, el manejo del workspace y las carpetas Git, y una plantilla de pipeline lista para usar.

## Módulos

| Módulo | Para qué sirve |
| --- | --- |
| `databricks` | Comprobar la versión de la CLI, consultar la identidad activa y ejecutar comandos arbitrarios. |
| `azureAuth` | Autenticar un bloque de código con un service principal guardado en Jenkins. |
| `databricksBundle` | Validar, planificar, desplegar, ejecutar y destruir bundles. |
| `databricksJob` | Lanzar, consultar y cancelar ejecuciones de jobs existentes. |
| `databricksWorkspace` | Gestionar archivos del workspace y sincronizar carpetas Git (antes Repos). |
| `databricksPipeline` | Pipeline completo: pruebas, validación, plan, aprobación, despliegue y jobs. |

Databricks renombró *Databricks Asset Bundles* a *Declarative Automation Bundles*. Los comandos `databricks bundle` y el archivo `databricks.yml` siguen siendo los mismos.

## Inicio rápido

1. Prepara Jenkins, los agentes y las credenciales siguiendo la [guía de configuración](docs/configuracion-jenkins.md).
2. Añade un `Jenkinsfile` a la raíz del repositorio de tu bundle:

```groovy
@Library('databricks-shared-library@main') _

databricksPipeline(
    environments: [
        [
            target       : 'dev',
            branches     : ['main'],
            host         : 'https://adb-1111111111111111.1.azuredatabricks.net',
            credentialsId: 'databricks-sp-dev',
            tenantId     : '00000000-0000-0000-0000-000000000000',
            runJobs      : ['smoke_test'],
        ],
        [
            target       : 'prod',
            branches     : ['main'],
            host         : 'https://adb-2222222222222222.2.azuredatabricks.net',
            credentialsId: 'databricks-sp-prod',
            tenantId     : '00000000-0000-0000-0000-000000000000',
            approvers    : 'release-managers',
        ],
    ]
)
```

En la rama `main` se despliega primero `dev` y después `prod`, previa aprobación manual. En el resto de ramas y en los pull requests solo se valida `dev`.

Si necesitas un flujo propio, usa los módulos por separado:

```groovy
@Library('databricks-shared-library@main') _

node('databricks') {
    checkout scm
    azureAuth(host: 'https://adb-1111111111111111.1.azuredatabricks.net',
              credentialsId: 'databricks-sp-dev',
              tenantId: '00000000-0000-0000-0000-000000000000') {
        databricksBundle.validate(target: 'dev')
        databricksBundle.deploy(target: 'dev')
    }
}
```

## Documentación

- [Configuración de Jenkins, plugins y credenciales](docs/configuracion-jenkins.md)
- [Referencia de los módulos](docs/referencia.md)
- [Arquitectura, seguridad y desarrollo](docs/arquitectura.md)
- Ejemplos: [plantilla de pipeline](docs/examples/Jenkinsfile) y [pipeline declarativo personalizado](docs/examples/Jenkinsfile.custom)

## Estructura

```text
├── docs/                  Documentación y ejemplos de Jenkinsfile
├── resources/org/company/ Script de shell para la CLI y Dockerfile de ejemplo
├── src/org/company/       Lógica de la librería
│   ├── auth/              Autenticación con service principal
│   ├── core/              Ejecución de la CLI, validación, shell y JSON
│   ├── databricks/        Bundles, jobs y workspace
│   └── pipeline/          Plantilla de pipeline
├── test/org/company/      Pruebas unitarias
└── vars/                  Puntos de entrada disponibles en los Jenkinsfile
```

## Pruebas

Necesitas JDK 21 y una shell POSIX (`sh`). Gradle se descarga solo.

```bash
./gradlew test
```

El informe queda en `build/reports/tests/test/index.html`. Las pruebas no se conectan a Azure ni a Databricks.
