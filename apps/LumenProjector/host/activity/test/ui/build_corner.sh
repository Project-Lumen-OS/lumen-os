#!/bin/bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Builds the TEST APK of the four-corner keystone walk (never shipped): the assembled LumenProjector tree of a model with
# its real CornerActivity, whose vendor transport answers the four keystone calls from test/ui/CornerWalkVendor (the
# FPGA units' KstPoint in 3840x2160 output pixels, in memory) instead of the vendor service, the model check answering
# that model, signed with the public test platform key of apps/sdk. Needs the Android SDK (build-tools 36, platform 34)
# and a JDK 17+.
#   bash apps/LumenProjector/host/activity/test/ui/build_corner.sh OUT [DEVICE]   -> OUT/cornerwalk.apk and
#   OUT/cornerwalk.package (the package of the tree's corner page; corner_ui_test.py takes it)
set -eu
OUT=$1 DEV=${2:-h0063}
G=$(cd "$(dirname "$0")/../../../../../.." && pwd)
S=$(cd "$(dirname "$0")" && pwd)
BT=$ANDROID_SDK/build-tools/36.0.0; AJ=$ANDROID_SDK/platforms/android-34/android.jar
HJ=$G/apps/sdk/framework-full-headers.jar
APP=$OUT/tree; B=$OUT/b
: "${OUT:?}"
rm -rf "$APP" "$B"; mkdir -p "$B/gen" "$B/classes" "$B/dex"
python3 -B "$G/tools/devices/assemble_app.py" --root "$G" --device "$DEV" --app LumenProjector --out "$APP" --quiet
MODEL=$(echo "$DEV" | tr a-z A-Z)
# the corner page of the tree: its folder and package are the walk's
C=$(find "$APP/src" -name CornerActivity.java)
[ "$(echo "$C" | wc -w)" = 1 ] || { echo "build_corner: want one CornerActivity.java, found: $C"; exit 1; }
P=$(dirname "$C")
PKG=$(sed -n 's/^package \([a-z0-9.]*\);$/\1/p' "$C")
[ -n "$PKG" ] || { echo "build_corner: no package line in $C"; exit 1; }
# test APK only: the emulator is this model, the four keystone calls are the walk's vendor (the one class of the tree
# that sends them to the service)
VT=$(grep -l '@Override public Keystone.Grid keystoneGet() throws RemoteException {' "$P"/*.java)
[ "$(echo "$VT" | wc -w)" = 1 ] || { echo "build_corner: want one vendor transport class, found: $VT"; exit 1; }
python3 - "$P/App.java" "$VT" "$MODEL" <<'EOP'
import re
import sys
app, vt, model = sys.argv[1:4]
s = open(app, encoding="utf-8").read()
# the family check of the app (a model of the family named by the unit's properties), found by its body
fam = re.findall(r"\n(    static boolean \w+\(\) \{\n)        return \w+\.of\(SystemProperties\.get\(\"ro\.lumen\.device\"", s)
assert len(fam) == 1, fam
for head, body in ((fam[0], "        if (true) return true;                  // corner walk\n"),
                   ("    static String bootModel() {\n", '        if (true) return "%s";                // corner walk\n' % model)):
    assert head in s, head
    s = s.replace(head, head + body, 1)
open(app, "w", encoding="utf-8").write(s)
g = open(vt, encoding="utf-8").read()
for head, body in (
        ("    @Override public Keystone.Grid keystoneGet() throws RemoteException {\n", "        if (true) return CornerWalkVendor.ONE.get();\n"),
        ("    @Override public boolean keystoneCheck(Keystone.Grid g) throws RemoteException {\n", "        if (true) return CornerWalkVendor.ONE.check(g);\n"),
        ("    @Override public boolean keystoneApply(Keystone.Grid g) throws RemoteException {\n", "        if (true) return CornerWalkVendor.ONE.apply(g);\n"),
        ("    @Override public void keystoneReset() throws RemoteException {\n", "        if (true) { CornerWalkVendor.ONE.reset(); return; }\n"),
        ("    @Override public int keystoneMode() throws RemoteException {\n", "        if (true) return 0;\n")):
    assert g.count(head) == 1, head
    g = g.replace(head, head + body, 1)
open(vt, "w", encoding="utf-8").write(g)
EOP
{ echo "package $PKG;"; cat "$S/CornerWalkVendor.java"; } > "$P/CornerWalkVendor.java"
RTL=""
grep -q 'android:supportsRtl="true"' "$APP/AndroidManifest.xml" && RTL=' android:supportsRtl="true"'
cat > "$B/AndroidManifest.xml" <<EOM
<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="$PKG"
    android:versionCode="9000" android:versionName="corner-walk">
  <uses-sdk android:minSdkVersion="34" android:targetSdkVersion="34" />
  <application android:label="Corner walk" android:hasCode="true"$RTL>
    <activity android:name=".CornerActivity" android:exported="true"
        android:theme="@android:style/Theme.Translucent.NoTitleBar.Fullscreen" />
    <receiver android:name=".CornerWalkVendor\$State" android:exported="true" />
  </application>
</manifest>
EOM
"$BT/aapt2" compile --dir "$APP/res" -o "$B/res.zip"
XP=$(grep -v '^#' "$APP/R_EXTRA_PACKAGES" 2>/dev/null | grep . | tr '\n' ':' | sed 's/:$//')
"$BT/aapt2" link -o "$B/base.apk" -I "$AJ" --manifest "$B/AndroidManifest.xml" -A "$APP/assets" \
  --java "$B/gen" --min-sdk-version 34 --target-sdk-version 34 ${XP:+--extra-packages "$XP"} "$B/res.zip"
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -source 17 -target 17 -implicit:class \
  -cp "$HJ:$AJ" -sourcepath "$APP/src:$B/gen" -d "$B/classes" \
  "$P/CornerActivity.java" "$P/CornerWalkVendor.java" $(find "$B/gen" -name R.java) > "$B/javac.log" 2>&1 \
  || { head -40 "$B/javac.log"; exit 1; }
"$BT/d8" --min-api 34 --lib "$AJ" --output "$B/dex" $(find "$B/classes" -name '*.class')
cp "$B/base.apk" "$B/u.apk"
(cd "$B/dex" && zip -q -0 "$B/u.apk" classes*.dex)
"$BT/zipalign" -f -p 4 "$B/u.apk" "$B/a.apk"
"$BT/apksigner" sign --key "$G/apps/sdk/platform.pk8" --cert "$G/apps/sdk/platform.x509.pem" --out "$OUT/cornerwalk.apk" "$B/a.apk"
echo "$PKG" > "$OUT/cornerwalk.package"
ls -la "$OUT/cornerwalk.apk"
