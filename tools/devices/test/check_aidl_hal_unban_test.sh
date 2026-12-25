#!/bin/bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# check_aidl_hal_unban_test.sh: the per-app unban list and the argument ranges of tools/devices/check_aidl_hal.py
# (t20, decision 2026-11-10: the X50 menu apps/LumenProjector may send correctKeystone 11, setTiltShiftMove 88 and
# autoFocus 3, BANNED rows of devices/g0130/research/banned.tsv, each only with its argument range;
# devices/g0111/research/unbanned_lumenprojector.tsv).
#
#   bash tools/devices/test/check_aidl_hal_unban_test.sh
#
# Must pass: the menu with its unban list. Must fail: the menu without it (rule 4 for each of the three); the eye guard
# apps/eyeguard (or the menu's sources under another app name) given a 11 Call and the menu's list (the list is for
# another app: nothing of it applies); a 11 Call whose range differs from the list, or has none; a list row whose
# range differs from the allow list, a REVIEW row (56) in the list, a list row that is no Call; a malformed range and a
# Call range that differs from its allow-list row (rule 8). Registry: check_hal.command gives --unbanned only to the menu's
# run (never to LumenEyeGuard, never to another device), devices.py validate refuses a hal_unbanned entry for an app that is no HAL
# app of the device or with another file name, and no other device has hal_unbanned. The tree is only read.
set -u
G=$(cd "$(dirname "$0")/../../.." && pwd)
R=$G/devices/g0111/research
B=$G/devices/g0130/research/banned.tsv
MOD=$G/vendors/xgimi/modules/lumen-hal
# MediaTek's frame capture beside gmpf has its own stock table (check_aidl_hal.py --codes-iface)
VSS=$G/vendors/xgimi/hal-tables/mtk-vss-aidl/aidl_codes_vss_v1.tsv
W=$(mktemp -d "${TMPDIR:-/tmp}/unban_test.XXXXXX")
trap 'rm -rf "$W"' EXIT
PASS=0 FAIL=0
ok() { PASS=$((PASS + 1)); echo "ok   $1"; }
bad() { FAIL=$((FAIL + 1)); echo "FAIL $1"; sed 's/^/     | /' "$W/out" | tail -6; }
# chk APPDIR ALLOWED [UNBANNED]
chk() {
  local extra=()
  [ -n "${3:-}" ] && extra=(--unbanned "$3")
  python3 -B "$G/tools/devices/check_aidl_hal.py" --app "$1" --codes "$R/aidl_codes.tsv" --banned "$B" --allowed "$2" \
    --module "$MOD" --codes-iface "$VSS" ${extra[@]+"${extra[@]}"} > "$W/out" 2>&1
}
expect() { # name want_rc [text]
  local rc=$RC
  if [ "$rc" = "$2" ] && { [ -z "${3:-}" ] || grep -qF -- "$3" "$W/out"; }; then ok "$1"; else bad "$1 (exit $rc, want $2${3:+, '$3'})"; fi
}
sub() { # FILE OLD NEW: replace the first OLD
  python3 - "$1" "$2" "$3" <<'PY' || { echo "text not found in $1"; exit 3; }
import sys
p, old, new = sys.argv[1:4]
s = open(p, encoding="utf-8").read()
if old not in s:
    sys.exit(1)
open(p, "w", encoding="utf-8").write(s.replace(old, new, 1))
PY
}
menu() { rm -rf "$W/LumenProjector"; mkdir -p "$W/LumenProjector"; cp -R "$G/apps/LumenProjector/host/activity/src" "$W/LumenProjector/src" && cp -R "$G/vendors/xgimi/hal/mt9681-aidl/src/." "$W/LumenProjector/src/"
         cp "$R/allowed_lumenprojector.tsv" "$W/allowed.tsv"; cp "$R/unbanned_lumenprojector.tsv" "$W/unbanned_lumenprojector.tsv"; }
