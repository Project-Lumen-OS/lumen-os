#!/bin/bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Emulator check of the automatic switch tip (PlugTip, PlugTipWindow) on a running Android TV emulator (never a
# projector):
#   bash apps/LumenTvInput/test/emu/run.sh SERIAL OUT APK [LOCALES]        (default LOCALES "ru-RU ar-EG")
# APK = plugtipcheck.apk of test/emu/build.sh. A screen below the tip (Below) logs every key it gets; the tip's switch
# is a log line. Key cases in English: Back cancels on its UP after its own DOWN, a lone Back UP (its DOWN went to the
# screen below) does not, OK and the D-pad are not taken and reach nothing below, HOME cancels, volume still changes the
# volume, a newer plug replaces the tip, the "Switch canceled" card stays 3 s and takes no key. Then the tip and the
# card per locale as screens. Verdicts in OUT/RESULT.txt, screens in OUT/<locale>/*.png.
# Env: ADB (adb). The lone Back UP comes from a uinput remote of the check (the adb shell user may use /dev/uinput).
set -u
# an emulator suite: without a serial it is skipped (exit 77, tools/arch/suites.sh reports SKIP), never red
[ -n "${1:-}" ] || { echo "SKIP: an emulator check, give the serial of an emulator: bash $0 SERIAL OUT APK [LOCALES]"; exit 77; }
S=$1; O=${2:?out}; APK=${3:?apk}; LOCALES=${4:-"ru-RU ar-EG"}
mkdir -p "$O"; O=$(cd "$O" && pwd)
A="${ADB:-adb} -s $S"
R=$O/RESULT.txt; : > "$R"
PKG=org.lumen.plugtipcheck
ID=org.lumen.tvinput/.HdmiInputService
bad=0
say() { echo "$*" | tee -a "$R"; }
ok() { if [ "$2" = 1 ]; then say "ok   $1"; else say "FAIL $1"; bad=1; fi; }

