#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Host checks of the shared statistics client (apps/core/lumen-stats): the protocol (Ping: body, rules, channel,
# version code, update fields), the model from the device registry (Models is the registry's, Device.model) and the
# release an image without an updater reports (Device.release), the wiring of every host (the updaters' Stats
# adapter, the projector apps of the Play 6 and the X50 family). sh apps/core/lumen-stats/test/run.sh
set -eu
HERE=$(cd "$(dirname "$0")/.." && pwd)
G=$(cd "$HERE/../../.." && pwd)
JAVA_HOME=${JAVA_HOME:-$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17)}
OUT=$(mktemp -d)
trap 'rm -rf "$OUT"' EXIT
python3 -B "$G/tools/stats/gen_models.py" --check
AJ=${ANDROID_SDK:-$HOME/Library/Android/sdk}/platforms/android-34/android.jar
HJ=${HEADERS_JAR:-$G/apps/sdk/framework-full-headers.jar}
S=$HERE/src/org/lumen/stats
# the unit (lumen-privacy UnitId over Scrypt): plain Java, compiled with the client
PV=$G/apps/core/lumen-privacy/src/org/lumen/privacy
# the real senders the consent tests drive (StatsClient, lumen-report's ReportSender with its queue and upload)
R=$G/apps/core/lumen-report/src/org/lumen/report
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT" -cp "$HJ:$AJ" \
  "$HERE"/test/stubs/android/content/*.java "$HERE"/test/stubs/android/content/pm/*.java "$HERE/test/stubs/android/provider/Settings.java" \
  "$PV/StatisticsConsent.java" "$PV/OlderImage.java" "$HERE/test/stubs/android/os/SystemProperties.java" "$HERE/test/stubs/android/os/SystemClock.java" "$S/Ping.java" "$S/Post.java" "$S/Models.java" "$S/Release.java" "$S/Device.java" \
  "$PV/UnitId.java" "$PV/Scrypt.java" "$PV/Choice.java" "$PV/LumenServers.java" "$HERE/test/org/lumen/stats/PingTest.java" "$HERE/test/org/lumen/stats/ConsentOrderTest.java" \
  "$HERE/test/org/lumen/stats/ConsentRaceTest.java" "$HERE/test/org/lumen/stats/ConsentVisibilityTest.java" \
  "$HERE/test/stubs/android/os/Process.java" "$HERE/test/stubs/android/util/Log.java" "$S/StatsClient.java" "$S/StatsState.java" \
  "$PV/NoContact.java" "$PV/OneConnection.java" "$R/ReportSender.java" "$R/ReportPrefs.java" "$R/ReportConfig.java" \
  "$R/ReportUploader.java" "$R/PartUpload.java" "$R/ReportQueue.java" "$R/ReportKind.java" "$R/ReportFailure.java" "$R/ReportUrl.java" "$R/CanceledException.java" \
  "$HERE/test/org/lumen/report/ReportProbe.java" "$HERE/test/org/lumen/stats/RealSenders.java"
# the apps' own files (the report queue) under OUT
mkdir -p "$OUT/tmp"
J="-Djava.io.tmpdir=$OUT/tmp"
# the stub first: android.jar's SystemProperties is hidden and throws
"$JAVA_HOME/bin/java" $J -cp "$OUT:$AJ" org.lumen.stats.PingTest "$G"
# every start order of the installed apps x every old opt-out source: nothing is sent before every old opt-out is imported;
# the real senders against a counting transport: nothing goes out unless every fact of the consent holds
"$JAVA_HOME/bin/java" $J -cp "$OUT:$AJ" org.lumen.stats.ConsentOrderTest
# two apps finish the migration while the user chooses (a fixed interleaving): the user's choice stands
"$JAVA_HOME/bin/java" $J -cp "$OUT:$AJ" org.lumen.stats.ConsentRaceTest
# the apps of every image that take part in the statistics (a module of their recipe says consent=statistics) against the manifests: the
# updater and each listed app find each other
python3 -B "$HERE/test/consent_apps.py" "$G" > "$OUT/stats_apps.tsv"
"$JAVA_HOME/bin/java" $J -cp "$OUT:$AJ" org.lumen.stats.ConsentVisibilityTest "$G" "$OUT/stats_apps.tsv"
