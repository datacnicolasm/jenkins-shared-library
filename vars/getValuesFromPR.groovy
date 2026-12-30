import org.porvenir.PullRequestValues

/** Returns a value from the pull request body, or '' when it is absent. */
def call(String key) {
    return PullRequestValues.get(this, key)
}
