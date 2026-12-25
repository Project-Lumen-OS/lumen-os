#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# lumen-menu host tests: sh apps/core/lumen-menu/test/run.sh [--update]
#  1. every devices/*/menu.json is a valid profile whose adapter names every feature it declares;
#  2. the menu snapshot of every profile equals test/snapshots/<codename>.txt (--update rewrites them: review the diff);
#  3. MenuSpecTest: removing any feature of any profile removes exactly its tiles/rows/hints, broken profiles show
#     no menu at all.
set -eu
HERE=$(cd "$(dirname "$0")/.." && pwd)
G=$(cd "$HERE/../../.." && pwd)
JAVA_HOME=${JAVA_HOME:-$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17)}
OUT=$(mktemp -d "${TMPDIR:-/tmp}/lumen_menu.XXXXXX")
trap 'rm -rf "$OUT"' EXIT
LAYERS_ROOT=$G   # the layer files themselves (the view below has them merged)
sh "$G/tools/apps/app" --root "$G" menu-view "$OUT/menu_view"; G=$OUT/menu_view   # the tree with the finished menu of each model
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT" \
  "$HERE"/src/org/lumen/menu/*.java "$HERE"/src/org/lumen/menu/utils/*.java "$HERE/test/MenuSpecTest.java" "$HERE/test/MenuSnapshot.java" \
  "$HERE/test/GearPressTest.java" "$HERE/test/MenuValuesTest.java" "$HERE/test/LampOffTest.java" "$HERE/test/PowerPressTest.java" "$HERE/test/BootKeysTest.java" "$HERE/test/SignalRuleTest.java" "$HERE/test/HdrFormatTest.java" "$HERE/test/HeaderTest.java" "$HERE/test/SliderOffTest.java" \
  "$HERE/test/IrisRuleTest.java" "$HERE/test/FocusGuideTest.java" "$HERE/test/ElderColorRuleTest.java" "$HERE/test/ChoiceStepTest.java" "$HERE/test/OffersTest.java" "$HERE/test/KeystoneStepTest.java" \
  "$HERE/test/GeneralChoicesTest.java" "$HERE/test/chart/ChartTest.java" \
  "$HERE/test/PictureSettingsRuleTest.java" "$HERE/test/LockedRowTest.java" "$HERE/test/HdmiRangeRuleTest.java" "$HERE/test/CustomModesTest.java" "$HERE/test/TitanUxMenuTest.java" "$HERE/test/InputCopyTest.java" \
  "$HERE/test/ProKeyRuleTest.java" "$HERE/test/KeyEntryTest.java" "$HERE/test/BtPairStepTest.java" "$HERE/test/UnlistedValueTest.java" "$HERE/test/TileGateTest.java" "$HERE/test/BesideTest.java" \
  "$HERE"/src/org/lumen/menu/quick/*.java "$HERE/test/quick/QuickTest.java" "$HERE/test/quick/FullLayoutTest.java"
