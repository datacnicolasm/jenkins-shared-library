package org.company

import org.company.databricks.Workspace
import spock.lang.Unroll

class WorkspaceSpec extends PipelineSpec {

    static final String SYNC = "databricksWorkspace.syncRepo(url: 'https://github.com/acme/etl.git', path: '/Repos/ci/etl', branch: 'main')"

    def "general CLI entry points"() {
        given:
        outputs['current-user'] = '{"userName":"sp"}'
        outputs['clusters'] = ' [] \n'

        expect:
        run('databricks.version()') == '1.34.0'
        run('databricks.currentUser()').userName == 'sp'
        run("databricks.cliOutput(['clusters', 'list'])") == '[]'

        when:
        run("databricks.cli(['clusters', 'list'])")

        then:
        commands.last() == 'cli clusters list'
    }

    def "workspace file operations"() {
        when:
        run("databricksWorkspace.mkdirs('/Shared/app/')")
        def listed = run("databricksWorkspace.list('/Shared/app')")
        run("databricksWorkspace.importDir(source: 'nb', target: '/Shared/app')")
        run("databricksWorkspace.delete(path: '/Shared/app', recursive: true, confirm: true)")

        then:
        listed == []
        commands == ['cli workspace mkdirs /Shared/app',
                     'cli workspace list /Shared/app --output json',
                     'cli workspace mkdirs /Shared/app',
                     'cli workspace import-dir nb /Shared/app --overwrite',
                     'cli workspace delete /Shared/app --recursive']
    }

    def "creates a missing Git folder"() {
        given:
        outputs['repos create'] = '{"id":11}'
        outputs['repos get'] = '{"id":11,"branch":"main"}'

        expect:
        run(SYNC).branch == 'main'
        commands == ['cli_lookup workspace get-status /Repos/ci/etl --output json',
                     'cli repos create https://github.com/acme/etl.git --path /Repos/ci/etl --output json',
                     'cli repos update 11 --branch main',
                     'cli repos get 11 --output json']
    }

    def "updates an existing Git folder"() {
        given:
        outputs['workspace get-status'] = '{"object_id":12}'
        outputs['repos get'] = '{"id":12,"url":"https://github.com/acme/etl"}'

        when:
        run(SYNC)

        then:
        commands.contains('cli repos update 12 --branch main')
        !commands.any { it.contains('repos create') }
    }

    def "refuses to update a Git folder of another repository"() {
        given:
        outputs['workspace get-status'] = '{"object_id":12}'
        outputs['repos get'] = '{"id":12,"url":"https://github.com/acme/other"}'

        when:
        run(SYNC)

        then:
        thrown(IllegalStateException)
        !commands.any { it.contains('repos update') }
    }

    def "passes provider, tag and Git credential"() {
        given:
        def req = Workspace.repoRequest(url: 'https://dev.azure.com/o/p/_git/r', path: '/Repos/r',
            provider: 'azuredevopsservices', tag: 'v1', gitCredentialId: 3)

        expect:
        Workspace.createArgs(req) == ['repos', 'create', 'https://dev.azure.com/o/p/_git/r', 'azureDevOpsServices',
                                      '--path', '/Repos/r', '--git-credential-id', '3']
        Workspace.updateArgs('9', req) == ['repos', 'update', '9', '--tag', 'v1', '--git-credential-id', '3']
    }

    @Unroll
    def "rejects invalid Git folder input #override"() {
        when:
        Workspace.repoRequest([url: 'https://github.com/a/b', path: '/Repos/b', branch: 'main'] + override)

        then:
        thrown(IllegalArgumentException)

        where:
        override << [[url: null], [url: 'git@github.com:a/b.git'], [url: 'https://u:p@github.com/a/b'],
                     [branch: null], [tag: 'v1'], [provider: 'svn'], [path: 'relative'], [path: '/a/../b']]
    }

    @Unroll
    def "refuses to delete #options"() {
        when:
        Workspace.deleteArgs(options)

        then:
        thrown(IllegalArgumentException)

        where:
        options << [[path: '/Shared/app'], [path: '/', confirm: true], [path: '/Shared', confirm: true],
                    [path: '/Workspace/Users', confirm: true]]
    }
}
