# Arquitectura y seguridad

## Responsabilidades

| Carpeta | Qué contiene | Regla |
| --- | --- | --- |
| `src/org/company/` | Clases genéricas | Nada específico de Databricks. |
| `vars/` | Lo que se llama desde un `Jenkinsfile` | Toda la lógica de Databricks está en `databricks.groovy`. |
| `resources/` | Configuración en JSON | Solo datos. Nunca secretos. |

## Clases genéricas

- **`AzureAuth`** lee `azure.json`, expone el service principal con `withCredentials` y pide tokens OAuth a Microsoft Entra ID.
- **`KeyVault`** usa `AzureAuth` para obtener un token y lee secretos mediante la API REST de Key Vault. `defaultVault()` devuelve el Key Vault indicado en `azure.json`.
- **`Config`** carga los archivos de `resources/` y valida valores.
- **`Shell`** ejecuta comandos sin traza y entrecomilla los argumentos.

`AzureAuth` y `KeyVault` no tienen un archivo propio en `vars/`. Cada operación de Databricks se autentica sola, así que quien escribe un `Jenkinsfile` no tiene que manejar credenciales. Si añades otra tecnología, por ejemplo `vars/storage.groovy`, reutiliza las mismas clases:

```groovy
import org.company.KeyVault
import org.company.Shell

def listFiles() {
    new KeyVault(this).withSecrets('kv-example', [API_KEY: 'storage-api-key']) {
        Shell.run(this, 'my-tool list')   // my-tool recibe $API_KEY
    }
}
```

## Recorrido de `databricks.deploy('dev')`

1. `deploy` llama a `bundle`, que abre una conexión con `connect`.
2. `connect` traduce `dev` a la clave `develop` y lee `host` y `serviceAccount` en `databricks.json`.
3. `KeyVault.withSecrets` crea una carpeta temporal privada en el agente.
4. `AzureAuth.saveToken` pide un token para Key Vault.
5. `KeyVault` descarga `<serviceAccount>-client-id` y `<serviceAccount>-client-secret`. Si `serviceAccount` está vacío, usa `databricks-dev`.
6. `Shell.run` exporta esos valores como `ARM_CLIENT_ID` y `ARM_CLIENT_SECRET` y ejecuta la CLI con `--target dev`.
7. Al terminar, incluso si hay un error, se borra la carpeta temporal.

## Dos identidades

| Identidad | Dónde vive | Para qué sirve |
| --- | --- | --- |
| Service principal de Jenkins | Credencial de Jenkins | Leer el Key Vault. |
| Cuenta de servicio de cada ambiente | Secretos en el Key Vault | Operar en el workspace de Databricks. |

## Seguridad

- Los secretos nunca se guardan en variables de Groovy. Viajan por la entrada estándar de `curl` y se guardan en una carpeta temporal accesible solo para el usuario del agente.
- Los scripts empiezan con `#!/bin/sh` y `set +x`, así que Jenkins no imprime la traza.
- El token de Azure solo se envía a `*.vault.azure.net`, y las credenciales de Databricks solo a `*.azuredatabricks.net`.
- `DATABRICKS_AUTH_TYPE=azure-client-secret` impide que la CLI use otras credenciales del agente.
- Los argumentos se entrecomillan para evitar inyección de comandos.
- Las pruebas del proyecto y la aprobación manual ocurren fuera del bloque autenticado.

Limitaciones que conviene conocer:

- Jenkins no enmascara en el log los secretos leídos de Key Vault. No los imprimas.
- Los secretos solo están disponibles en comandos ejecutados con `Shell.run` o `Shell.output`.
- Los comandos de la CLI y sus argumentos aparecen en el log. No pongas secretos en `params`.
- `testCommand` se ejecuta tal cual en la shell.
- El service principal de Jenkins puede leer los secretos de todos los ambientes, y cualquier `Jenkinsfile` puede llamar a `databricks.deploy('prod')`. La aprobación solo se aplica dentro de `databricks.pipeline()`. En un entorno real, separa las credenciales de producción y restringe quién puede usarlas.

## Compatibilidad con CPS

Jenkins transforma el código Groovy para poder pausar pipelines. Por eso las clases implementan `Serializable`, los métodos que llaman a pasos de Jenkins usan bucles `for` y la lógica pura lleva `@NonCPS`. Usa solo sintaxis de Groovy 2.4.

## Desarrollo

`./gradlew test` ejecuta las pruebas. `AzureSpec` prueba la autenticación con un `curl` simulado, `DatabricksSpec` prueba `vars/databricks.groovy` y `CpsSpec` ejecuta el código con la transformación CPS de Jenkins.
