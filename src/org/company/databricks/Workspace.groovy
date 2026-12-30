package org.company.databricks

import com.cloudbees.groovy.cps.NonCPS
import org.company.core.DatabricksCli
import org.company.core.Options

/** Workspace files and Git folders (formerly Repos). */
class Workspace implements Serializable {

    private static final long serialVersionUID = 1L

    static final List<String> PROVIDERS = ['gitHub', 'gitHubEnterprise', 'gitLab', 'gitLabEnterpriseEdition',
                                           'bitbucketCloud', 'bitbucketServer', 'azureDevOpsServices', 'awsCodeCommit']

    Object steps
    DatabricksCli cli

    Workspace(Object steps) {
        this.steps = steps
        this.cli = new DatabricksCli(steps)
    }

    Map currentUser() {
        return (Map) cli.json(['current-user', 'me'], [:])
    }

    void mkdirs(String path) {
        cli.run(['workspace', 'mkdirs', workspacePath('mkdirs', path)])
    }

    List list(String path) {
        return (List) cli.json(['workspace', 'list', workspacePath('list', path)], [])
    }

    void importDir(Map options) {
        Map<String, Object> cmd = importCommand(options)
        cli.run(['workspace', 'mkdirs', (String) cmd.target])
        cli.run((List<String>) cmd.args)
    }

    void delete(Map options) {
        cli.run(deleteArgs(options))
    }

    Map getRepo(String path) {
        return (Map) cli.json(['repos', 'get', workspacePath('getRepo', path)], [:])
    }

    /** Creates the Git folder when missing, then checks out the branch or tag. */
    Map syncRepo(Map options) {
        Map<String, Object> req = repoRequest(options)
        String repoPath = req.path
        Map status = (Map) cli.lookup(['workspace', 'get-status', repoPath])
        String repoId
        if (status == null) {
            steps.echo("Creating Git folder ${repoPath}")
            Map created = (Map) cli.json(createArgs(req), [:])
            repoId = created.id.toString()
        } else {
            repoId = status.object_id.toString()
            Map existing = (Map) cli.json(['repos', 'get', repoId], [:])
            requireSameRemote(existing, (String) req.url)
            steps.echo("Updating Git folder ${repoPath}")
        }
        cli.run(updateArgs(repoId, req))
        return (Map) cli.json(['repos', 'get', repoId], [:])
    }

    @NonCPS
    static String workspacePath(String action, Object value) {
        return normalize(Options.of('databricksWorkspace.' + action, [path: value], ['path']), 'path')
    }

    @NonCPS
    private static String normalize(Options o, String key) {
        String p = o.required(key)
        if (!p.startsWith('/') || p.contains('\n') || p.contains('\r')) {
            throw o.invalid(key, 'must be an absolute workspace path')
        }
        List<String> segments = p.tokenize('/')
        if (segments.any { it == '.' || it == '..' }) {
            throw o.invalid(key, "must not contain '.' or '..'")
        }
        return '/' + segments.join('/')
    }

    @NonCPS
    static Map<String, Object> importCommand(Map options) {
        Options o = Options.of('databricksWorkspace.importDir', options, ['source', 'target', 'overwrite'])
        String source = o.required('source')
        if (source.startsWith('-')) {
            throw o.invalid('source', "must not start with '-'")
        }
        String target = normalize(o, 'target')
        List<String> args = ['workspace', 'import-dir', source, target]
        if (o.bool('overwrite', true)) {
            args << '--overwrite'
        }
        return [target: target, args: args]
    }

    @NonCPS
    static List<String> deleteArgs(Map options) {
        Options o = Options.of('databricksWorkspace.delete', options, ['path', 'recursive', 'confirm'])
        String p = normalize(o, 'path')
        if (!o.bool('confirm')) {
            throw o.invalid('confirm', 'must be true to delete workspace content')
        }
        List<String> segments = p.tokenize('/')
        if (segments && segments[0].equalsIgnoreCase('Workspace')) {
            segments = segments.drop(1)
        }
        if (segments.size() < 2) {
            throw o.invalid('path', 'is too broad to delete; use at least two levels, e.g. /Shared/app')
        }
        List<String> args = ['workspace', 'delete', p]
        if (o.bool('recursive')) {
            args << '--recursive'
        }
        return args
    }

    @NonCPS
    static Map<String, Object> repoRequest(Map options) {
        Options o = Options.of('databricksWorkspace.syncRepo', options,
            ['url', 'path', 'provider', 'branch', 'tag', 'gitCredentialId'])
        String url = o.matching('url', /https:\/\/[^\s\/]+\/\S+/, 'must be an HTTPS Git URL')
        if (url == null) {
            throw o.invalid('url', 'is required')
        }
        String authority = url.substring(8).tokenize('/')[0]
        if (authority.contains('@') && authority.substring(0, authority.indexOf('@')).contains(':')) {
            throw o.invalid('url', 'must not embed credentials; register a Git credential in Databricks')
        }
        String branch = o.string('branch')
        String tag = o.string('tag')
        if ((branch == null) == (tag == null)) {
            throw o.invalid('branch', "or 'tag' is required (exactly one)")
        }
        String provider = o.string('provider')
        if (provider != null) {
            String match = PROVIDERS.find { it.equalsIgnoreCase(provider) }
            if (match == null) {
                throw o.invalid('provider', 'must be one of ' + PROVIDERS.join(', '))
            }
            provider = match
        }
        Map<String, Object> req = new LinkedHashMap<String, Object>()
        req.put('url', url)
        req.put('path', normalize(o, 'path'))
        req.put('provider', provider)
        req.put('refFlag', branch != null ? '--branch' : '--tag')
        req.put('ref', branch != null ? branch : tag)
        req.put('gitCredentialId', o.id('gitCredentialId', false))
        return req
    }

    @NonCPS
    static List<String> createArgs(Map req) {
        List<String> args = ['repos', 'create', (String) req.url]
        if (req.provider) {
            args << (String) req.provider
        }
        args.addAll(['--path', (String) req.path])
        addCredential(args, req)
        return args
    }

    @NonCPS
    static List<String> updateArgs(String repoId, Map req) {
        List<String> args = ['repos', 'update', repoId, (String) req.refFlag, (String) req.ref]
        addCredential(args, req)
        return args
    }

    @NonCPS
    private static void addCredential(List<String> args, Map req) {
        if (req.gitCredentialId) {
            args.addAll(['--git-credential-id', (String) req.gitCredentialId])
        }
    }

    @NonCPS
    static void requireSameRemote(Map existing, String url) {
        String current = existing.get('url')?.toString()
        if (current == null || canonical(current) != canonical(url)) {
            throw new IllegalStateException(
                "Git folder ${existing.get('path')} points to '${current}', expected '${url}'".toString())
        }
    }

    @NonCPS
    private static String canonical(String url) {
        String u = url.toLowerCase(Locale.ROOT).replaceFirst(/^https:\/\/[^\/@]*@/, 'https://')
        u = u.replaceAll(/\/+$/, '')
        return u.endsWith('.git') ? u.substring(0, u.length() - 4) : u
    }
}
