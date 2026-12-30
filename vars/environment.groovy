import org.porvenir.Environment

/** Sets env.environment and env.branch for the current build. */
def call() {
    return Environment.init(this)
}