bad=0
red() { bad=1; }   # a red check: the summary says RED
n=0
for j in "$G"/devices/*/menu.json; do
  [ -f "$j" ] || continue
  c=$(basename "$(dirname "$j")")
  n=$((n + 1))
  exp="$HERE/test/snapshots/$c.txt"
  "$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.menu.MenuSnapshot "$j" > "$OUT/$c.txt" || { echo "FAIL $c: invalid profile"; cat "$OUT/$c.txt"; red; continue; }
  if [ "${1:-}" = "--update" ]; then
    cp "$OUT/$c.txt" "$exp"; echo "updated $exp"
  elif [ ! -f "$exp" ]; then
    echo "FAIL $c: no expected snapshot $exp (run with --update and commit it after review)"; red
  elif ! cmp -s "$OUT/$c.txt" "$exp"; then
    echo "FAIL $c: menu snapshot differs from $exp"; diff "$exp" "$OUT/$c.txt" || true; red
  else
    echo "ok   $c: menu snapshot equal"
  fi
done
[ "$n" -gt 0 ] || { echo "FAIL no devices/*/menu.json found"; exit 1; }
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.menu.MenuSpecTest "$G" "$G"/devices/*/menu.json || red
# the quick menu editor (pencil): default parity, catalogue snapshot per profile (test/snapshots/quick), storage, repair,
# capacity, every look of every item kind, moves
if [ "${1:-}" = "--update" ]; then "$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.menu.quick.QuickTest "$G" --update || red
else "$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.menu.quick.QuickTest "$G" || red; fi
# a Store module's row beside the stock rows it names (Beside, 2026-12-15): the rule, and where the places of two made-up
# modules put their rows on every model (test/snapshots/places/modules.txt, --update rewrites it: review the diff)
UP=; [ "${1:-}" != "--update" ] || UP=--update
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.menu.BesideTest "$G" "$HERE/test/fixtures/modules" "$HERE/test/snapshots/places/modules.txt" ${UP:+"$UP"} || red
# the gear key: one shared press rule (GearPress); that every app runs it is checked by tools/devices/test/keylayout_gear_test.py
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.menu.GearPressTest "$G" || red   # with every profile: the settings button
# BACK on a place a remote key opened closes the menu at once, as stock (KeyEntry, MenuRequest.KEY)
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.menu.KeyEntryTest || red
# a Bluetooth pairing request while a panel of ours is on screen (a tester, Z9X HB beta38: Android's Pair / Cancel prompt
# opened BEHIND the menu window): the menu's own page as stock's own window, a code to type in goes to Android's prompt
# with our panel closed (BtPairStep; the pages of every variant: test/snapshots/bt/bt_pair.txt, --update rewrites it)
if [ "${1:-}" = "--update" ]; then "$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.menu.BtPairStepTest "$HERE" --update || red
else "$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.menu.BtPairStepTest "$HERE" || red; fi
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.menu.quick.FullLayoutTest || red
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.menu.ElderColorRuleTest || red
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.menu.GeneralChoicesTest || red
# the focus page's remote picture: the model's own remote (vendors/xgimi/remotes/focus_guide.tsv, stock RemoteFocusCell)
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.menu.FocusGuideTest "$G" || red
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.menu.ChartTest "$G" || red
# the zoom and shift screen: the stock dial scale, the picture in the panel
sh "$HERE/test/zoomstage/run.sh" > "$OUT/zoomstage.txt" 2>&1 || { cat "$OUT/zoomstage.txt"; red; }
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.menu.utils.MenuValuesTest || red
# a choice value outside the options it lists names itself (the vendor's game picture, TITAN Noir Max beta25 "..."):
# UnlistedValue
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.menu.UnlistedValueTest "$HERE" || red
# a tile's OK in the window on screen always does its job (TITAN Noir Max beta25: tiles dead until a restart):
# TileGate; the host side is test/keytools (a waiting window tells its owner)
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.menu.TileGateTest "$HERE" || red
# a stepped choice the device refused shows its value at once (ChoiceStep, HB output row 2026-11-14), a slider step too
# (Z9X HB 2026-11-30: a refused sharpness stayed at 13 under the finger, then fell back to 50 when brightness moved)
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.menu.ChoiceStepTest || red
# the step of the four-corner keystone screens: stock per model, 1-pixel steps on demand (KeystoneStep)
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.menu.KeystoneStepTest || red
# a picture slider passes an adapter's gate by its picture.pq row (ProjectorFeatures.offers, FeatureId.row)
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.menu.OffersTest "$G" || red
# section headers never stand without rows: MenuSpec.headerShown, the rule MenuController.apply runs
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.menu.HeaderTest "$G" || red
# the Keystone section in each model's stock order (sections.keystone = its stock tree, test/stock/projection_screen.json)
python3 -B "$HERE/test/stock_order.py" "$G" || red
# the Picture section of the X50 family in each model's stock image page order, with its picture settings page
# (sections.picture = its stock tree, test/stock/picture_image.json), the tuning range and the Boost step per tree
# the layers themselves: a row one of them has off with the reason is not part of the shown order
python3 -B "$HERE/test/stock_picture.py" "$LAYERS_ROOT" || red
python3 -B "$HERE/test/stock_modes.py" "$LAYERS_ROOT" || red     # picture mode list per content kind = stock
# options that follow the content (stock support lists)
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.menu.SignalRuleTest "$G" || red
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.menu.HdrFormatTest "$G" || red
# the lens iris row and its light level rule (IrisRule): the slider step asks the rule before the device
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.menu.IrisRuleTest "$G" || red
# the stock picture settings page refusal (game mode, AI 10, Performance) every adapter asks (PictureSettingsRule)
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.menu.PictureSettingsRuleTest "$G" || red
# ...and looks closed (2026-11-15: the rows looked fully active in AI): every enabled row of the menu takes the
# stock disabled alpha while the adapter's locked hook (the shared PictureSettingsRule) closes it, keeps its focus
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.menu.LockedRowTest || red
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.menu.HdmiRangeRuleTest || red
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.menu.CustomModesTest || red
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.menu.InputCopyTest || red
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.menu.TitanUxMenuTest "$G" || red
# remote keys given one professional picture setting (2026-11-30): the rule, every row of each profile page
# (PRO_KEYS_TABLE=path keeps the per-model table), the device pages through test/prokeys/pages.py
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.menu.ProKeyRuleTest "$G" ${PRO_KEYS_TABLE:+"$PRO_KEYS_TABLE"} || red
python3 -B "$HERE/test/prokeys/pages.py" "$LAYERS_ROOT" || red
# the stock "Turn off screen" (LampOff): one key and recovery rule for every app that offers lamp.off
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.menu.LampOffTest || red
# the remote power key an app receives (X50 family): one shared rule (PowerPress) and the stock power menu items
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.menu.PowerPressTest || red
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.menu.BootKeysTest "$HERE/test" || red
# the brightness slider: LEFT at its minimum asks like Boost (SliderOff), LEFT again while the hint is up goes the
# "Turn off screen" row's own way (menu closes first), lamp.off only. Boost asks through the same PressAgain
# lamp.off is a row of the base profile: every model with a light level offers it unless one of its layers switches it
# off with the reason, so the models that must ask come from the layers, not from a list here
LAMP_OFF_MODELS=$(python3 -B - "$LAYERS_ROOT" <<'PY'
import glob, os, sys
sys.path.insert(0, os.path.join(sys.argv[1], "tools", "apps"))
import lumen_apps
out = []
for p in sorted(glob.glob(os.path.join(sys.argv[1], "devices", "*", "menu.json"))):
    if not lumen_apps.is_menu(p):
        continue
    layers = lumen_apps.chain(p)
    if "lamp.off" not in (layers[0][1].get("features") or {}):
        sys.exit("lamp.off is not a row of the base profile %s" % layers[0][0])
    off = [why for _, d in layers for r, why in (d.get("off") or {}).items() if r == "lamp.off"]
    if "lamp" in lumen_apps.menu(p).get("features", {}) and not (off and all(off)):
        out.append(os.path.basename(os.path.dirname(p)))
print(" ".join(out))
PY
) || { echo "FAIL lamp.off models: $LAMP_OFF_MODELS"; red; }
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.menu.SliderOffTest "$G" "$LAMP_OFF_MODELS" || red
# the options Lumen adds (Full frame to black, Dynamic laser) ship off on every model (2026-12-10):
# a profile lists them only where the projector app is the MT9681 family build, whose adapter reads them from
# the picture store as off when nothing is stored and keeps the user's stored choice across app starts
# (TitanUxTest blackFrame / dynamicLight on every MT9681 model, BlackFrameTest); every other family has no such row
python3 -B - "$LAYERS_ROOT" <<'PY' || red
import glob, os, sys
root = sys.argv[1]
sys.path.insert(0, os.path.join(root, "tools", "apps"))
import lumen_apps
projector = {m: f for m, a, f in lumen_apps.all_recipes(root) if a == "LumenProjector"}
OPTIONS = ("picture.black_frame", "picture.dynamic_light")
ENGINE = "vendors/xgimi/platforms/mt9681/app/LumenProjector.layers"
bad, fams = 0, {}
for p in sorted(glob.glob(os.path.join(root, "devices", "*", "menu.json"))):
    if not lumen_apps.is_menu(p):
        continue
    code = os.path.basename(os.path.dirname(p))
    rows = [o for o in OPTIONS if o in lumen_apps.menu(p).get("features", {})]
    rcp = projector.get(code, "")
    fam = os.path.relpath(rcp, root) if rcp else "no projector app"
    fams.setdefault(fam, []).append(code)
    if rows and fam != ENGINE:
        print("FAIL %s: %s in the profile, but its projector app is %s (no off-by-default engine)" % (code, " ".join(rows), fam))
        bad = 1
for fam, codes in sorted(fams.items()):
    print("ok   Lumen options off by default: %s (%d models)%s" % (fam, len(codes), "" if fam == ENGINE else ": no such row"))
sys.exit(bad)
PY
# the slider's hints in every language: the arrow of the key towards the slider's start (light off, leaving Boost) or
# its end (Boost); Arabic mirrors the slider (Row swaps LEFT and RIGHT), so its arrows point the other way
if python3 - "$HERE/res" <<'PY'
import glob, os, sys
import xml.etree.ElementTree as ET
HINTS = {"lumen_m_lamp_off_press_again": ("lumen_strings_v3.xml", "start"),
         "lumen_m_panel_boost_leave_press_again": ("lumen_strings_v3.xml", "start"),
         "lumen_m_panel_boost_press_again": ("lumen_strings_v3.xml", "end"),
         "lumen_m_panel_lamp_hint": ("lumen_strings_menu.xml", "end")}
bad = []
dirs = sorted(glob.glob(os.path.join(sys.argv[1], "values*")))
for d in dirs:
    loc = os.path.basename(d)
    for name, (f, towards) in HINTS.items():
        p = os.path.join(d, f)
        t = [e.text or "" for e in ET.parse(p).getroot() if e.get("name") == name] if os.path.isfile(p) else []
        left = (towards == "start") != (loc == "values-ar")
        arrow, wrong = ("\u2190", "\u2192") if left else ("\u2192", "\u2190")
        if len(t) != 1 or arrow not in t[0] or wrong in t[0]:
            bad.append(loc + ": " + name + " without " + arrow)
        elif any(c in t[0] for c in "\u2014\u2013;\uff1b"):
            bad.append(loc + ": " + name + " has a dash or a semicolon")
if len(dirs) != 18:
    bad.append("%d values dirs, want 18 (17 languages, pt and pt-rBR)" % len(dirs))
for b in bad: print("FAIL lamp slider hint " + b)
sys.exit(1 if bad else 0)
PY
then echo "ok   lamp slider: the light-off and Boost hints in every language"; else red; fi
# every label of the menu in every language: each translatable name of res/values in all 17 locales
if python3 - "$HERE/res" <<'PY'
import os
import sys
import xml.etree.ElementTree as ET
res = sys.argv[1]
for d in (os.path.abspath(res), os.getcwd()):         # the tree of res, else the tree the test runs in
    while d != os.path.dirname(d) and not os.path.isfile(os.path.join(d, "tools/i18n/res_strings.py")):
        d = os.path.dirname(d)
    if os.path.isfile(os.path.join(d, "tools/i18n/res_strings.py")):
        break
sys.path.insert(0, os.path.join(d, "tools/i18n"))
import res_strings  # strings files as the APK resolves them (aliases of lumen-common-strings)
def names(d, all_=False):
    out = set()
    for f in os.listdir(os.path.join(res, "values")):
        if f.endswith(".xml"):
            for e in ET.fromstring(res_strings.text(os.path.join(res, d, f))):
                if e.tag in ("string", "plurals", "string-array") and (all_ or e.get("translatable") != "false"):
                    out.add(e.get("name"))
    return out
want = names("values")
dirs = sorted(d for d in os.listdir(res) if d.startswith("values-") and os.path.isdir(os.path.join(res, d)))
bad = ["%s: %s" % (d, " ".join(sorted(want - names(d, True)))) for d in dirs if want - names(d, True)]
if len(dirs) != 17:
    bad.append("%d locales, want 17" % len(dirs))
for b in bad: print("FAIL menu labels missing in " + b)
sys.exit(1 if bad else 0)
PY
then echo "ok   menu labels: every label in all 17 locales"; else red; fi
# the sound output page (variant C): rows per model, the card, Auto, offline Bluetooth, Speaker keeps ARC, the HB jack
A="$G/apps/core/lumen-audio/src/org/lumen/audio"
mkdir -p "$OUT/outputs"
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT/outputs" "$HERE"/src/org/lumen/menu/*.java \
  "$HERE"/src/org/lumen/menu/utils/*.java "$HERE/src/org/lumen/menu/sound/SoundOutputs.java" "$A/OutputDevice.java" \
  "$A/SoundbarMode.java" "$G/apps/core/lumen-testkit/src/org/lumen/testkit/Check.java" "$HERE/test/outputs/SoundOutputsTest.java"
"$JAVA_HOME/bin/java" -cp "$OUT/outputs" org.lumen.menu.sound.SoundOutputsTest "$G" || red
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT/outputs" -cp "$OUT/outputs" \
  "$HERE/src/org/lumen/menu/sound/OutputRefresh.java" "$HERE/test/outputs/OutputRefreshTest.java"
"$JAVA_HOME/bin/java" -cp "$OUT/outputs" org.lumen.menu.sound.OutputRefreshTest "$G" || red
# the power menu's Power off of every family is Android's shutdown (Halt), never the power key's sleep (a user report)
mkdir -p "$OUT/halt"
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT/halt" "$HERE/src/org/lumen/projector/panel/Halt.java" \
  "$HERE/test/halt/stubs/android/os/PowerManager.java" "$HERE/test/halt/stubs/android/content/Context.java" \
  "$HERE/test/halt/stubs/android/util/Log.java" "$HERE/test/halt/HaltTest.java"
"$JAVA_HOME/bin/java" -cp "$OUT/halt" org.lumen.projector.panel.HaltTest || red
# snapshots without a profile are stale
for s in "$HERE"/test/snapshots/*.txt; do
  [ -f "$s" ] || continue
  c=$(basename "$s" .txt)
  [ -f "$G/devices/$c/menu.json" ] || { echo "FAIL stale snapshot $s (no devices/$c/menu.json)"; red; }
done
[ "$bad" = 0 ] && echo "lumen-menu: $n profile(s), all green" || { echo "lumen-menu: RED"; exit 1; }
