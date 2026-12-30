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
    try {
        log.info("Descargando scripts de Databricks")
        def artifactPath = "Databricks/scripts/scripts.zip"
        def targetFolderScripts = "Databricks"

        artifactory.downloadSpecificArtifact(
            patterns: artifactPath,
            target: "${targetFolderScripts}/"
        )

        unzip zipFile: artifactPath, dir: targetFolderScripts
        sh """
            chmod a+x -R ./${targetFolderScripts}/
        """
    } catch (Exception e) {
        log.error("Error al descargar o descomprimir los scripts de Databricks: ${e.message}")
        throw e
    }    
}

def buildDatabricksWorkspace() {
    if (CONF_COMPONENTS_EXCLUDE_LIST == '' || !CONF_COMPONENTS_EXCLUDE_LIST.contains('WORKSPACE')) {
        log.info("Get Databricks Workspaces")

        // Incluye la carpeta junto con su contenido en el zip
        zip zipFile: "${CONF_FOLDER_DATABRICKS_FILES}/${CONF_ROOT_ARTIFACT}.zip", dir: '.', glob: "${CONF_ROOT_ARTIFACT}/**/*"
    } else {
        log.info2("Excluyendo generación de workspace de Databricks")
    }
}

def deployDatabricksWorkspace() {
    try{
        if (CONF_COMPONENTS_EXCLUDE_LIST == '' || !CONF_COMPONENTS_EXCLUDE_LIST.contains('WORKSPACE')) {
            log.info("Deploying Databricks Workspaces")    
            unzip zipFile: "${CONF_FOLDER_DATABRICKS_FILES}/${CONF_ROOT_ARTIFACT}.zip", dir: 'app'

            sh """
                export DATABRICKS_CONFIG_FILE=${databricksCfg}
                databricks workspace import-dir ${WORKSPACE}/app/ ${CONF_FOLDER_DESTINATION_NAME} --overwrite
            """
        } else {
            log.info2("Excluyendo despliegue de workspace de Databricks")
        }
    } catch () {
        log.error("Error al desplegar workspace de Databricks: ${e.message}")
        throw e
    }
}

def buildDatabricksDashboards() {
    if (CONF_COMPONENTS_EXCLUDE_LIST == '' || !CONF_COMPONENTS_EXCLUDE_LIST.contains('DASHBOARDS')) {
        log.info("Get Databricks Dashboards")
        pipelineUtil.withSecretEnv(
            [
                [var: 'DATABRICKS_ORIGIN_TOKEN', password: "${originEnvironmentToken}"]
            ]
        ) {
            sh """
                export DATABRICKS_HOST='${databricksOriginDetails.host}'
                export DATABRICKS_ORIGIN_TOKEN='${DATABRICKS_ORIGIN_TOKEN}'

                pwsh -Command './${scriptsFolder}/dashboards/DatabricksBuildDashboard.ps1'
            """
        }

        log.info("Check if dashboards.json exists")
        if (fileExists("${env.WORKSPACE}/dashboards.json")) {
            log.succ("El archivo dashboards.json existe.")
            sh "mv dashboards.json ${CONF_FOLDER_DATABRICKS_FILES}/" 
        } else {
            log.warn("El archivo dashboards.json no existe.")
        }
    } else {
        log.info2("Excluyendo generación de dashboards de Databricks")
    }
}

def deployDatabricksDashboards() {
    try {
        if (CONF_COMPONENTS_EXCLUDE_LIST == '' || !CONF_COMPONENTS_EXCLUDE_LIST.contains('DASHBOARDS')) {
            log.info("Deploy Dashboards - [[Deploy Dashboards]]")
            pipelineUtil.withSecretEnv(
                [
                    [var: 'DATABRICKS_DESTINATION_TOKEN', password: "${targetEnvironmentToken}"]
                ]
            ) {
                sh """
                    export DEPLOY_DATABRICKS_HOST='${databricksTargetDetails.host}'
                    export DATABRICKS_DESTINATION_TOKEN='${DATABRICKS_DESTINATION_TOKEN}'

                    pwsh -Command './${scriptsFolder}/dashboards/DatabricksDeployDashboards.ps1' -FilePathResources '${WORKSPACE}/${CONF_FOLDER_DATABRICKS_FILES}'
                """
            }
        } else {
            log.info2("Excluyendo despliegue de dashboards de Databricks")
        }
    } catch (Exception e) {
        log.error("Error al desplegar dashboards de Databricks: ${e.message}")
        throw e
    }
}

