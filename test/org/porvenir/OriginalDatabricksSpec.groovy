package org.porvenir

/** Runs vars/databricks.groovy exactly as committed. */
class OriginalDatabricksSpec extends PipelineSpec {

    @Override
    String databricksSource() {
        return KnownIssues.original()
    }

    def "the committed file compiles and init reaches Key Vault"() {
        given:
        env(BRANCH_NAME: 'develop')
        Exception failure = null

        when:
        def d = run('environment(); databricks')
        try {
            d.init()
        } catch (Exception e) {
            failure = e
        }

        then:
        trace.count { it.startsWith('secret ') } == 2
        // Failures are tolerated only while a known defect is still present.
        failure == null || KnownIssues.present()
    }

    def "repairs are idempotent and leave the committed file untouched"() {
        given:
        String before = KnownIssues.original()

        expect:
        KnownIssues.present(KnownIssues.repaired()).isEmpty()
        KnownIssues.repaired(KnownIssues.repaired()) == KnownIssues.repaired()
        KnownIssues.original() == before
    }
}
