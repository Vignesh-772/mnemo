#!/bin/bash
# Builds the Android release bundle for the Play Console and checks who signed it.
#   tools/android_release.sh <versionCode>
#
# Order: usage gate, unit tests + lint + bundleRelease, then the signer check. Prints the AAB path, its
# versionCode and the signer's SHA-1, and exits non-zero if the signer is not the Play upload key.
#   gate exit 20  -> abort before building anything
#   gate exit 10  -> a release is the end of a milestone, so it may finish; the warning is printed
set -uo pipefail

REPO="$(cd "$(dirname "$0")/.." && pwd)"
VERSION_CODE="${1:-}"
# The Play upload key (STATUS.md, M3). A bundle signed by anything else is rejected by Play.
EXPECTED_SHA1="81:39:1D:36:CA:25:F5:E1:60:35:B0:53:49:63:0D:2A:8A:82:80:15"

if ! [[ "$VERSION_CODE" =~ ^[0-9]+$ ]] || [ "$VERSION_CODE" -lt 1 ]; then
  echo "usage: tools/android_release.sh <versionCode>   (a positive integer, higher than the last upload)" >&2
  exit 2
fi

"$REPO/tools/usage_gate.sh"
case $? in
  0) ;;
  10) echo "release: usage gate says finish-only; a release build is allowed to complete" ;;
  *) echo "release: usage gate says stop, not building" >&2; exit 20 ;;
esac

# Gradle needs JDK 17 for AGP 9; Android Studio's JBR works too if this path is missing.
if [ -z "${JAVA_HOME:-}" ]; then
  for jdk in /Library/Java/JavaVirtualMachines/jdk-17.jdk/Contents/Home "/Applications/Android Studio.app/Contents/jbr/Contents/Home"; do
    [ -d "$jdk" ] && export JAVA_HOME="$jdk" && break
  done
fi
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Library/Android/sdk}"

LOG="$REPO/android/app/build/android_release.log"
mkdir -p "$(dirname "$LOG")"
echo "release: testing and bundling versionCode $VERSION_CODE (log: $LOG)"
if ! (cd "$REPO/android" && ./gradlew :app:testDebugUnitTest :app:lintDebug :app:bundleRelease -PversionCode="$VERSION_CODE") >"$LOG" 2>&1; then
  echo "release: BUILD FAILED, last lines of the log:" >&2
  grep -E "^e: |FAILED|What went wrong|Lint found|tests completed|error:" "$LOG" | head -20 >&2
  tail -20 "$LOG" >&2
  exit 1
fi

AAB="$REPO/android/app/build/outputs/bundle/release/app-release.aab"
if [ ! -f "$AAB" ]; then
  echo "release: build reported success but $AAB is missing" >&2
  exit 1
fi

# Unit-test totals, from the JUnit XML Gradle just wrote.
TESTS=$(cat "$REPO"/android/app/build/test-results/testDebugUnitTest/*.xml 2>/dev/null |
  grep -o '<testsuite [^>]*' | sed -E 's/.*tests="([0-9]+)".*failures="([0-9]+)".*errors="([0-9]+)".*/\1 \2 \3/' |
  awk '{t+=$1; f+=$2+$3} END {printf "%d tests, %d failures", t, f}')

# keytool reads the v1 signature that bundletool puts on the bundle.
SIGNER=$(keytool -printcert -jarfile "$AAB" 2>/dev/null | awk '/SHA1:/ {print $2; exit}')

echo "release: AAB         $AAB ($(du -h "$AAB" | cut -f1))"
echo "release: versionCode $VERSION_CODE"
echo "release: tests       $TESTS"
echo "release: signer SHA1 ${SIGNER:-unknown}"

if [ "$SIGNER" != "$EXPECTED_SHA1" ]; then
  echo "release: SIGNER MISMATCH, expected $EXPECTED_SHA1; do not upload this bundle" >&2
  exit 1
fi
echo "release: signer matches the Play upload key"
