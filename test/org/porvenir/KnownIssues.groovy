package org.porvenir

/**
 * Known defects in vars/databricks.groovy, which must not be edited.
 * Tests apply these repairs to a temporary copy under build/. Each repair only
 * applies while its defect exists, so fixing the original keeps the tests green.
 */
class KnownIssues {

    static final String FILE = 'vars/databricks.groovy'

    static final List<Map<String, String>> ISSUES = [
        [id: 'readjson-test', find: 'readJSON test:', replace: 'readJSON text:',
         text: "readJSON uses 'test:' instead of 'text:'"],
        [id: 'pattern-equality', find: '== ~/', replace: '==~ /',
         text: "'== ~/' compares with a Pattern instead of matching with '==~'"],
        [id: 'origin-details-typo', find: 'databricksOrigiinDetails', replace: 'databricksOriginDetails',
         text: "'databricksOrigiinDetails' is misspelled, so databricksOriginDetails stays null"],
        [id: 'expand-tasks-key', find: "getValuesFromPR('ORIGIN')", replace: "getValuesFromPR('ORIGIN_DATABRICKS_JOB_EXPAND_TASKS')",
         text: "ORIGIN_DATABRICKS_JOB_EXPAND_TASKS reads the key 'ORIGIN'"],
        [id: 'false-typo', find: ', flase)', replace: ', false)',
         text: "'flase' is misspelled in the NullPointerException handler"],
        [id: 'cfg-dir-typo', find: 'mkdir -p ~/.databrickscfs_dir', replace: 'mkdir -p /root/.databrickscfg_dir',
         text: 'The folder created for .databrickscfg does not match its path'],
    ]

    static String original() {
        return new File(FILE).getText('UTF-8')
    }

    static List<Map<String, String>> present(String source = original()) {
        return ISSUES.findAll { source.contains(it.find) }
    }

    static String repaired(String source = original()) {
        String result = source
        ISSUES.each { result = result.replace(it.find, it.replace) }
        return result
    }

    /** Copies the library to a temporary folder, replacing vars/databricks.groovy. */
    static File libraryCopy(File root, String source) {
        ['src', 'vars', 'resources'].each { dir ->
            new File(dir).eachFileRecurse(groovy.io.FileType.FILES) { File f ->
                File target = new File(root, f.path)
                target.parentFile.mkdirs()
                target.bytes = f.bytes
            }
        }
        new File(root, FILE).setText(source, 'UTF-8')
        return root
    }

    static void main(String[] args) {
        present().each { println "::warning file=${FILE},title=Known issue ${it.id}::${it.text}" }
        println "${present().size()} known issue(s) in ${FILE}"
    }
}
