# jenkins-shared-library

Librería compartida de Jenkins, escrita en Groovy, para CI/CD en **Azure Databricks**.

La idea central es separar tres cosas:

- **`src/org/company/`**: código genérico que sirve para cualquier tecnología (autenticación en Azure y Azure Key Vault).
- **`vars/databricks.groovy`**: toda la lógica de Databricks, en un único archivo.
- **`resources/`**: la configuración en JSON. Las entradas `develop`, `release` y `main` corresponden a los ambientes `dev`, `qa` y `prod`.

## Estructura

```text
├── src/org/company/
│   ├── AzureAuth.groovy     Autenticación con un service principal de Azure
│   ├── KeyVault.groovy      Lectura de secretos de Azure Key Vault
│   ├── Config.groovy        Carga de JSON y validación de valores
│   └── Shell.groovy         Ejecución segura de comandos
├── vars/
│   └── databricks.groovy    Bundles, jobs, workspace y pipeline completo
├── resources/
│   ├── azure.json           Tenant, credencial de Jenkins y Key Vault
│   └── databricks.json      Workspace y cuenta de servicio por rama
├── docs/                    Documentación y ejemplos de Jenkinsfile
└── test/org/company/        Pruebas unitarias
```

## Cómo funciona una llamada

Cuando un `Jenkinsfile` ejecuta `databricks.deploy('dev')`:

1. `databricks.groovy` lee la entrada `databricks.develop` de `resources/databricks.json`.
2. `AzureAuth` toma el service principal guardado en Jenkins y pide un token a Azure.
3. `KeyVault` usa ese token para leer las credenciales de la cuenta de servicio (`serviceAccount`).
4. `databricks.groovy` ejecuta `databricks bundle deploy --target dev`.
5. `KeyVault` borra los secretos temporales.

## Inicio rápido

1. Completa `resources/azure.json` y `resources/databricks.json` con tus valores.
2. Prepara Jenkins siguiendo la [guía de configuración](docs/configuracion-jenkins.md).
3. Define los targets `dev`, `qa` y `prod` en `databricks.yml`.
4. Añade este `Jenkinsfile` al repositorio de tu bundle:

```groovy
@Library('databricks-shared-library@main') _

databricks.pipeline()
```

Cada rama despliega en un solo ambiente:

| Rama | Ambiente |
| --- | --- |
| `develop` | `dev` |
| `release` y `release/*` | `qa` |
| `main` | `prod`, con aprobación manual previa |

Las demás ramas y los pull requests solo validan `dev`.

También puedes llamar a cada operación por separado:

```groovy
@Library('databricks-shared-library@main') _

node {
    checkout scm
    databricks.validate('dev')
    databricks.deploy('dev')
    databricks.runBundleJob('dev', 'example_smoke_test')
}
```

## Documentación

- [Arquitectura y seguridad](docs/arquitectura.md): empieza aquí para entender el diseño.
- [Configuración de Jenkins, plugins y credenciales](docs/configuracion-jenkins.md)
- [Referencia de métodos y configuración](docs/referencia.md)
- Ejemplos: [pipeline completo](docs/examples/Jenkinsfile) y [pipeline personalizado](docs/examples/Jenkinsfile.custom)

## Pruebas

Necesitas JDK 21, `sh` y `jq`. Si cambias los valores de `resources/azure.json`, actualiza también `AzureSpec`.

```bash
./gradlew test
```

Las pruebas no se conectan a Azure ni a Databricks. El informe queda en `build/reports/tests/test/index.html`.