GM=src/org/lumen/x50/projector/GmpfCall.java
UN=$W/unbanned_lumenprojector.tsv

menu; ROWS=$(grep -cv '^#\|^$' "$W/allowed.tsv"); chk "$W/LumenProjector" "$W/allowed.tsv" "$UN"; RC=$?; expect menu_with_its_list 0 "OK: $ROWS calls"
menu; chk "$W/LumenProjector" "$W/allowed.tsv"; RC=$?; expect menu_without_list_11 1 "Call.CORRECT_KEYSTONE: DisplayManager 11 correctKeystone is banned"
grep -qF "Call.SET_TILT_SHIFT_MOVE: ProjectorFocusManager 88 setTiltShiftMove is banned" "$W/out" && grep -qF "Call.AUTO_FOCUS: ProjectorFocusManager 3 autoFocus is banned" "$W/out" \
  && ok menu_without_list_88_3 || bad menu_without_list_88_3
for c in "107 executeNimbleOpticalPos" "108 updateNimbleOpticalPos" "109 createNimbleOpticalPos" "110 deleteNimbleOpticalPos"; do
  grep -qF "ProjectorFocusManager $c is banned" "$W/out" || { bad "menu_without_list_${c%% *}"; continue; }
  ok "menu_without_list_${c%% *}"
done

# the eye guard with a 11 Call, its own allow row and the menu's list: refused (the list names another app)
rm -rf "$W/LumenEyeGuard"; mkdir -p "$W/LumenEyeGuard"; cp -R "$G/apps/eyeguard/src" "$W/LumenEyeGuard/src"
cp -R "$G/vendors/xgimi/apps/eyeguard/src/." "$W/LumenEyeGuard/src/"
cp "$R/allowed_x50eyeguard.tsv" "$W/eye_allowed.tsv"
EG=$(grep -rl 'enum GmpfCall implements AidlTransport.Method' "$W/LumenEyeGuard/src" | head -1)
python3 - "$EG" <<'PY'
import re, sys
p = sys.argv[1]
s = open(p, encoding="utf-8").read()
m = re.search(r'(enum GmpfCall implements AidlTransport\.Method \{\n)', s)
s = s[:m.end()] + '    CORRECT_KEYSTONE(GmpfIface.DISPLAY, 11, "correctKeystone", "50"),\n' + s[m.end():]
open(p, "w", encoding="utf-8").write(s)
PY
printf 'DisplayManager\t11\tcorrectKeystone\tint(byte)\targs:50\ttest\n' >> "$W/eye_allowed.tsv"
grep -q 'DISPLAY(' "$EG" && grep -q 'String args()' "$EG" || true
chk "$W/LumenEyeGuard" "$W/eye_allowed.tsv" "$R/unbanned_lumenprojector.tsv"; RC=$?
expect eyeguard_cannot_use_menu_list 1 "is for LumenProjector, not for LumenEyeGuard"
grep -qF "Call.CORRECT_KEYSTONE: DisplayManager 11 correctKeystone is banned" "$W/out" && ok eyeguard_11_still_banned || bad eyeguard_11_still_banned

# the menu's own sources under another app name: refused as well
menu; rm -rf "$W/OtherApp"; mv "$W/LumenProjector" "$W/OtherApp"
chk "$W/OtherApp" "$W/allowed.tsv" "$UN"; RC=$?; expect other_app_name_refused 1 "is for LumenProjector, not for OtherApp"

