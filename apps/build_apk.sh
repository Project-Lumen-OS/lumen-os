#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# build_apk.sh APP_DIR [OUT_APK]: the APK step of the build, for the scripts that still call it (tools/release/gate.py,
# tools/release/z9x_gate.sh, the test suites). The step itself is Kotlin: build-logic/src/main/kotlin/org/lumen/gradle/
# ApkBuilder.kt describes APP_DIR, the tool calls (aapt2, javac, d8, zip, zipalign, apksigner) and the settings
# (ANDROID_SDK, BUILD_TOOLS, JAVA_HOME, KEY_PK8, KEY_PEM, BUILD_DIR, VERSION_CODE, VERSION_NAME, MIN_SDK, TARGET_SDK,
# TMDB_KEY_FILE). People build with ./gradlew apk, apks or :apps:<Folder>:assemble, which call it in-process.
# This launcher runs it on the JDK of JAVA_HOME (on the Mac: java_home -v 21, else 17, else java on PATH); when a
# build-logic source is newer than its classpath file it first runs ./gradlew :build-logic:apkBuilder (one at a time).
set -eu
H=$(cd "$(dirname "$0")" && pwd)
G=$(cd "$H/.." && pwd)
CP=$G/build/gradle/build-logic/apk-builder.classpath
stale() {
  [ ! -f "$CP" ] || [ -n "$(find "$G/build-logic/src" "$G/build-logic/build.gradle.kts" "$G/build-logic/settings.gradle.kts" \
    "$G/gradle/libs.versions.toml" -newer "$CP" -print 2>/dev/null | head -n 1)" ]
}
if stale; then
  [ -f "$G/build-logic/build.gradle.kts" ] || { echo "build_apk: no build-logic in $G (the APK step lives there)" >&2; exit 1; }
  L=$CP.lock
  mkdir -p "$(dirname "$CP")"
  n=0
  until mkdir "$L" 2>/dev/null; do
    n=$((n + 1))
    [ $n -lt 900 ] || { echo "build_apk: $L is held for 15 minutes (a killed build? remove it)" >&2; exit 1; }
    sleep 1
  done
  trap 'rmdir "$L" 2>/dev/null || true' EXIT
  if stale; then
    (cd "$G" && ./gradlew -q --console=plain :build-logic:apkBuilder) >&2 || { echo "build_apk: ./gradlew :build-logic:apkBuilder failed" >&2; exit 1; }
  fi
  rmdir "$L" 2>/dev/null || true
  trap - EXIT
fi
J=${JAVA_HOME:-}
if [ -z "$J" ] && [ -x /usr/libexec/java_home ]; then
  J=$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17 2>/dev/null || true)
fi
JAVA=java
[ -n "$J" ] && [ -x "$J/bin/java" ] && JAVA=$J/bin/java
exec "$JAVA" -Dlumen.apps="$H" -cp "$(cat "$CP")" org.lumen.gradle.BuildApk "$@"
