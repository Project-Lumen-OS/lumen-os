#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Mutation check of "no absolute volume over HDMI-CEC on any model" (platform/image/lumen_device_config.rc and the chain
# its host test platform/image/test/device_config_test.sh guards): each edit below puts absolute volume back on some
# model (the flag on, another key or namespace, no default, no trigger, patch 0003 starting the action again or leaving
# a soundbar supported, a base without the hdmi patch set, an old base without its services.jar fix, a recipe that does
# not place or check the rc, a second image file naming the key). The test must turn red on each and pass unmutated;
# a test table naming the key is not an image file and keeps it green. Edits are made on a scratch copy of the
# files the test reads; the tree is never changed.   sh platform/image/test/device_config_mutate.sh
set -u
G=$(cd "$(dirname "$0")/../../.." && pwd)
W=$(mktemp -d "${TMPDIR:-/tmp}/device_config_mutate.XXXXXX") || exit 2
: "${W:?}"
trap 'rm -rf "$W"' EXIT
T=$W/t
mkdir -p "$T/tools/base_patch" "$T/platform"
for d in devices vendors lineage tools/devices platform/image; do cp -R "$G/$d" "$T/$d"; done
cp "$G/tools/base_patch/framework.tsv" "$G/tools/base_patch/services.py" "$T/tools/base_patch/"
PASS=0
FAIL=0
suite() { DEVICE_CONFIG_ROOT=$T sh "$G/platform/image/test/device_config_test.sh" > "$W/out" 2>&1; }
# name file old new: one exact text of FILE (relative to the tree) replaced on the copy (it must be there exactly once)
mut() {
  name=$1; f=$2; old=$3; new=$4
  if ! python3 -B - "$G/$f" "$T/$f" "$old" "$new" <<'PY'
import sys
src, dst, old, new = sys.argv[1:5]
s = open(src, encoding="utf-8").read()
if s.count(old) != 1:
    sys.exit("edit: %r found %d times" % (old, s.count(old)))
open(dst, "w", encoding="utf-8").write(s.replace(old, new))
PY
  then FAIL=$((FAIL + 1)); echo "BROKEN $name (edit not applied)"; return; fi
  if suite; then FAIL=$((FAIL + 1)); echo "FAIL $name (test still green)"; else PASS=$((PASS + 1)); echo "ok   $name"; fi
  cp "$G/$f" "$T/$f"
}
if ! suite; then cat "$W/out"; echo "device_config_mutate: the unmutated copy is red"; exit 1; fi

