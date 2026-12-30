package org.porvenir

import spock.lang.Unroll

class HelpersSpec extends PipelineSpec {

    @Unroll
    def "branch #branch maps to #expected"() {
        expect:
        Environment.resolve(Config.parse(new File('resources/pipeline.json').text).environments, branch) == expected

        where:
        branch    | expected
        'develop' | 'develop'
        'release' | 'release'
        'main'    | 'main'
    }

    def "prefix rules match and unknown branches fail"() {
        given:
        Map rules = [release: [branches: ['release/*']]]

        expect:
        Environment.resolve(rules, 'release/1.0') == 'release'

        when:
        env(BRANCH_NAME: 'feature/x')
        run('environment()')

        then:
        thrown(IllegalArgumentException)
    }

    @Unroll
    def "reads '#expected' from '#line'"() {
        expect:
        PullRequestValues.find("Intro\r\n${line}\r\nOTHER=1", 'KEY') == expected

        where:
        line                  | expected
        'KEY=value'           | 'value'
        'KEY: ["a","b"]'      | '["a","b"]'
        '- KEY = {"a":"b"}'   | '{"a":"b"}'
        '`KEY`: `true`'       | 'true'
        '**KEY:** 5'          | '5'
        '**KEY**: 5'          | '5'
        'KEY_LONG=1'          | ''
        'KEY='                | ''
        'nothing here'        | ''
    }

    def "getValuesFromPR falls back to the next configured variable"() {
        given:
        env(ghprbPullRequestLongDescription: 'KEY=from-plugin')

        expect:
        run("getValuesFromPR('KEY')") == 'from-plugin'
        run("getValuesFromPR('MISSING')") == ''
    }

    def "the documented examples work"() {
        given:
        String body = new File('docs/examples/pull-request-body.md').text
        List keys = (body =~ /(?m)^([A-Z_]+)=/).collect { it[1] }
        jenkins.helper.registerAllowedMethod('node', [String, Closure]) { String n, Closure c -> c() }
        jenkins.helper.registerAllowedMethod('stage', [String, Closure]) { String n, Closure c -> c() }
        jenkins.helper.registerAllowedMethod('checkout', [Object]) { Object s -> null }
        jenkins.binding.setVariable('scm', [scm: true])
        env(BRANCH_NAME: 'develop', PR_BODY: body)

        when:
        run(new File('docs/examples/Jenkinsfile').readLines().drop(1).join('\n'))

        then:
        trace.count { it.startsWith('secret ') } == 2
        keys && keys.every { PullRequestValues.find(body, it) && KnownIssues.original().contains("getValuesFromPR('${it}')") }
        new File('docs/examples/Jenkinsfile.yaml').text.contains('FOLDER_DESTINATION_PROJECT: /Live/')
    }

    def "log writes messages and only aborts when asked"() {
        when:
        run("log.info('a'); log.warn('b'); log.error('c', false)")

        then:
        logs == ['[INFO] a', '[WARN] b', '[ERROR] c']

        when:
        run("log.error('d')")

        then:
        thrown(IllegalStateException)
    }

    def "WithSecretEnv finds the pipeline through nested closures"() {
        when:
        def result = run('''
            def util = new org.porvenir.pipelineUtility()
            container('x') { util.WithSecretEnv([[var: 'TOKEN', password: 'abc.def']]) { TOKEN } }
        ''')

        then:
        result == 'abc.def'
        masked == [[var: 'TOKEN', password: 'abc.def']]
    }

    @Unroll
    def "WithSecretEnv rejects #name with an invalid value"() {
        when:
        new pipelineUtility().toEnv([[var: name, password: value]])

        then:
        def e = thrown(IllegalArgumentException)
        !value || value == 'null' || name == 'A B' || !e.message.contains(value)

        where:
        name  | value
        'A B' | 'x'
        'A'   | ''
        'A'   | 'null'
        'A'   | 'x"; id; "'
        'A'   | '$(id)'
        'A'   | 'x\ny'
    }
}
