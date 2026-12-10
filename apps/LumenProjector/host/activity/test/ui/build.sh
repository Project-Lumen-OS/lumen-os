#!/bin/bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Builds the TEST APK of the quick menu key walks (never shipped): the assembled LumenProjector tree of a model with
# test/ui/MenuWalkActivity (eye protection, the picture mode list with Dolby Vision) and test/ui/OverlayWalkActivity
# (developer overlays under the quick menu, with the key filter service) as its only activities besides the menu's
# PanelActivity, signed with the public test platform key of apps/sdk. Needs the Android SDK (build-tools 36,
# platform 34) and a JDK 17+ (. ~/lumen-tools/env.sh on llm).
#   bash apps/LumenProjector/host/activity/test/ui/build.sh OUT [DEVICE]   -> OUT/x50walk.apk
set -eu
OUT=$1 DEV=${2:-g0111}
G=$(cd "$(dirname "$0")/../../../../../.." && pwd)
S=$(cd "$(dirname "$0")" && pwd)
BT=$ANDROID_SDK/build-tools/36.0.0; AJ=$ANDROID_SDK/platforms/android-34/android.jar
HJ=$G/apps/sdk/framework-full-headers.jar
APP=$OUT/tree; B=$OUT/b
rm -rf "$APP" "$B"; mkdir -p "$B/gen" "$B/classes" "$B/dex" "$B/src/org/lumen/x50/projector"
python3 -B "$G/tools/devices/assemble_app.py" --root "$G" --device "$DEV" --app LumenProjector --out "$APP" --quiet
cat > "$B/AndroidManifest.xml" <<EOM
<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="org.lumen.x50.projector"
    android:versionCode="9000" android:versionName="menu-walk">
  <uses-sdk android:minSdkVersion="34" android:targetSdkVersion="34" />
  <uses-permission android:name="android.permission.SYSTEM_ALERT_WINDOW" />
  <uses-permission android:name="android.permission.WRITE_SECURE_SETTINGS" />
  <application android:label="X50 menu walk" android:hasCode="true">
    <activity android:name=".MenuWalkActivity" android:exported="true"
        android:theme="@android:style/Theme.DeviceDefault.NoActionBar.Fullscreen" />
    <activity android:name=".OverlayWalkActivity" android:exported="true" android:launchMode="singleTask"
        android:theme="@android:style/Theme.DeviceDefault.NoActionBar.Fullscreen" />
    <service android:name="org.lumen.remote.keys.KeyFilterService" android:exported="true"
        android:permission="android.permission.BIND_ACCESSIBILITY_SERVICE">
      <intent-filter><action android:name="android.accessibilityservice.AccessibilityService" /></intent-filter>
      <meta-data android:name="android.accessibilityservice" android:resource="@xml/lumen_remote_key_filter" />
    </service>
    <activity android:name="org.lumen.projector.ui.PanelActivity" android:exported="false" android:noHistory="true"
        android:theme="@android:style/Theme.Translucent.NoTitleBar.Fullscreen" />
  </application>
</manifest>
EOM
cp "$S/MenuWalkActivity.java" "$S/OverlayWalkActivity.java" "$B/src/org/lumen/x50/projector/"
"$BT/aapt2" compile --dir "$APP/res" -o "$B/res.zip"
XP=$(grep -v '^#' "$APP/R_EXTRA_PACKAGES" 2>/dev/null | grep . | tr '\n' ':' | sed 's/:$//')
"$BT/aapt2" link -o "$B/base.apk" -I "$AJ" --manifest "$B/AndroidManifest.xml" -A "$APP/assets" \
  --java "$B/gen" --min-sdk-version 34 --target-sdk-version 34 ${XP:+--extra-packages "$XP"} "$B/res.zip"
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -source 17 -target 17 -implicit:class \
  -cp "$HJ:$AJ" -sourcepath "$APP/src:$B/src:$B/gen" -d "$B/classes" \
  "$B/src/org/lumen/x50/projector/MenuWalkActivity.java" "$B/src/org/lumen/x50/projector/OverlayWalkActivity.java" \
  "$APP/src/org/lumen/remote/keys/KeyFilterService.java" $(find "$B/gen" -name R.java) > "$B/javac.log" 2>&1 \
  || { head -40 "$B/javac.log"; exit 1; }
"$BT/d8" --min-api 34 --lib "$AJ" --output "$B/dex" $(find "$B/classes" -name '*.class')
cp "$B/base.apk" "$B/u.apk"
(cd "$B/dex" && zip -q -0 "$B/u.apk" classes*.dex)
"$BT/zipalign" -f -p 4 "$B/u.apk" "$B/a.apk"
"$BT/apksigner" sign --key "$G/apps/sdk/platform.pk8" --cert "$G/apps/sdk/platform.x509.pem" --out "$OUT/x50walk.apk" "$B/a.apk"
ls -la "$OUT/x50walk.apk"
