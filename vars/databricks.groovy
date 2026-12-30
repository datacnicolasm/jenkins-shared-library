import org.company.core.DatabricksCli
import org.company.databricks.Workspace

/** General Databricks CLI entry points. */

/** Returns the installed CLI version; fails if it is missing or too old. */
def version() {
    return new DatabricksCli(this).checkVersion()
}

/** Returns the identity the CLI is authenticated as. */
def currentUser() {
    return new Workspace(this).currentUser()
}

/** Runs any CLI command, e.g. databricks.cli(['clusters', 'list']). */
void cli(List args) {
    new DatabricksCli(this).raw(args, false)
}

/** Runs any CLI command and returns its standard output. */
def cliOutput(List args) {
    return new DatabricksCli(this).raw(args, true)
}