def buildDatabricksClusters() {
    if (CONF_COMPONENTS_EXCLUDE_LIST == '' || !CONF_COMPONENTS_EXCLUDE_LIST.contains('CLUSTERS')) {
        log.info("Get Databricks Clusters")
        pipelineUtil.withSecretEnv(
            [
                [var: 'DATABRICKS_ORIGIN_TOKEN', password: "${originEnvironmentToken}"]
            ]
        ){
            sh """
                export DATABRICKS_HOST='${databricksOriginDetails.host}'
                export DATABRICKS_ORIGIN_TOKEN='${DATABRICKS_ORIGIN_TOKEN}'
                export ORIGIN_DATABRICKS_CLUSTERS_LIST_TO_DEPLOY='${ORIGIN_DATABRICKS_CLUSTERS_LIST_TO_DEPLOY}'
                export ORIGIN_DATABRICKS_CLUSTERS_RENAME_JSON='${ORIGIN_DATABRICKS_CLUSTERS_RENAME_JSON}'
                export ORIGIN_DATABRICKS_CLUSTERS_TAGS_JSON='${ORIGIN_DATABRICKS_CLUSTERS_TAGS_JSON}'
                export ORIGIN_DATABRICKS_CLUSTERS_POLICIES_MAX_WORKERS='${ORIGIN_DATABRICKS_CLUSTERS_POLICIES_MAX_WORKERS}'
                export ORIGIN_DATABRICKS_CLUSTERS_POLICIES_DO_NOT_ALLOW_PHOTON='${ORIGIN_DATABRICKS_CLUSTERS_POLICIES_DO_NOT_ALLOW_PHOTON}'
                export ORIGIN_DATABRICKS_CLUSTERS_POLICIES_MAXIMUM_AMOUNT_OF_CPUS='${ORIGIN_DATABRICKS_CLUSTERS_POLICIES_MAXIMUM_AMOUNT_OF_CPUS}'
                export ORIGIN_DATABRICKS_CLUSTERS_POLICIES_SERIES_OF_PERMITTED_MACHINES='${ORIGIN_DATABRICKS_CLUSTERS_POLICIES_SERIES_OF_PERMITTED_MACHINES}'
                export ORIGIN_DATABRICKS_CLUSTERS_POLICIES_VALIDATE_AUTO_END_AT_ZERO='${ORIGIN_DATABRICKS_CLUSTERS_POLICIES_VALIDATE_AUTO_END_AT_ZERO}'
                export ORIGIN_DATABRICKS_CLUSTERS_PERMISSION='${ORIGIN_DATABRICKS_CLUSTERS_PERMISSION}'

                pwsh -Command './${scriptsFolder}/clusters/DatabricksBuildClusters.ps1'
            """
        }

        log.info("Check if cluster_policies.json exists")
        def files = ["cluster_policies.json","libraries.json","cluster_permissions.json","clusters.json"]

        files.each { file ->
            if (fileExists("${env.WORKSPACE}/${file}")) {
                log.succ("El archivo ${file} existe.")
                sh "mv ${file} ${CONF_FOLDER_DATABRICKS_FILES}/"
            } else {
                log.warn("El archivo ${file} no existe.")   
            }
        }
    } else {
        log.info2("Excluyendo generacion de clusters de Databricks")
    }
}

def deployDatabricksClusters() {
    try {
        if (CONF_COMPONENTS_EXCLUDE_LIST == '' || !CONF_COMPONENTS_EXCLUDE_LIST.contains('CLUSTERS')) {
            log.info("Deploy Clusters - [[Deploy Clusters]]")
            pipelineUtil.withSecretEnv(
                [
                    [var: 'DATABRICKS_DESTINATION_TOKEN', password: "${targetEnvironmentToken}"]
                ]
            ) {
                sh """
                export DEPLOY_DATABRICKS_HOST='${databricksTargetDetails.host}'
                export DATABRICKS_DESTINATION_TOKEN='${DATABRICKS_DESTINATION_TOKEN}'

                pwsh -Command './${scriptsFolder}/clusters/DatabricksDeployClusters.ps1' -FilePathResources '${WORKSPACE}/${CONF_FOLDER_DATABRICKS_FILES}'
                """
            }
        } else {}
    } catch (Exception e) {
        
        throw e
    }
}




