RC=platform/image/lumen_device_config.rc
P=lineage/patches/hdmi/0003-hdmi-no-set-audio-volume-level.patch
mut "flag on" $RC "enable_numeric_soundbar_volume_ui_on_tv false default" "enable_numeric_soundbar_volume_ui_on_tv true default"
mut "another key" $RC "put hdmi_control enable_numeric_soundbar_volume_ui_on_tv" "put hdmi_control enable_soundbar_mode"
mut "another namespace" $RC "put hdmi_control enable_numeric" "put hdmi_cec enable_numeric"
mut "not stored as the default" $RC "_on_tv false default" "_on_tv false"
mut "no trigger" $RC "on property:sys.boot_completed=1
" ""
mut "not as root" $RC "u:r:su:s0 root root" "u:r:su:s0 shell shell"
mut "0003: the reported support starts the action" $P "+            mService.checkAndUpdateAbsoluteVolumeBehavior();
+            return;
+        }
+        super.startNewAvbAudioStatusAction(targetAddress);" "+            mService.checkAndUpdateAbsoluteVolumeBehavior();
+        }
+        super.startNewAvbAudioStatusAction(targetAddress);"
mut "0003: the query left to the framework" $P "+    void querySetAudioVolumeLevelSupport(int targetAddress) {" "+    void querySetAudioVolumeLevelSupportLater(int targetAddress) {"
mut "0003: the soundbar marked supported" $P ".setSetAudioVolumeLevelSupport(FEATURE_NOT_SUPPORTED)" ".setSetAudioVolumeLevelSupport(FEATURE_SUPPORTED)"
mut "0003: the query starts the discovery" $P "+        if (setAudioVolumeLevelUnsupported(targetAddress)) {
+            mService.checkAndUpdateAbsoluteVolumeBehavior();
+        }" "+        super.querySetAudioVolumeLevelSupport(targetAddress);"
mut "services.jar fix of an old base not pinned" tools/base_patch/services.py "lineage/patches/hdmi" "lineage/patches/other"
# every base table the base pins name, each without the hdmi patch set (found by content: the tables move with the tree)
for f in $(cd "$G" && grep -l -E "^patches *= *'[^']*hdmi" lineage/bases/*/*.toml devices/*/model.toml 2>/dev/null); do
  line=$(grep -E "^patches *= *'[^']*hdmi" "$G/$f")
  mut "base table without hdmi: $f" "$f" "$line" "$(printf '%s' "$line" | sed -E "s/ hdmi([ ']) */\\1/; s/'hdmi /'/")"
done
for f in $(cd "$G" && grep -l -E '^source ' lineage/bases/*/base.sha256 devices/*/image/base.sha256 2>/dev/null); do
  line=$(grep -E '^source ' "$G/$f")
  mut "base pin without its source line: $f" "$f" "$line" "$(printf '%s' "$line" | sed 's/^source /origin /')"
done
# every image recipe, each without its place row, then without its line check
for f in $(cd "$G" && ls devices/*/image/steps.tsv vendors/*/lines/*/image/steps.tsv 2>/dev/null); do
  row=$(grep -E "	(install|place)	(0644	)?lumen_device_config.rc	" "$G/$f")
  mut "recipe does not place the rc: $f" "$f" "$row
" ""
  row=$(grep -E "	line	lumen_device_config.rc	" "$G/$f")
  mut "recipe does not check the rc's line: $f" "$f" "$row
" ""
done
# the one place: a second image file naming the key turns the test red by its one-place check (not by another one); a
# test table is not an image file. Made on the copy, in places found by content (the first line's image folder, the
# first model recipe)
V=$(cd "$G" && ls -d vendors/*/lines/*/image 2>/dev/null | head -1)
R=$(cd "$G" && ls devices/*/image/steps.tsv 2>/dev/null | head -1)
PUT="/system/bin/device_config put hdmi_control enable_numeric_soundbar_volume_ui_on_tv true default"
# name file text [green]: TEXT added at the end of FILE on the copy (a new file when there is none); red by the
# one-place check, or green with "green"
add() {
  name=$1; f=$2; text=$3; want=${4:-red}
  if [ -z "$V" ] || [ -z "$R" ] || [ ! -d "$(dirname "$T/$f")" ]; then
    FAIL=$((FAIL + 1)); echo "BROKEN $name (no folder for $f)"; return
  fi
  new=1; [ -e "$T/$f" ] && new=0
  printf '%s\n' "$text" >> "$T/$f"
  if suite; then
    if [ "$want" = green ]; then PASS=$((PASS + 1)); echo "ok   $name (green)"
    else FAIL=$((FAIL + 1)); echo "FAIL $name (test still green)"; fi
  elif [ "$want" = green ]; then FAIL=$((FAIL + 1)); echo "FAIL $name (red, but it is no image file)"; grep '^FAIL' "$W/out"
  elif grep -q '^FAIL no other image file names ' "$W/out"; then PASS=$((PASS + 1)); echo "ok   $name"
  else FAIL=$((FAIL + 1)); echo "FAIL $name (red, but not by the one-place check)"; grep '^FAIL' "$W/out"; fi
  if [ "$new" = 1 ]; then rm -f "$T/$f"; else cp "$G/$f" "$T/$f"; fi
}
add "a second rc puts the flag" platform/image/lumen_soundbar.rc "on property:sys.boot_completed=1
    exec_background u:r:su:s0 root root -- $PUT"
add "a line's script puts the flag" "$V/lumen_soundbar.sh" "$PUT"
add "a line's prop stages the flag" "$V/lumen_soundbar.prop" \
  "persist.device_config.hdmi_control.enable_numeric_soundbar_volume_ui_on_tv=true"
add "a base patch sets the flag" lineage/patches/hdmi/0099-soundbar.patch \
  "+        DeviceConfig.setProperty(\"hdmi_control\", \"enable_numeric_soundbar_volume_ui_on_tv\", \"true\", false);"
add "a recipe row puts the flag" "$R" "$(printf '*\trun_root\t%s' "$PUT")"
add "a test table under platform names the flag" platform/image/test/soundbar_test.py "    \"$PUT\": 0," green
add "a tools test table names the flag" tools/devices/test/soundbar_test.py "    \"$PUT\": 0," green
echo "device_config_mutate: $PASS killed, $FAIL not"
[ "$FAIL" -eq 0 ]
