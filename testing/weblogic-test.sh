#!/usr/bin/env bash
#
# Runs the WebLogic tests locally:
# - the WebLogic smoke test of this repository (T3 instrumentation, all tested WebLogic versions)
# - the upstream WebLogic JMX metrics tests, using the upstream opentelemetry-java-instrumentation
#   sources checked out at the same version as the upstream agent that this repository depends on
#   (opentelemetryJavaagentAlpha in gradle/libs.versions.toml).
#
# The Oracle WebLogic images (container-registry.oracle.com/middleware/weblogic) require a login and
# license acceptance, so they are NOT pulled by this script: they must already be available locally
# with the tags used by the tests. Both parts are run with their 'enabled' system property, hence
# they FAIL instead of being skipped when an image is not available locally.
#
# Both parts are always run, the exit code is non-zero if any of them fails.
#
# Usage: testing/weblogic-test.sh [--smoke-only | --jmx-only] [upstream-checkout-dir]
#   default checkout dir: <repo>/build/upstream-weblogic (reused and updated if already present)
#
# Requires: git, docker and a JDK 25 (the upstream build requirement).

set -euo pipefail

run_smoke=true
run_jmx=true
case "${1:-}" in
  --smoke-only) run_jmx=false; shift ;;
  --jmx-only) run_smoke=false; shift ;;
esac

repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
upstream_dir="${1:-${repo_root}/build/upstream-weblogic}"
upstream_repo="https://github.com/open-telemetry/opentelemetry-java-instrumentation.git"

failed=()

run_smoke_tests() {
  cd "${repo_root}"
  # 'enabled' makes the test fail, instead of being skipped, when a WebLogic image is not available
  ./gradlew :smoke-tests:test --rerun \
    --tests 'com.example.javaagent.smoketest.WeblogicSmokeTest' \
    -Dio.opentelemetry.smoketest.weblogic.enabled=true
}

run_jmx_tests() {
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

  (
    cd "${upstream_dir}"
    ./gradlew :instrumentation:jmx-metrics:library:testWeblogic -Dio.opentelemetry.jmx.weblogic.enabled=true
  )
}

# Runs a function in a subshell and records its failure. The function must not be on the left of
# '||' or in an 'if' condition, which would disable 'set -e' in its body and let a failed setup step
# go unnoticed: it is started in the background, only 'wait' is tested.
run_part() {
  local name="$1"
  shift
  "$@" &
  wait $! || failed+=("${name}")
}

if ${run_smoke}; then
  echo "=== WebLogic smoke tests"
  run_part "smoke tests" run_smoke_tests
fi
if ${run_jmx}; then
  echo "=== upstream WebLogic JMX metrics tests"
  run_part "JMX metrics tests" run_jmx_tests
fi

if [ ${#failed[@]} -gt 0 ]; then
  echo "FAILED: ${failed[*]}" >&2
  exit 1
fi
echo "all WebLogic tests passed"