# the Call's range must be the list's
menu; sub "$W/LumenProjector/$GM" '"correctKeystone", "50")' '"correctKeystone", "50;51")'
chk "$W/LumenProjector" "$W/allowed.tsv" "$UN"; RC=$?; expect wider_range_refused 1 "unbanned only with args '50', the Call has '50;51'"
menu; sub "$W/LumenProjector/$GM" '"correctKeystone", "50")' '"correctKeystone")'
chk "$W/LumenProjector" "$W/allowed.tsv" "$UN"; RC=$?; expect no_range_refused 1 "unbanned only with args '50', the Call has None"
menu; sub "$W/LumenProjector/$GM" '"setTiltShiftMove", "1..5,f:0;9..10,f:-5000..5000;13,f:0;18..21,f:20")' '"setTiltShiftMove", "1..13,f:0")'
chk "$W/LumenProjector" "$W/allowed.tsv" "$UN"; RC=$?; expect shift_range_widened_refused 1 "Call.SET_TILT_SHIFT_MOVE: ProjectorFocusManager 88 setTiltShiftMove is banned"
# the list's range must be the allow list's
menu; sub "$UN" $'correctKeystone\targs:50\t' $'correctKeystone\targs:0..100\t'
chk "$W/LumenProjector" "$W/allowed.tsv" "$UN"; RC=$?; expect list_range_not_allow_range 1 "args '0..100' is not the allow list's args '50'"
# only BANNED rows can be unbanned, and every row must be used
menu; printf 'LumenProjector\tDisplayManager\t56\tgenerateLogoByTrapezoid\targs:0\ttest\n' >> "$UN"
chk "$W/LumenProjector" "$W/allowed.tsv" "$UN"; RC=$?; expect review_row_not_unbannable 1 "56 generateLogoByTrapezoid is no BANNED row"
menu; printf 'LumenProjector\tProjectorFocusManager\t89\tsetTiltShiftSpeed\targs:0,0\ttest\n' >> "$UN"
chk "$W/LumenProjector" "$W/allowed.tsv" "$UN"; RC=$?; expect unused_row_refused 1 "89 setTiltShiftSpeed is no Call of the app"
menu; printf 'apps/eyeguard\tDisplayManager\t11\tcorrectKeystone\targs:50\ttest\n' >> "$UN"
chk "$W/LumenProjector" "$W/allowed.tsv" "$UN"; RC=$?; expect mixed_app_list_refused 1 "is for apps/eyeguard, not for LumenProjector"
# rule 8: ranges well formed and equal to the allow list
menu; sub "$W/LumenProjector/$GM" '"setDlpLumensLevel", "1..11")' '"setDlpLumensLevel", "11..1")'
sub "$W/allowed.tsv" $'setDlpLumensLevel\tvoid(byte)\targs:1..11\t' $'setDlpLumensLevel\tvoid(byte)\targs:11..1\t'
chk "$W/LumenProjector" "$W/allowed.tsv" "$UN"; RC=$?; expect malformed_range_refused 1 "rule 8: Call.SET_DLP_LUMENS_LEVEL: bad range"
# picture2: packed bytes beyond 255 and a one-value set are malformed
menu; sub "$W/LumenProjector/$GM" '"setHsyColorModel", "0,0..2,7,b4:0..100,b3:0..100")' '"setHsyColorModel", "0,0..2,7,b4:0..300,b3:0..100")'
sub "$W/allowed.tsv" $'args:0,0..2,7,b4:0..100,b3:0..100\t' $'args:0,0..2,7,b4:0..300,b3:0..100\t'
chk "$W/LumenProjector" "$W/allowed.tsv" "$UN"; RC=$?; expect malformed_byte_range_refused 1 "rule 8: Call.SET_HSY_COLOR_MODEL: bad byte range"
menu; sub "$W/LumenProjector/$GM" '"toggleFDBoost", "0,0..1")' '"toggleFDBoost", "0,0|")'
sub "$W/allowed.tsv" $'toggleFDBoost\tboolean(int, int)\targs:0,0..1\t' $'toggleFDBoost\tboolean(int, int)\targs:0,0|\t'
chk "$W/LumenProjector" "$W/allowed.tsv" "$UN"; RC=$?; expect one_value_set_refused 1 "rule 8: Call.TOGGLE_FD_BOOST: bad word"
menu; sub "$W/LumenProjector/$GM" '"setDlpLumensLevel", "1..11")' '"setDlpLumensLevel", "1..12")'
chk "$W/LumenProjector" "$W/allowed.tsv" "$UN"; RC=$?; expect range_differs_from_row 1 "rule 8: Call.SET_DLP_LUMENS_LEVEL: args '1..12', the allowed.tsv row has '1..11'"
# x50-picture-stock: a double range (d:A..B, the dynamic black level tuning 193) reversed is malformed, a wider one differs
menu; sub "$W/LumenProjector/$GM" '"setVibrantHDRXCoeff", "d:-0.02..0.02")' '"setVibrantHDRXCoeff", "d:0.02..-0.02")'
sub "$W/allowed.tsv" $'args:d:-0.02..0.02\t' $'args:d:0.02..-0.02\t'
chk "$W/LumenProjector" "$W/allowed.tsv" "$UN"; RC=$?; expect malformed_double_range_refused 1 "rule 8: Call.SET_VIBRANT_HDRX_COEFF: bad double range"
menu; sub "$W/LumenProjector/$GM" '"setVibrantHDRXCoeff", "d:-0.02..0.02")' '"setVibrantHDRXCoeff", "d:-1..1")'
chk "$W/LumenProjector" "$W/allowed.tsv" "$UN"; RC=$?; expect double_range_differs_from_row 1 "rule 8: Call.SET_VIBRANT_HDRX_COEFF: args 'd:-1..1', the allowed.tsv row has 'd:-0.02..0.02'"
menu; sub "$W/allowed.tsv" $'zoomStart\tint(int)\targs:0\t' $'zoomStart\tint(int)\t'
chk "$W/LumenProjector" "$W/allowed.tsv" "$UN"; RC=$?; expect row_without_range_refused 1 "rule 8: Call.ZOOM_START: args '0', the allowed.tsv row has None"

