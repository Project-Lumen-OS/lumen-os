#!/bin/bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Builds the TEST APK of the lens memory walk (never shipped): the assembled LumenProjector tree of a model with its real
# LensMemoryActivity over test/ui/LensWalkVendor (the stock v1.3.38 vendor texts in memory) in place of Gmpf, the
# model check answering that model, signed with the public test platform key of apps/sdk. Needs the Android SDK
# (build-tools 36, platform 34) and a JDK 17+ (. ~/lumen-tools/env.sh on llm).
#   bash apps/LumenProjector/host/activity/test/ui/build_lens.sh OUT [DEVICE]   -> OUT/lenswalk.apk
set -eu
OUT=$1 DEV=${2:-h0063}
G=$(cd "$(dirname "$0")/../../../../../.." && pwd)
S=$(cd "$(dirname "$0")" && pwd)
BT=$ANDROID_SDK/build-tools/36.0.0; AJ=$ANDROID_SDK/platforms/android-34/android.jar
HJ=$G/apps/sdk/framework-full-headers.jar
APP=$OUT/tree; B=$OUT/b; P=$APP/src/org/lumen/x50/projector
: "${OUT:?}"
rm -rf "$APP" "$B"; mkdir -p "$B/gen" "$B/classes" "$B/dex"
python3 -B "$G/tools/devices/assemble_app.py" --root "$G" --device "$DEV" --app LumenProjector --out "$APP" --quiet
MODEL=$(echo "$DEV" | tr a-z A-Z)
# test APK only: the emulator is this model, the page's vendor is the walk's
python3 - "$P/App.java" "$P/LensMemoryActivity.java" "$MODEL" <<'EOP'
import sys
app, act, model = sys.argv[1:4]
s = open(app, encoding="utf-8").read()
for head, body in (("    static boolean isX50() {\n", "        if (true) return true;                  // lens walk\n"),
                   ("    static String bootModel() {\n", '        if (true) return "%s";                // lens walk\n' % model)):
    assert head in s, head
    s = s.replace(head, head + body, 1)
open(app, "w", encoding="utf-8").write(s)
a = open(act, encoding="utf-8").read()
mem = "LensMemory.withCopies(new Gmpf(), store(c))"
assert mem in a
open(act, "w", encoding="utf-8").write(a.replace(mem, "new LensMemory(LensWalkVendor.ONE)"))
EOP
cp "$S/LensWalkVendor.java" "$P/"
RTL=""
grep -q 'android:supportsRtl="true"' "$APP/AndroidManifest.xml" && RTL=' android:supportsRtl="true"'
cat > "$B/AndroidManifest.xml" <<EOM
<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="org.lumen.x50.projector"
    android:versionCode="9000" android:versionName="lens-walk">
  <uses-sdk android:minSdkVersion="34" android:targetSdkVersion="34" />
  <application android:label="X50 lens walk" android:hasCode="true"$RTL>
    <activity android:name=".LensMemoryActivity" android:exported="true"
        android:theme="@android:style/Theme.Translucent.NoTitleBar.Fullscreen" />
    <receiver android:name=".LensWalkVendor\$Preset" android:exported="true" />
  </application>
</manifest>
EOM
"$BT/aapt2" compile --dir "$APP/res" -o "$B/res.zip"
XP=$(grep -v '^#' "$APP/R_EXTRA_PACKAGES" 2>/dev/null | grep . | tr '\n' ':' | sed 's/:$//')
"$BT/aapt2" link -o "$B/base.apk" -I "$AJ" --manifest "$B/AndroidManifest.xml" -A "$APP/assets" \
  --java "$B/gen" --min-sdk-version 34 --target-sdk-version 34 ${XP:+--extra-packages "$XP"} "$B/res.zip"
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -source 17 -target 17 -implicit:class \
  -cp "$HJ:$AJ" -sourcepath "$APP/src:$B/gen" -d "$B/classes" \
  "$P/LensMemoryActivity.java" "$P/LensWalkVendor.java" $(find "$B/gen" -name R.java) > "$B/javac.log" 2>&1 \
  || { head -40 "$B/javac.log"; exit 1; }
"$BT/d8" --min-api 34 --lib "$AJ" --output "$B/dex" $(find "$B/classes" -name '*.class')
cp "$B/base.apk" "$B/u.apk"
(cd "$B/dex" && zip -q -0 "$B/u.apk" classes*.dex)
"$BT/zipalign" -f -p 4 "$B/u.apk" "$B/a.apk"
"$BT/apksigner" sign --key "$G/apps/sdk/platform.pk8" --cert "$G/apps/sdk/platform.x509.pem" --out "$OUT/lenswalk.apk" "$B/a.apk"
ls -la "$OUT/lenswalk.apk"