[ "$($A shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] || { say "FAIL $S has not booted"; exit 1; }
$A shell settings put global hidden_api_policy 1
$A shell settings put global verifier_verify_adb_installs 0
$A uninstall $PKG > /dev/null 2>&1
$A install -r "$APK" > "$O/install.log" 2>&1 || { say "FAIL install"; cat "$O/install.log"; exit 1; }
$A shell appops set $PKG SYSTEM_ALERT_WINDOW allow
$A shell appops set $PKG WRITE_SETTINGS allow
$A shell pm grant $PKG android.permission.CHANGE_CONFIGURATION
$A shell cmd media_session volume --stream 3 --set 5 > /dev/null 2>&1

since() { $A shell "date '+%m-%d %H:%M:%S.000'" | tr -d '\r'; }
logs() { $A shell "logcat -d -v epoch -T '$1' -s PlugTipCheck:I Z9xPlugTip:I" | tr -d '\r' | tee -a "$O/cases.log"; echo "----" >> "$O/cases.log"; }
show() { $A shell am broadcast -n $PKG/.Ctl --es how show --es id "$1" > /dev/null; }
key() { $A shell input keyevent "$1"; }
focus() { $A shell dumpsys window | grep -c 'mCurrentFocus=Window{[0-9a-f]* u0 LumenPlugTip}'; }
tipwin() { $A shell dumpsys window windows | grep -c 'Window #[0-9]* Window{[0-9a-f]* u0 LumenPlugTip}'; }
vol() { $A shell cmd media_session volume --stream 3 --get 2>/dev/null | sed -n 's/.*volume is \([0-9]*\) in range.*/\1/p'; }
below() { $A shell am start -W -n $PKG/.Below > /dev/null; sleep 1.5; }
has() { grep -q -- "$2" <<< "$1" && echo 1 || echo 0; }
# seconds between the first lines that hold $2 and $3 (regex) in the log $1 (epoch format), -1 when one is missing
gap() { LOGTXT="$1" python3 - "$2" "$3" <<'PY'
import os, re, sys
a, b = re.compile(sys.argv[1]), re.compile(sys.argv[2])
ta = tb = None
for line in os.environ["LOGTXT"].splitlines():
    f = line.split()
    if not f:
        continue
    if ta is None and a.search(line):
        ta = float(f[0])
    elif ta is not None and tb is None and b.search(line):
        tb = float(f[0])
print("%.2f" % (tb - ta) if ta is not None and tb is not None else "-1")
PY
}
near() { awk -v g="$1" -v want="$2" 'BEGIN { exit !(g >= want - 0.3 && g <= want + 0.5) }' && echo 1 || echo 0; }
# a remote of our own through /dev/uinput (the shell user's uhid group; `input keyevent` cannot split a key): reads
# "down CODE", "up CODE" (Linux key codes), "sleep S" and "sh ARGS" (adb shell) lines on stdin
ukey() { python3 -c '
import json, subprocess, sys, time
adb, serial = sys.argv[1].split(), sys.argv[2]
p = subprocess.Popen(adb + ["-s", serial, "shell", "uinput", "-"], stdin=subprocess.PIPE, text=True)
def cmd(o):
    p.stdin.write(json.dumps(o) + "\n")
    p.stdin.flush()
cmd({"id": 1, "command": "register", "name": "Lumen check remote", "vid": 6353, "pid": 44289, "bus": "usb",
     "configuration": [{"type": 100, "data": [1]}, {"type": 101, "data": [158, 28]}]})
time.sleep(2)
for line in sys.stdin:
    a = line.split()
    if not a:
        continue
    if a[0] in ("down", "up"):
        cmd({"id": 1, "command": "inject", "events": [1, int(a[1]), 1 if a[0] == "down" else 0, 0, 0, 0]})
    elif a[0] == "sleep":
        time.sleep(float(a[1]))
    elif a[0] == "sh":
        subprocess.run(adb + ["-s", serial, "shell"] + a[1:], stdout=subprocess.DEVNULL)
time.sleep(0.3)
p.stdin.close()
p.wait()
' "${ADB:-adb}" "$S"; }

$A shell am broadcast -n $PKG/.Ctl --es how locale --es l en-US > /dev/null; sleep 4
$A shell am force-stop $PKG; below

# 1. Back: DOWN and UP on the tip -> cancelled, the card for 3 s without the keys, no switch; nothing below
t0=$(since); show HW1; sleep 1
f1=$(focus); key BACK; sleep 0.6
f2=$(focus); w2=$(tipwin); $A exec-out screencap -p > "$O/en_card.png"
key DPAD_DOWN; sleep 2.2; w3=$(tipwin); sleep 1.3; w4=$(tipwin); sleep 1
L=$(logs "$t0")
ok "Back: the tip has the focus while it is up" "$f1"
ok "Back: cancelled on its UP" "$(has "$L" 'cancelled (Back)')"
ok "Back: no switch" "$(( $(has "$L" 'SWITCH') == 0 ))"
ok "Back: no Back reaches the screen below" "$(( $(has "$L" 'BELOW key 4 ') == 0 ))"
ok "card: up after the cancel, without the focus" "$(( w2 == 1 && f2 == 0 ))"
ok "card: a key during the card goes to the screen below" "$(has "$L" 'BELOW key 20 0')"
ok "card: still up 2.8 s after the cancel" "$w3"
ok "card: gone 4.1 s after the cancel" "$(( w4 == 0 ))"

# 2. a lone Back UP: its DOWN went to the screen below before the tip -> no cancel, the switch after 3 s, and the
#    screen below keeps running (its Back was cancelled by the focus change, not pressed)
below
t0=$(since)
printf 'down 158\nsleep 0.4\nsh am broadcast -n %s/.Ctl --es how show --es id HW1\nsleep 1\nup 158\nsleep 3\n' "$PKG" | ukey
L=$(logs "$t0")
ok "lone Back UP: the DOWN went to the screen below" "$(has "$L" 'BELOW key 4 0')"
ok "lone Back UP: the tip got the UP and ignored it (the Lumen key rule)" "$(has "$L" 'Back up without its down: ignored')"
ok "lone Back UP: no cancel" "$(( $(has "$L" 'cancelled') == 0 ))"
ok "lone Back UP: the switch at 3 s" "$(near "$(gap "$L" 'tip for' 'SWITCH ')" 3.0)"
ok "lone Back UP: the screen below was not closed by it" "$(( $(has "$L" 'BELOW paused') == 0 ))"
$A shell am force-stop $PKG; below

# 3. OK and the D-pad: not taken by the tip, nothing reaches the screen below, the switch at 3 s
t0=$(since); show HW1; sleep 0.8
key DPAD_CENTER; key DPAD_UP; key DPAD_LEFT; f3=$(focus); sleep 3
L=$(logs "$t0")
ok "OK / D-pad: the tip keeps the focus" "$f3"
ok "OK / D-pad: nothing reaches the screen below" "$(( $(has "$L" 'BELOW key 23 ') + $(has "$L" 'BELOW key 19 ') + $(has "$L" 'BELOW key 21 ') == 0 ))"
ok "OK / D-pad: no cancel" "$(( $(has "$L" 'cancelled') == 0 ))"
ok "OK / D-pad: the switch at 3 s" "$(near "$(gap "$L" 'tip for' 'SWITCH ')" 3.0)"

# 4. volume: the system still changes it during the tip, the tip stays
v0=$(vol); t0=$(since); show HW1; sleep 0.8; key VOLUME_UP; sleep 0.5; v1=$(vol); sleep 3
L=$(logs "$t0")
say "info volume $v0 -> $v1"
ok "volume: VOLUME_UP changes the volume during the tip" "$(( ${v1:-0} > ${v0:-99} ))"
ok "volume: no cancel, the switch" "$(( $(has "$L" 'cancelled') == 0 && $(has "$L" 'SWITCH ') == 1 ))"
$A shell cmd media_session volume --stream 3 --set 5 > /dev/null 2>&1

# 5. HOME: cancelled (homekey), no switch
t0=$(since); show HW1; sleep 1; key HOME; sleep 4
L=$(logs "$t0")
ok "HOME: cancelled (homekey)" "$(has "$L" 'cancelled (homekey)')"
ok "HOME: no switch" "$(( $(has "$L" 'SWITCH') == 0 ))"
below

# 6. a newer plug replaces the tip: only the newer input opens, 3 s after its own tip
t0=$(since); show HW1; sleep 1.5; show HW2; sleep 4
L=$(logs "$t0")
ok "newer plug: no switch to HDMI 1" "$(( $(has "$L" 'SWITCH .*HW1') == 0 ))"
ok "newer plug: the switch to HDMI 2" "$(has "$L" "SWITCH $ID/HW2")"
ok "newer plug: 3 s after its own tip" "$(near "$(gap "$L" 'tip for .*HW2' 'SWITCH ')" 3.0)"

# 7. the tip and the card in each locale (screens)
for L in $LOCALES; do
  D=$O/$L; mkdir -p "$D"
  $A shell am broadcast -n $PKG/.Ctl --es how locale --es l "$L" > /dev/null; sleep 5
  $A shell am force-stop $PKG; below
  show HW1; sleep 1; $A exec-out screencap -p > "$D/1_tip.png"
  key BACK; sleep 0.8; $A exec-out screencap -p > "$D/2_cancelled.png"; sleep 3
  say "info $L: $D/1_tip.png, $D/2_cancelled.png"
done
$A shell am broadcast -n $PKG/.Ctl --es how locale --es l en-US > /dev/null

[ $bad = 0 ] && say "PlugTip emulator check: GREEN" || say "PlugTip emulator check: RED"
exit $bad
