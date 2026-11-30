#!/usr/bin/env bash
#
# Builds every example located in the 'examples' folder.
#
# An example is any direct sub-folder of 'examples' that contains a 'gradlew' wrapper, so adding a
# new example does not require any change to this script. All examples are built even if some of
# them fail, and the script exits with a non-zero status if at least one build failed.
#
# Usage: .ci/build-examples.sh [gradle args...]   (default: build)

set -uo pipefail

root_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "${root_dir}/examples" || exit 1

if [[ $# -eq 0 ]]; then
  set -- build
fi

built=()
failed=()

for dir in */; do
  example="${dir%/}"
  if [[ ! -x "${example}/gradlew" ]]; then
    echo "::notice::Skipping 'examples/${example}': no gradle wrapper found"
    continue
  fi

  echo "::group::Building examples/${example}"
  if (cd "${example}" && ./gradlew "$@"); then
    built+=("${example}")
  else
    failed+=("${example}")
  fi
  echo "::endgroup::"
done

echo "Built successfully (${#built[@]}): ${built[*]:-none}"

if [[ ${#failed[@]} -gt 0 ]]; then
  echo "::error::Build failed for ${#failed[@]} example(s): ${failed[*]}"
  exit 1
fi

if [[ ${#built[@]} -eq 0 ]]; then
  echo "::error::No example found to build"
  exit 1
fi
