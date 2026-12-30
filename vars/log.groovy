// Generic logging for pipelines: log.info('...'), log.error('...').

def info(message) {
    echo "[INFO] ${message}"
}

def warn(message) {
    echo "[WARN] ${message}"
}

/** Logs an error. By default it also stops the build; pass false to continue. */
def error(message, abort = true) {
    if (abort) {
        // 'steps' reaches the Jenkins 'error' step instead of this same method.
        steps.error("[ERROR] ${message}".toString())
    } else {
        echo "[ERROR] ${message}"
    }
}
