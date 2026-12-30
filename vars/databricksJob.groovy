import org.company.databricks.Jobs

/** Lakeflow Jobs that already exist in the workspace. */

def runNow(Map options) {
    return new Jobs(this).runNow(options)
}

def findId(String name) {
    return new Jobs(this).findId(name)
}

def getRun(Object runId) {
    return new Jobs(this).getRun(runId)
}

void cancelRun(Object runId) {
    new Jobs(this).cancelRun(runId)
}
