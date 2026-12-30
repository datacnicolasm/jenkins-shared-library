package org.company.pipeline

import org.company.auth.AzureAuth
import org.company.core.DatabricksCli
import org.company.databricks.Bundle

/**
 * Reusable flow: checkout, optional tests, validate, plan, approve, deploy
 * and run jobs for every environment mapped to the current branch.
 */
class DatabricksPipeline implements Serializable {

    private static final long serialVersionUID = 1L

    Object steps
    AzureAuth azureAuth
    DatabricksCli cli
    Bundle bundle

    DatabricksPipeline(Object steps) {
        this.steps = steps
        this.azureAuth = new AzureAuth(steps)
        this.cli = new DatabricksCli(steps)
        this.bundle = new Bundle(steps)
    }

    void start(Map options) {
        // Fail on invalid input before allocating an agent.
        Map initial = PipelineConfig.resolve(options, null, false)
        steps.node(initial.agent) {
            steps.timeout(time: initial.timeoutMinutes, unit: 'MINUTES') {
                try {
                    execute(options)
                } finally {
                    steps.deleteDir()
                }
            }
        }
    }

    void execute(Map options) {
        Object scmVars = null
        steps.stage('Checkout') {
            scmVars = steps.checkout(steps.scm)
            String version = cli.checkVersion()
            steps.echo("Using Databricks CLI ${version}")
        }

        String branch = PipelineConfig.branchName(steps.env.BRANCH_NAME, steps.env.GIT_BRANCH, scmVars)
        Map config = PipelineConfig.resolve(options, branch, steps.env.CHANGE_ID ? true : false)

        if (config.testCommand) {
            steps.stage('Test') {
                steps.sh(script: config.testCommand, label: 'Project tests')
            }
        }

        List deployments = config.deployments
        if (deployments.isEmpty()) {
            Map env = config.validation
            steps.echo("No deployment for branch '${branch}'; validating target '${env.target}' only")
            steps.stage("Validate ${env.target}") {
                azureAuth.authenticate(env.auth) { bundle.validate(env.validate) }
            }
            return
        }

        for (int i = 0; i < deployments.size(); i++) {
            promote((Map) deployments[i], (boolean) config.plan)
        }
    }

    void promote(Map env, boolean plan) {
        steps.stage("Validate ${env.target}") {
            azureAuth.authenticate(env.auth) {
                bundle.validate(env.validate)
                if (plan) {
                    bundle.plan(env.plan)
                }
            }
        }

        if (env.approval) {
            // Approval waits outside the credentials scope.
            steps.stage("Approve ${env.target}") {
                Map input = [message: "Deploy to '${env.target}'?".toString(), ok: 'Deploy']
                if (env.approvers) {
                    input.submitter = env.approvers
                }
                steps.timeout(time: env.approvalTimeoutMinutes, unit: 'MINUTES') {
                    steps.input(input)
                }
            }
        }

        steps.stage("Deploy ${env.target}") {
            azureAuth.authenticate(env.auth) { bundle.deploy(env.deploy) }
        }

        List runs = env.runs
        if (!runs.isEmpty()) {
            steps.stage("Run jobs ${env.target}") {
                azureAuth.authenticate(env.auth) {
                    for (int i = 0; i < runs.size(); i++) {
                        bundle.runJob((Map) runs[i])
                    }
                }
            }
        }
    }
}
