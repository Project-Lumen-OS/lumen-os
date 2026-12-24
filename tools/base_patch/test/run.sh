#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# base_patch host tests (README.md). JDK 17+ (JAVA_HOME or javac on PATH), python3.
#   sh tools/base_patch/test/run.sh                  the A2DP race on the shipped and the fixed connector, the About
#                                                    rows, the focus of disabled rows, the switch rows, the chooser
#                                                    pages, base_patch.py and its manifest additions (axml.py)
#   BASE_APK=.../TvSettingsTwoPanel.apk sh ...       also builds the real patched dex and checks it against its pin
#   CHOOSER_APK=.../IntentResolver.apk sh ...        the same for the chooser fix (needs BUILD_TOOLS or an SDK with
#                                                    build-tools 36.0.0)
#   INSTALLER_APK=.../PackageInstaller_tv.apk sh ... the same for the install dialog icon fix
set -eu
T=$(cd "$(dirname "$0")" && pwd)
P=$(cd "$T/.." && pwd)
G=$(cd "$P/../.." && pwd)
JAVAC=${JAVA_HOME:+$JAVA_HOME/bin/}javac
JAVA=${JAVA_HOME:+$JAVA_HOME/bin/}java
OUT=$(mktemp -d)
trap 'rm -rf "$OUT"' EXIT
rc=0
# 1. Add accessory, A2DP: the LineageOS 21 connector the images ship says Couldn't pair when the speaker is up
#    before it listens (S1, the HB report) or connects straight from Disconnected (S2); the fix reports Paired and
#    keeps every real failure (S4 to S7)
# javac reads an @file split at blanks: every path quoted, because the checkout path may hold blanks
{ find "$T/stubs" "$T/harness" -name '*.java'
  echo "$P/tvsettings_a2dp/stubs/com/android/tv/settings/accessories/BluetoothDevicePairer.java"; } |
  sed 's/.*/"&"/' > "$OUT/base.list"
for s in lineage21 fixed; do
  src="$P/tvsettings_a2dp/BluetoothA2dpConnector.java"
  [ "$s" = lineage21 ] && src="$T/lineage21/BluetoothA2dpConnector.java"
  mkdir -p "$OUT/$s"
  "$JAVAC" -encoding UTF-8 -nowarn -d "$OUT/$s" @"$OUT/base.list" "$src" "$T/A2dpRaceTest.java"
  "$JAVA" -cp "$OUT/$s" A2dpRaceTest > "$OUT/$s.txt"
  if diff -u "$T/expected_$s.txt" "$OUT/$s.txt"; then
    echo "PASS race $s ($(wc -l < "$OUT/$s.txt" | tr -d ' ') scenarios)"
  else
    echo "FAIL race $s"
    rc=1
  fi
done
# 1b. About: the rows of the projector's provider org.lumen.about go right after Model, only from a system app, a
#     failing or missing provider leaves the page as it is (the Lumen part of the fix, test/about_extract.py)
mkdir -p "$OUT/about"
python3 "$T/about_extract.py" "$P/tvsettings_about/AboutFragment.java" "$OUT/about/AboutFragment.java"
{ find "$T/about_stubs" -name '*.java'
  for c in Preference PreferenceGroup PreferenceScreen; do echo "$P/tvsettings_about/stubs/androidx/preference/$c.java"; done
  echo "$OUT/about/AboutFragment.java"; echo "$T/AboutRowsTest.java"; } | sed 's/.*/"&"/' > "$OUT/about.list"
if "$JAVAC" -encoding UTF-8 -nowarn -d "$OUT/about/cls" @"$OUT/about.list" &&
   "$JAVA" -cp "$OUT/about/cls" com.android.tv.settings.about.AboutRowsTest > "$OUT/about.txt"; then
  echo "PASS about rows ($(grep -c '^PASS' "$OUT/about.txt") checks)"
else
  cat "$OUT/about.txt" 2>/dev/null || true
  echo "FAIL about rows"
  rc=1
