# Example Jenkins agent image with a pinned Databricks CLI.
# Build: docker build -t jenkins-databricks-agent -f resources/org/company/Dockerfile .
FROM jenkins/inbound-agent:latest-jdk21

ARG DATABRICKS_CLI_VERSION=1.34.0
ARG DATABRICKS_CLI_ARCH=amd64

USER root
RUN apt-get update \
 && apt-get install -y --no-install-recommends ca-certificates curl unzip \
 && rm -rf /var/lib/apt/lists/* \
 && cd /tmp \
 && base="https://github.com/databricks/cli/releases/download/v${DATABRICKS_CLI_VERSION}" \
 && zip="databricks_cli_${DATABRICKS_CLI_VERSION}_linux_${DATABRICKS_CLI_ARCH}.zip" \
 && curl -fsSLO "${base}/${zip}" \
 && curl -fsSLO "${base}/databricks_cli_${DATABRICKS_CLI_VERSION}_SHA256SUMS" \
 && grep " ${zip}\$" "databricks_cli_${DATABRICKS_CLI_VERSION}_SHA256SUMS" | sha256sum -c - \
 && unzip -o "${zip}" databricks -d /usr/local/bin \
 && chmod 0755 /usr/local/bin/databricks \
 && rm -f "${zip}" "databricks_cli_${DATABRICKS_CLI_VERSION}_SHA256SUMS"
USER jenkins