# rs30-parity-projection: the float range and string words, and the lens memory rows (R-nimble) unbanned with ranges
menu; sub "$W/LumenProjector/$GM" '"setScreenRotation", "5..6,f:0.5..90")' '"setScreenRotation", "5..6,f:90..0.5")'
sub "$W/allowed.tsv" $'setScreenRotation\tboolean(int, float)\targs:5..6,f:0.5..90\t' $'setScreenRotation\tboolean(int, float)\targs:5..6,f:90..0.5\t'
chk "$W/LumenProjector" "$W/allowed.tsv" "$UN"; RC=$?; expect float_range_reversed_refused 1 "rule 8: Call.SET_SCREEN_ROTATION: bad float range"
menu; sub "$W/LumenProjector/$GM" '"setScreenRotation", "5..6,f:0.5..90")' '"setScreenRotation", "5..6,f:-0..90")'
sub "$W/allowed.tsv" $'setScreenRotation\tboolean(int, float)\targs:5..6,f:0.5..90\t' $'setScreenRotation\tboolean(int, float)\targs:5..6,f:-0..90\t'
# a lower bound below zero is compared by value (ArgSpec), but -0.0 as the lower bound stays malformed
chk "$W/LumenProjector" "$W/allowed.tsv" "$UN"; RC=$?; expect float_range_minus_zero_refused 1 "rule 8: Call.SET_SCREEN_ROTATION: bad"
menu; sub "$W/LumenProjector/$GM" '"setScreenRotation", "5..6,f:0.5..90")' '"setScreenRotation", "5..6,f:0.5..180")'
chk "$W/LumenProjector" "$W/allowed.tsv" "$UN"; RC=$?; expect float_range_differs_refused 1 "rule 8: Call.SET_SCREEN_ROTATION: args '5..6,f:0.5..180', the allowed.tsv row has '5..6,f:0.5..90'"
menu; sub "$W/LumenProjector/$GM" '"createNimbleOpticalPos", "1..999,s:512")' '"createNimbleOpticalPos", "1..999,s:0")'
sub "$W/allowed.tsv" $'createNimbleOpticalPos\tboolean(int, String)\targs:1..999,s:512\t' $'createNimbleOpticalPos\tboolean(int, String)\targs:1..999,s:0\t'
sub "$UN" $'createNimbleOpticalPos\targs:1..999,s:512\t' $'createNimbleOpticalPos\targs:1..999,s:0\t'
chk "$W/LumenProjector" "$W/allowed.tsv" "$UN"; RC=$?; expect string_length_zero_refused 1 "rule 8: Call.CREATE_NIMBLE_OPTICAL_POS: bad string length"
menu; sub "$UN" $'executeNimbleOpticalPos\targs:1..999\t' $'executeNimbleOpticalPos\targs:0..999\t'
chk "$W/LumenProjector" "$W/allowed.tsv" "$UN"; RC=$?; expect lens_unban_range_not_allow_range 1 "args '0..999' is not the allow list's args '1..999'"
menu; grep -v $'\t107\texecuteNimbleOpticalPos\t' "$UN" > "$W/un2" && cp "$W/un2" "$UN"
chk "$W/LumenProjector" "$W/allowed.tsv" "$UN"; RC=$?; expect lens_107_without_unban_refused 1 "Call.EXECUTE_NIMBLE_OPTICAL_POS: ProjectorFocusManager 107 executeNimbleOpticalPos is banned"