fi
# 1c. Focus: a special app access list whose first row is disabled ("Required by system", an app that cannot change,
#     "No apps") takes no focus on the LineageOS 21 class, so the remote is dead there; the fix lets every disabled
#     selectable row take focus and keeps OK doing nothing on it (test/focus_extract.py, FocusRowsTest.java)
for s in lineage21 fixed; do
  src="$P/tvsettings_focus/SettingsPreferenceFragment.java"
  [ "$s" = lineage21 ] && src="$T/lineage21_focus/SettingsPreferenceFragment.java"
  mkdir -p "$OUT/focus_$s"
  { find "$T/focus_stubs" -name '*.java'; echo "$OUT/focus_$s/FocusAdapter.java"; echo "$T/FocusRowsTest.java"; } |
    sed 's/.*/"&"/' > "$OUT/focus_$s.list"
  if python3 "$T/focus_extract.py" "$src" "$OUT/focus_$s/FocusAdapter.java" &&
     "$JAVAC" -encoding UTF-8 -nowarn -d "$OUT/focus_$s/cls" @"$OUT/focus_$s.list" &&
     "$JAVA" -cp "$OUT/focus_$s/cls" com.android.tv.settings.FocusRowsTest > "$OUT/focus_$s.txt" &&
     diff -u "$T/expected_focus_$s.txt" "$OUT/focus_$s.txt"; then
    echo "PASS focus $s ($(wc -l < "$OUT/focus_$s.txt" | tr -d ' ') pages)"
  else
    echo "FAIL focus $s"
    rc=1
  fi
done
# 1d. Switch rows: TvSettings' leanback switch row carries android:id/switch_widget, settingslib's
#     RestrictedSwitchPreference (a SwitchPreferenceCompat) drew only androidx's switchWidget, so Accessibility > a
#     service > Enable, Install unknown apps and OEM unlocking showed their switch off whatever the setting; the fix
#     draws the android switch from the preference (SwitchRowsTest.java on host stand-ins, test/switch_stubs)
for s in lineage21 fixed; do
  src="$P/tvsettings_switch/RestrictedSwitchPreference.java"
  [ "$s" = lineage21 ] && src="$T/lineage21_switch/RestrictedSwitchPreference.java"
  mkdir -p "$OUT/switch_$s"
  { find "$T/switch_stubs" -name '*.java'; echo "$src"; echo "$T/SwitchRowsTest.java"; } | sed 's/.*/"&"/' > "$OUT/switch_$s.list"
  if "$JAVAC" -encoding UTF-8 -nowarn -d "$OUT/switch_$s/cls" @"$OUT/switch_$s.list" &&
     "$JAVA" -cp "$OUT/switch_$s/cls" com.android.settingslib.SwitchRowsTest > "$OUT/switch_$s.txt" &&
     diff -u "$T/expected_switch_$s.txt" "$OUT/switch_$s.txt"; then
    echo "PASS switch $s ($(wc -l < "$OUT/switch_$s.txt" | tr -d ' ') cases)"
  else
    echo "FAIL switch $s"
    rc=1
  fi
done
# 1e. Chooser: the system share sheet / Open with chooser (IntentResolver) of LineageOS 21 puts every app grid in a
#     page that blocks the focus of its descendants, so the remote stops on the pager and no app can be chosen; the
#     fix lets a page added to ResolverViewPager take focus again and leaves pages that do not block as they are
#     (ChooserPagesTest.java on the shipped class and the fix)
for s in lineage21 fixed; do
  src="$P/intentresolver_focus/ResolverViewPager.java"
  [ "$s" = lineage21 ] && src="$T/lineage21_chooser/ResolverViewPager.java"
  mkdir -p "$OUT/chooser_$s"
  { find "$T/chooser_stubs" -name '*.java'; echo "$src"; echo "$T/ChooserPagesTest.java"; } |
    sed 's/.*/"&"/' > "$OUT/chooser_$s.list"
  if "$JAVAC" -encoding UTF-8 -nowarn -d "$OUT/chooser_$s/cls" @"$OUT/chooser_$s.list" &&
     "$JAVA" -cp "$OUT/chooser_$s/cls" com.android.intentresolver.ChooserPagesTest > "$OUT/chooser_$s.txt" &&
     diff -u "$T/expected_chooser_$s.txt" "$OUT/chooser_$s.txt"; then
    echo "PASS chooser $s ($(wc -l < "$OUT/chooser_$s.txt" | tr -d ' ') sheets)"
  else
    echo "FAIL chooser $s"
    rc=1
  fi
