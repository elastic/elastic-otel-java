#!/usr/bin/env bash
#
# Runs the upstream WebLogic JMX metrics tests locally, using the upstream
# opentelemetry-java-instrumentation sources checked out at the same version as the upstream agent
# that this repository depends on (opentelemetryJavaagentAlpha in gradle/libs.versions.toml).
#
# The Oracle WebLogic images (container-registry.oracle.com/middleware/weblogic) require a login and
# license acceptance, so they are NOT pulled by this script: they must already be available locally
# with the tags used by the upstream WeblogicTest.
#
# Usage: testing/weblogic-test.sh [upstream-checkout-dir]
#   default checkout dir: <repo>/build/upstream-weblogic (reused and updated if already present)
#
# Requires: git, docker and a JDK 25 (the upstream build requirement).

set -euo pipefail

repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
upstream_dir="${1:-${repo_root}/build/upstream-weblogic}"
upstream_repo="https://github.com/open-telemetry/opentelemetry-java-instrumentation.git"

# '2.34.0-alpha' -> upstream tag 'v2.34.0'
version=$(sed -n 's/^opentelemetryJavaagentAlpha = "\(.*\)-alpha"$/\1/p' "${repo_root}/gradle/libs.versions.toml")
if [ -z "${version}" ]; then
  echo "unable to read opentelemetryJavaagentAlpha from gradle/libs.versions.toml" >&2
  exit 1
fi
ref="v${version}"

# TODO: temporarily test against upstream 'main' instead of the version parsed above,
# remove this override once the weblogic tests are part of an upstream release
ref="main"

echo "Using upstream ref '${ref}' in ${upstream_dir}"

if [ ! -d "${upstream_dir}/.git" ]; then
  git clone --depth 1 --branch "${ref}" "${upstream_repo}" "${upstream_dir}"
else
  git -C "${upstream_dir}" fetch --depth 1 origin "${ref}"
  git -C "${upstream_dir}" checkout --force FETCH_HEAD
fi

cd "${upstream_dir}"
./gradlew :instrumentation:jmx-metrics:library:testWeblogic -Dio.opentelemetry.jmx.weblogic.enabled=true