# registry: check_hal passes the list to the menu only; devices.py refuses a misplaced entry
python3 -B - "$G" > "$W/out" 2>&1 <<'PY'
import os, shutil, sys, tempfile
G = sys.argv[1]
sys.path.insert(0, os.path.join(G, "tools", "devices"))
import check_hal, devices
bad = []
reg = devices.load(G)
d = reg["g0111"]
cm = check_hal.command(G, d, app=os.path.join(G, "apps/LumenProjector/host/activity"), allowed="devices/g0111/research/allowed_lumenprojector.tsv",
                       app_rel="apps/LumenProjector/host/activity")
ce = check_hal.command(G, d, app=os.path.join(G, "apps/eyeguard"), allowed=d["hal_allowed"], app_rel="apps/eyeguard")
if "--unbanned" not in cm or not cm[cm.index("--unbanned") + 1].endswith("devices/g0111/research/unbanned_lumenprojector.tsv"):
    bad.append("the menu's check gets no --unbanned: %s" % cm)
if "--unbanned" in ce:
    bad.append("the eye guard's check gets --unbanned: %s" % ce)
# the X50 family apps: the X50 Ultra Max g0100 (2026-11-11), the RS30 Ultra Max g0155 (2026-11-12) and the TITAN Noir
# Pro h0062 and Max h0063 (2026-11-13) run the same menu with the same exceptions, row for row
sys.path.insert(0, os.path.join(G, "tools", "devices"))
import layered  # noqa: E402
X50 = tuple(sorted(layered.members(G, "mt9681"), key=lambda c: c != "g0111"))   # g0111 first: the reference rows
rows = lambda f: [l for l in open(os.path.join(G, f), encoding="utf-8").read().splitlines() if l.strip() and not l.startswith("#")]
# each model's list is the one its registry entry names (its own folder, or its family's: vendors/xgimi/lines/rs30)
unbanned = lambda c: reg[c]["hal_unbanned"].split(":", 1)[1].replace("{codename}", c)
for c in X50[1:]:
    if rows(unbanned(c)) != rows("devices/g0111/research/unbanned_lumenprojector.tsv"):
        bad.append("the %s exceptions (%s) are not the g0111 rows" % (c, unbanned(c)))
# the one other list: the Z9X HB's vendor sleep step (2026-11-27, an earlier change: PowerManager 6 goToSleep(0, 0)),
# for its projector app only; every model of the line of the g0130 (the family folder its descriptor includes: the
# same projector app, gmpf HAL and stock xgimiPrepareSleep) names it in its own folder, row for row the g0130 list
fam = next(f for f in (layered.family_of(os.path.relpath(p, G)) for p in
                       layered.files(os.path.join(G, "devices", "g0130", "device.conf"))[1:]) if f)
