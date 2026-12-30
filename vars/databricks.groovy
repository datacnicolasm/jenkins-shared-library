import groovy.transform.Field
import org.porvenir.pipelineUtility

@Field def pipelineUtil = new pipelineUtility()
@Field def azureService
@Field def config

// Rama origen y destino
@Field def originKey = ''
@Field def targetKey = ''

// Variables relacionadas al ambiente origen
@Field def databricksOriginDetails
@Field def originEnvironmentToken = ''

// Variables relacionadas al ambiente destino
@Field def databricksTargetDetails
@Field def targetEnvironmentToken = ''

// Variables de configuracion
@Field def databricksCfg = "/root/.databrickscfg_dir/.databrickscfg"
@Field def scriptsFolder = 'Databricks/scripts'
@Field def CONF_FOLDER_DATABRICKS_FILES = 'DatabricksFiles'
@Field def CONF_FOLDER_DESTINATION_NAME = '/'
@Field def CONF_ROOT_ARTIFACT = ''
@Field def CONF_COMPONENTS_EXCLUDE_LIST = ""
@Field def DEPLOY_DATABRICKS_SA_NAME = ""

// Variables relacionadas a los clusters de Databricks
@Field def ORIGIN_DATABRICKS_CLUSTERS_LIST_TO_DEPLOY = ""
@Field def ORIGIN_DATABRICKS_CLUSTERS_RENAME_JSON = ""
@Field def ORIGIN_DATABRICKS_CLUSTERS_TAGS_JSON = ""
@Field def ORIGIN_DATABRICKS_CLUSTERS_POLICIES_MAX_WORKERS = ""
@Field def ORIGIN_DATABRICKS_CLUSTERS_POLICIES_DO_NOT_ALLOW_PHOTON = ""
@Field def ORIGIN_DATABRICKS_CLUSTERS_POLICIES_MAXIMUM_AMOUNT_OF_CPUS = ""
@Field def ORIGIN_DATABRICKS_CLUSTERS_POLICIES_SERIES_OF_PERMITTED_MACHINES = ""
@Field def ORIGIN_DATABRICKS_CLUSTERS_POLICIES_VALIDATE_AUTO_END_AT_ZERO = ""
@Field def ORIGIN_DATABRICKS_CLUSTERS_PERMISSION = ""

// Variables relacionadas a los jobs de Databricks
@Field def ORIGIN_DATABRICKS_JOB_EXPAND_TASKS = ""
@Field def ORIGIN_DATABRICKS_JOB_RENAME_JSON = ""
@Field def ORIGIN_DATABRICKS_JOBS_LIST_TO_DEPLOY = ""
@Field def ORIGIN_DATABRICKS_JOBS_TAGS_JSON = ""
@Field def ORIGIN_DATABRICKS_JOB_RENAME_PARAMETERS = ""

// Variables relacionadas a los external locations de Databricks
@Field def ORIGIN_DATABRICKS_EXTLOCATION_RENAME_JSON = ""
@Field def ORIGIN_DATABRICKS_EXTLOCATIONS_LIST_TO_DEPLOY = ""

// Variables relacionadas a los catalogs de Databricks
@Field def ORIGIN_DATABRICKS_CATALOGS_RENAME_JSON = ""
@Field def ORIGIN_DATABRICKS_CATALOGS_LIST_TO_DEPLOY = ""

// Variables relacionadas a los schemas de Databricks
@Field def ORIGIN_DATABRICKS_SCHEMAS_RENAME_JSON = ""
@Field def ORIGIN_DATABRICKS_SCHEMAS_LIST_TO_DEPLOY = ""
    
// Variables relacionadas a los volumes de Databricks
@Field def ORIGIN_DATABRICKS_VOLUMES_RENAME_JSON = ""
@Field def ORIGIN_DATABRICKS_VOLUMES_LIST_TO_DEPLOY = ""
    