done
# 1f. Install dialog icon: the LineageOS 21 PackageInstaller's app snippet (PackageUtil.AppSnippet) throws for an icon
#     without a size of its own, no icon or a picture with a side that rounds to 0 (a user report, PackageUtil.java:192);
#     the fix draws such an icon at the launcher icon size and leaves every sized icon as it was
for s in lineage21 fixed; do
  src="$P/packageinstaller_icon/AppSnippet.java"
  [ "$s" = lineage21 ] && src="$T/lineage21_icon/AppSnippet.java"
  mkdir -p "$OUT/icon_$s"
  { find "$T/icon_stubs" -name '*.java'; echo "$src"; echo "$T/IconSnippetTest.java"; } |
    sed 's/.*/"&"/' > "$OUT/icon_$s.list"
  if "$JAVAC" -encoding UTF-8 -nowarn -d "$OUT/icon_$s/cls" @"$OUT/icon_$s.list" &&
     "$JAVA" -cp "$OUT/icon_$s/cls" com.android.packageinstaller.IconSnippetTest > "$OUT/icon_$s.txt" &&
     diff -u "$T/expected_icon_$s.txt" "$OUT/icon_$s.txt"; then
    echo "PASS install icon $s ($(wc -l < "$OUT/icon_$s.txt" | tr -d ' ') icons)"
  else
    echo "FAIL install icon $s"
    rc=1
  fi
done
# 2. base_patch.py: zip swap, pins, the dexdump comparison, the chain of fixes of one file, the reference check
python3 "$T/base_patch_test.py" || rc=1
# 2b. the manifest additions of a fix (axml.py: tvsettings_access on test/axml/manifest.bin, both pins, the chain)
#     and a row that replaces several classes or adds new ones
python3 "$T/manifest_test.py" || rc=1
# 3. the signer of HB, RS30 and Titan signs TvSettings from the patched copy
python3 "$T/signer_hook_test.py" || rc=1
# 4. the real dex (only with BASE_APK): every fix of the chain built, every other class unchanged, each reference
#    of the new classes resolves, each result equal to its pin
if [ -n "${BASE_APK:-}" ]; then
  for f in tvsettings_a2dp tvsettings_about tvsettings_focus tvsettings_access tvsettings_switch; do
    if python3 "$P/base_patch.py" build $f "$BASE_APK" --out "$OUT/dex"; then
      echo "PASS real dex build $f"
    else
      echo "FAIL real dex build $f"
      rc=1
    fi
  done
fi
# 4b. the same for the chooser (only with CHOOSER_APK, the base IntentResolver.apk), and the premise of its fix: the
#     shipped page layout blocks the focus of its descendants (when a new base drops that, the fix is not needed)
if [ -n "${CHOOSER_APK:-}" ]; then
  if python3 "$T/chooser_layout.py" "$CHOOSER_APK" && python3 "$P/base_patch.py" build intentresolver_focus \
       "$CHOOSER_APK" --out "$OUT/dex"; then
    echo "PASS real dex build intentresolver_focus"
  else
    echo "FAIL real dex build intentresolver_focus"
    rc=1
  fi
fi
# 4c. the same for the install dialog icon (only with INSTALLER_APK, the base PackageInstaller_tv.apk)
if [ -n "${INSTALLER_APK:-}" ]; then
  if python3 "$P/base_patch.py" build packageinstaller_icon "$INSTALLER_APK" --out "$OUT/dex"; then
    echo "PASS real dex build packageinstaller_icon"
  else
    echo "FAIL real dex build packageinstaller_icon"
    rc=1
  fi
fi
[ $rc = 0 ] && echo "base_patch tests: OK" || echo "base_patch tests: FAILED"
exit $rc
