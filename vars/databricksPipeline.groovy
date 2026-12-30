import org.company.pipeline.DatabricksPipeline

/** Complete CI/CD pipeline for a Databricks bundle. */
void call(Map config) {
    new DatabricksPipeline(this).start(config)
}
