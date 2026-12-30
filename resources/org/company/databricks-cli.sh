#!/bin/sh
# Preamble for every Databricks CLI call made by the shared library.
# The library appends one call to a function defined here.
# The shebang stops Jenkins from adding -x; tracing stays off explicitly
# because the environment carries service principal credentials.
set +x
set -eu

fail() {
  echo "ERROR: $1" >&2
  exit "${2:-1}"
}

command -v databricks >/dev/null 2>&1 ||
  fail "Databricks CLI not found in PATH on this Jenkins agent." 127

require_auth() {
  if [ -z "${DATABRICKS_HOST:-}" ] || [ -z "${ARM_CLIENT_ID:-}" ] ||
     [ -z "${ARM_CLIENT_SECRET:-}" ] || [ -z "${ARM_TENANT_ID:-}" ]; then
    fail "Azure credentials are not available. Wrap this call in azureAuth(...) { ... }."
  fi
}

# Runs a command that needs no credentials.
cli_offline() {
  databricks "$@" </dev/null
}

# Runs an authenticated command.
cli() {
  require_auth
  echo "+ databricks $*" >&2
  databricks "$@" </dev/null
}

# Runs an authenticated lookup. Prints nothing and exits 0 only when the
# object does not exist; any other failure is propagated.
cli_lookup() {
  require_auth
  echo "+ databricks $*" >&2
  err_file=$(mktemp)
  trap 'rm -f "$err_file"' EXIT
  status=0
  databricks "$@" </dev/null 2>"$err_file" || status=$?
  if [ "$status" -ne 0 ]; then
    if grep -Eqi "RESOURCE_DOES_NOT_EXIST|path .* does(n.t| not) exist" "$err_file"; then
      exit 0
    fi
  fi
  cat "$err_file" >&2
  exit "$status"
}
