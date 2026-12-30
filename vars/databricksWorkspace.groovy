import org.company.databricks.Workspace

/** Workspace files and Git folders (formerly Repos). */

void mkdirs(String path) {
    new Workspace(this).mkdirs(path)
}

def list(String path) {
    return new Workspace(this).list(path)
}

void importDir(Map options) {
    new Workspace(this).importDir(options)
}

void delete(Map options) {
    new Workspace(this).delete(options)
}

def getRepo(String path) {
    return new Workspace(this).getRepo(path)
}

def syncRepo(Map options) {
    return new Workspace(this).syncRepo(options)
}
