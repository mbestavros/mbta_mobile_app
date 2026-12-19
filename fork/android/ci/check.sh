#!/usr/bin/env bash
# The fork's code check: format, feature tests and lint. The check, release and canary workflows
# all run this, so they check the same things. Run it locally the same way:
#   fork/android/ci/check.sh
# Extra arguments go to Gradle (for example --quiet --console=plain).
#
# Fork sources are added to the main source set, so linting one variant covers them. Lint also
# reports upstream code; on the canary, that is an early warning, not a fork bug.
set -euo pipefail

cd "$(dirname "$0")/../../.."

./gradlew --init-script fork/android/fork.init.gradle "$@" \
  :spotlessForkKotlinCheck \
  :androidApp:testProdDebugUnitTest --tests '*liveUpdate*' --tests '*forkSettings*' \
  :androidApp:lintProdDebug