LINE_MODELS = tuple(sorted(layered.members(G, fam), key=lambda c: c != "g0130"))   # g0130 first: the reference rows
SLEEP_APP = "vendors/xgimi/hal/aidl-gmpf"
sleep_entry = lambda c: "%s:devices/%s/research/unbanned_lumenprojector.tsv" % (SLEEP_APP, c)
for c in LINE_MODELS[1:]:
    if reg[c].get("hal_unbanned") != sleep_entry(c) or rows(unbanned(c)) != rows(unbanned("g0130")):
        bad.append("the %s exceptions (%s) are not the g0130 rows in its own folder" % (c, reg[c].get("hal_unbanned")))
for c, v in sorted(reg.items()):
    if c not in X50 and v.get("hal_unbanned") and not (c in LINE_MODELS and v["hal_unbanned"] == sleep_entry(c)):
        bad.append("%s has hal_unbanned %s" % (c, v["hal_unbanned"]))
    if c not in X50 and v.get("hal_check") == "aidl-table":
        for app, _ in check_hal.entries(v):
            if "--unbanned" in check_hal.command(G, v, app=os.path.join(G, app), app_rel=app) \
                    and not (c in LINE_MODELS and app == SLEEP_APP):
                bad.append("%s %s gets --unbanned" % (c, app))
# devices.py: a copy of the registry with a wrong entry must not load
t = tempfile.mkdtemp()
try:
    shutil.copytree(os.path.join(G, "devices"), os.path.join(t, "devices"))
    shutil.copytree(os.path.join(G, "vendors"), os.path.join(t, "vendors"))
    for a in ("apps/LumenProjector/host/activity", "apps/eyeguard", "apps/overlays/framework", "apps/live-installer",
              "vendors/xgimi/hal/aidl-gmpf"):
        if os.path.isdir(os.path.join(G, a)):
            os.makedirs(os.path.join(t, a), exist_ok=True)
    # which app a folder builds (devices.app_name: LumenProjector = apps/LumenProjector/host/activity)
    shutil.copy(os.path.join(G, "apps/app_dirs.tsv"), os.path.join(t, "apps/app_dirs.tsv"))
    conf = os.path.join(t, "vendors/xgimi/platforms/mt9681/mt9681.device.conf")
    sys.path.insert(0, os.path.join(G, "tools", "devices"))
    import layered
    base = open(layered.unfold(conf), encoding="utf-8").read()   # the family's descriptor as its own file in the copy
    for name, old, new, want in [
        ("eye guard entry", "hal_unbanned=apps/LumenProjector/host/activity:", "hal_unbanned=apps/eyeguard:", "the list must be"),
        ("not a HAL app", "hal_unbanned=apps/LumenProjector/host/activity:", "hal_unbanned=apps/overlays/framework:", "is not a HAL app"),
        ("other file name", "unbanned_lumenprojector.tsv", "unbanned_other.tsv", "the list must be")]:
        open(conf, "w", encoding="utf-8").write(base.replace(old, new, 1))
        errs = devices.validate(t)[0]
        if not any("hal_unbanned" in e and want in e for e in errs):
            bad.append("devices.py validate accepted the %s: %s" % (name, [e for e in errs if "hal_unbanned" in e]))
    open(conf, "w", encoding="utf-8").write(base)
    if any("hal_unbanned" in e for e in devices.validate(t)[0]):
        bad.append("devices.py validate refuses the real entry")
except Exception as e:
    bad.append("registry copy: %r" % e)
finally:
    shutil.rmtree(t, ignore_errors=True)
print("\n".join(bad) or "registry: OK")
sys.exit(1 if bad else 0)
PY
RC=$?; expect registry_menu_only 0 "registry: OK"

echo "check_aidl_hal_unban_test: $PASS passed, $FAIL failed"
[ "$FAIL" = 0 ]
