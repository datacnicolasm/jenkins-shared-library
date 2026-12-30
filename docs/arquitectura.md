# Arquitectura, seguridad y desarrollo

## Una librería, varios módulos

El repositorio es una única librería compartida de Jenkins. Cada área funcional es un archivo de `vars/`, de modo que los equipos cargan una sola dependencia y versionan todo junto.

## Capas

- **`vars/`**: puntos de entrada. Solo delegan en una clase de `src/`.
- **`src/org/company/`**: validación, construcción de comandos y orquestación. Las clases reciben el script del pipeline (`steps`) para invocar pasos de Jenkins.
- **`resources/org/company/databricks-cli.sh`**: preámbulo común de cada llamada a la CLI. Comprueba que la CLI y las credenciales existen y distingue una ruta inexistente de otros errores.

## Compatibilidad con CPS

Jenkins transforma el código Groovy para poder pausar y reanudar pipelines.

- Todas las clases implementan `Serializable`.
- Los métodos que invocan pasos de Jenkins usan bucles `for` y evitan argumentos por defecto.
- La lógica pura (validación, construcción de argumentos, JSON) vive en métodos estáticos `@NonCPS`, que nunca llaman a pasos de Jenkins.
- El JSON se lee con `JsonSlurperClassic`, que produce colecciones serializables.
- La plantilla usa un pipeline *scripted* para que toda la lógica quede en `src/`.

## Seguridad

- Los secretos solo existen como credenciales de Jenkins. `withCredentials` los expone como `ARM_CLIENT_ID`, `ARM_CLIENT_SECRET` y `ARM_TENANT_ID` únicamente dentro del bloque, y el código Groovy nunca lee su valor.
- `DATABRICKS_AUTH_TYPE=azure-client-secret` impide que la CLI use otras credenciales presentes en el agente.
- Solo se aceptan hosts de Azure Databricks, para que los tokens no se envíen a otros servidores.
- Los scripts empiezan con `#!/bin/sh` y `set +x`, así que Jenkins no imprime la traza de la shell.
- Cada argumento se entrecomilla para evitar inyección de comandos. `testCommand` es la excepción: se ejecuta tal cual.
- Las operaciones destructivas (`destroy`, `delete`) exigen `confirm: true`.
- Las pruebas y las aprobaciones se ejecutan fuera del bloque de credenciales.

Ten en cuenta estas limitaciones:

- Los comandos y sus argumentos aparecen en el log. No pongas secretos en `vars` ni en `params`.
- Cualquier comando dentro de `azureAuth { }` puede leer las credenciales. Lo mismo ocurre con los scripts de construcción de artefactos de un bundle.
- La validación de pull requests usa las credenciales de `validationTarget`. Elige un entorno de bajo privilegio y no construyas pull requests de forks no confiables.
- Las reglas de ramas y aprobación están en el `Jenkinsfile`. Para que sean obligatorias, protege las ramas y limita quién accede a las credenciales de producción.

## Desarrollo

Las pruebas usan Spock y JenkinsPipelineUnit sobre Groovy 2.4, la versión que usa Jenkins. `CpsSpec` además compila la librería con la transformación CPS real y serializa el estado en cada llamada a `sh`.

```bash
./gradlew test
```

Para añadir una operación:

1. Implementa la lógica en una clase de `src/org/company/`.
2. Valida las opciones con `Options` y ejecuta la CLI mediante `DatabricksCli`.
3. Expón un método de una línea en `vars/`. Evita nombres de pasos de Jenkins como `run`, `sh` o `withCredentials` en los métodos internos.
4. Añade pruebas en `test/org/company/` y actualiza la [referencia](referencia.md).

No uses sintaxis posterior a Groovy 2.4, como lambdas (`->`), `var` o `!in`.
