#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Google sign-in helper, runtime proof, step 1: ON for this boot only. Needs approval and an idle unit.
# Pushes the PROOF build of the library (debug switch, data in /data/local/tmp) and the data file to
# /data/local/tmp/gmsp, sets two NON-persistent properties (debug.lumen.gms_compat=1 and
# wrap.com.google.android.gms.unstable) and restarts only Google's DroidGuard process. No partition, no persist
# property, no Google data is touched. Undo: off.sh, or simply a reboot (both properties are gone after it).
#   sh on.sh SERIAL [KITDIR]        KITDIR holds liblumen_gmsprops.so (proof build) and gms_props.conf
set -eu
S=${1:?usage: on.sh ADB_SERIAL [KITDIR]}
K=${2:-$(cd "$(dirname "$0")" && pwd)}
A="adb -s $S"
for f in liblumen_gmsprops.so gms_props.conf; do [ -f "$K/$f" ] || { echo "no $K/$f" >&2; exit 2; }; done
# safety (lumen-os skill, device safety): nobody watching, no HDMI passthrough in front
focus=$($A shell dumpsys window | grep mCurrentFocus || true)
play=$($A shell dumpsys media_session | grep -E 'state=(PlaybackState \{state=)?(PLAYING\(3\)|PAUSED\(2\)|3)' || true)
echo "focus: $focus"
case "$focus" in *Passthrough*|*xgimiru.player*|*lampa*|*kinopoisk*|*youtube*) echo "STOP: a player or HDMI in front" >&2; exit 3 ;; esac
[ -z "$play" ] || { echo "STOP: playback active: $play" >&2; exit 3; }
$A root > /dev/null; sleep 3; $A wait-for-device
[ "$($A shell getprop ro.debuggable)" = 1 ] || { echo "STOP: not a debuggable image" >&2; exit 3; }
$A shell 'mkdir -p /data/local/tmp/gmsp && chmod 755 /data/local/tmp/gmsp'
$A push "$K/liblumen_gmsprops.so" /data/local/tmp/gmsp/liblumen_gmsprops.so > /dev/null
$A push "$K/gms_props.conf" /data/local/tmp/gmsp/gms_props.conf > /dev/null
$A shell 'chmod 644 /data/local/tmp/gmsp/*; ls -l /data/local/tmp/gmsp'
$A shell 'setprop debug.lumen.gms_compat 1 && setprop wrap.com.google.android.gms.unstable LD_PRELOAD=/data/local/tmp/gmsp/liblumen_gmsprops.so'
$A shell 'pkill -f "^com.google.android.gms.unstable$" || true'
$A logcat -c
echo "ON for this boot. Now: open Play Store > Settings > General > Developer options > Check integrity (or the remote"
echo "check from the phone), then Settings > Accounts > Add account. Then: sh check.sh $S ; sh off.sh $S"
echo "Log during the attempt: adb -s $S logcat -v time | grep -E 'LumenGmsProps|Auth|DroidGuard|GLS|Integrity'"