def init() {
    try {
        config = readYaml(file: 'Jenkinsfile.yaml')
        env.porvNamespace = 'databricks'

        // Se asignan los tokens de los ambientes origen y destino
        if (env.environment == 'develop') {
            originKey = 'develop'
            targetKey = 'develop'
        } else if (env.environment == 'release') {
            originKey = 'develop'
            targetKey = 'release'
        } else {
            originKey = 'release'
            targetKey = 'main'
        }

        //  Se obtiene el token de Databricks desde Key Vault
        container('azcli'){
            azureService = new org.porvenir.azure.AzureService(this, 'PORV-PRD')
            azureService.login()
            def credsId = [
                'main'    : 'KV-DEVOPS-AZU-DATABRICKS-PRD',
                'release' : 'KV-DEVOPS-AZU-DATABRICKS-QA',
                'develop' : 'KV-DEVOPS-AZU-DATABRICKS-PT'
            ]

            originEnvironmentToken = azureService.getKeyVaultSecret('DEVOPS', credsId[originKey]).replaceAll('"', '')
            targetEnvironmentToken = azureService.getKeyVaultSecret('DEVOPS', credsId[targetKey]).replaceAll('"', '')
        }

        def adfFile = libraryResource 'databricks.json'
        def adfProps = readJSON test: adfFile

        def originConfigConn = 'develop'
        if (env.branch == ~/(develop|release)/) {
            originConfigConn = env.branch
        } else if (env.branch.startsWith('hotfix/') || env.branch.startsWith('fix-release/')) {
            originConfigConn = 'release'
        }

        databricksOrigiinDetails = adfProps."${env.porvNamespace}"."${originConfigConn}"
        databricksTargetDetails = adfProps."${env.porvNamespace}"."${env.environment}"

        sh """
            mkdir -p ${CONF_FOLDER_DATABRICKS_FILES}
            chmod 777 ${CONF_FOLDER_DATABRICKS_FILES}
        """

        def foler_destination_project = config."FOLDER_DESTINATION_PROJECT" ?: ''

        log.info("FOLDER_DESTINATION_PROJECT: ${foler_destination_project}")

        if (foler_destination_project == '' || !foler_destination_project.startsWith('/Live/')) {
            log.error("EJEN002 - La propiedad FOLDER_DESTINATION_PROJECT no está definida en el archivo Jenkinsfile.yaml o no comienza con '/Live/'")
        }

        // Se establece la carpeta de destino para los archivos de configuracion
        CONF_FOLDER_DESTINATION_NAME = foler_destination_project
        CONF_ROOT_ARTIFACT = getValuesFromPR('CONF_ROOT_ARTIFACT') ?: 'Live'

        // Especifica un arreglo de componentes de Databricks que no dese que se desplueguen
        CONF_COMPONENTS_EXCLUDE_LIST = getValuesFromPR('CONF_COMPONENTS_EXCLUDE_LIST') ?: '' //Por ejemplo: [“WORKSPACE”, “EXTERNAL_LOCATIONS”]

        // Se actualiza la variable relacionada al service account de Databricks del ambiente destino
        DEPLOY_DATABRICKS_SA_NAME = databricksTargetDetails.serviceAccount

        //Se actualizan las variables relacionadas a los clusters de Databricks, extraidas del Body del Pull Request
        ORIGIN_DATABRICKS_CLUSTERS_LIST_TO_DEPLOY = getValuesFromPR('ORIGIN_DATABRICKS_CLUSTERS_LIST_TO_DEPLOY')
        ORIGIN_DATABRICKS_CLUSTERS_RENAME_JSON = getValuesFromPR('ORIGIN_DATABRICKS_CLUSTERS_RENAME_JSON')
        ORIGIN_DATABRICKS_CLUSTERS_TAGS_JSON = getValuesFromPR('ORIGIN_DATABRICKS_CLUSTERS_TAGS_JSON')
        ORIGIN_DATABRICKS_CLUSTERS_POLICIES_MAX_WORKERS = getValuesFromPR('ORIGIN_DATABRICKS_CLUSTERS_POLICIES_MAX_WORKERS')
        ORIGIN_DATABRICKS_CLUSTERS_POLICIES_DO_NOT_ALLOW_PHOTON = getValuesFromPR('ORIGIN_DATABRICKS_CLUSTERS_POLICIES_DO_NOT_ALLOW_PHOTON')
        ORIGIN_DATABRICKS_CLUSTERS_POLICIES_MAXIMUM_AMOUNT_OF_CPUS = getValuesFromPR('ORIGIN_DATABRICKS_CLUSTERS_POLICIES_MAXIMUM_AMOUNT_OF_CPUS')
        ORIGIN_DATABRICKS_CLUSTERS_POLICIES_SERIES_OF_PERMITTED_MACHINES = getValuesFromPR('ORIGIN_DATABRICKS_CLUSTERS_POLICIES_SERIES_OF_PERMITTED_MACHINES')
        ORIGIN_DATABRICKS_CLUSTERS_POLICIES_VALIDATE_AUTO_END_AT_ZERO = getValuesFromPR('ORIGIN_DATABRICKS_CLUSTERS_POLICIES_VALIDATE_AUTO_END_AT_ZERO')
        ORIGIN_DATABRICKS_CLUSTERS_PERMISSION = getValuesFromPR('ORIGIN_DATABRICKS_CLUSTERS_PERMISSION')

        // Se actualizan las variables relacionadas a los Jobs de Databricks, extraidas del Body del Pull Request
        ORIGIN_DATABRICKS_JOB_EXPAND_TASKS = getValuesFromPR('ORIGIN_DATABRICKS_JOB_EXPAND_TASKS') == '' ? 'true' : getValuesFromPR('ORIGIN')
        ORIGIN_DATABRICKS_JOB_RENAME_JSON = getValuesFromPR('ORIGIN_DATABRICKS_JOB_RENAME_JSON')
        ORIGIN_DATABRICKS_JOBS_LIST_TO_DEPLOY = getValuesFromPR('ORIGIN_DATABRICKS_JOBS_LIST_TO_DEPLOY')
        ORIGIN_DATABRICKS_JOBS_TAGS_JSON = getValuesFromPR('ORIGIN_DATABRICKS_JOBS_TAGS_JSON')
        ORIGIN_DATABRICKS_JOB_RENAME_PARAMETERS = getValuesFromPR('ORIGIN_DATABRICKS_JOB_RENAME_PARAMETERS')

        // Se actualizan las variables relacionadas a los external locations de Databricks, extraidos del Body del Pull Request
        ORIGIN_DATABRICKS_EXTLOCATION_RENAME_JSON = getValuesFromPR('ORIGIN_DATABRICKS_EXTLOCATION_RENAME_JSON')
        ORIGIN_DATABRICKS_EXTLOCATIONS_LIST_TO_DEPLOY = getValuesFromPR('ORIGIN_DATABRICKS_EXTLOCATIONS_LIST_TO_DEPLOY')

        // Se actualizan las variables relacionadas a los catalogs de Databricks, extraidos del Body del Pull Request
        ORIGIN_DATABRICKS_CATALOGS_RENAME_JSON = getValuesFromPR('ORIGIN_DATABRICKS_CATALOGS_RENAME_JSON')
        ORIGIN_DATABRICKS_CATALOGS_LIST_TO_DEPLOY = getValuesFromPR('ORIGIN_DATABRICKS_CATALOGS_LIST_TO_DEPLOY')

        // Se actualizan las variables relacionadas a los schemas de Databricks, extraidos del Body del Pull Request
        ORIGIN_DATABRICKS_SCHEMAS_RENAME_JSON = getValuesFromPR('ORIGIN_DATABRICKS_SCHEMAS_RENAME_JSON')
        ORIGIN_DATABRICKS_SCHEMAS_LIST_TO_DEPLOY = getValuesFromPR('ORIGIN_DATABRICKS_SCHEMAS_LIST_TO_DEPLOY')
    
        // Se actualizan las variables relacionadas a los volumes de Databricks, extraidos del Body del Pull Request
        ORIGIN_DATABRICKS_VOLUMES_RENAME_JSON = getValuesFromPR('ORIGIN_DATABRICKS_VOLUMES_RENAME_JSON')
        ORIGIN_DATABRICKS_VOLUMES_LIST_TO_DEPLOY = getValuesFromPR('ORIGIN_DATABRICKS_VOLUMES_LIST_TO_DEPLOY')

    } catch (NullPointerException e) {
        log.error('EJEN001 - Por favor valide el archivo Jenkinsfile.yaml y sus propiedades', flase)
        log.error('NullPointerException caught during initialization' + e.message, true)
    } catch (Exception e) {
        log.error('Exception caught during initialization' + e.message, true)
        throw e
    }
}

def databricksOriginConnection(){
    configContainerConnection(databricksOriginDetails.host, originEnvironmentToken)
}

def databricksDestinationConnection(){
    configContainerConnection(databricksTargetDetails.host, targetEnvironmentToken)
}

def configContainerConnection(String host, String token) {
    log.info("Configurando conexión con Databricks")
    pipelineUtil.WithSecretEnv(
        [
            [var: 'DATABRICKS_ORIGIN_HOST', password: "${host}"],
            [var: 'DATABRICKS_ORIGIN_TOKEN', password: "${token}"]
        ]
    ) {
        sh """
            echo "Configurando ~/.databrickscfs..."
            if [ -d ${databricksCfg} ]; then
                rm -rf ${databricksCfg}
            fi
            mkdir -p ~/.databrickscfs_dir
            echo "[DEFAULT]" > ${databricksCfg}
            echo "host = ${DATABRICKS_ORIGIN_HOST}" >> ${databricksCfg}
            echo "token = ${DATABRICKS_ORIGIN_TOKEN}" >> ${databricksCfg}
        """
    }
}

def getScripts() {
    
}
