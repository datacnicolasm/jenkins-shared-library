import org.company.databricks.Bundle

/** Declarative Automation Bundles (formerly Databricks Asset Bundles). */

void validate(Map options) {
    new Bundle(this).validate(options)
}

void plan(Map options) {
    new Bundle(this).plan(options)
}

void deploy(Map options) {
    new Bundle(this).deploy(options)
}

void runJob(Map options) {
    new Bundle(this).runJob(options)
}

def summary(Map options) {
    return new Bundle(this).summary(options)
}

void destroy(Map options) {
    new Bundle(this).destroy(options)
}
