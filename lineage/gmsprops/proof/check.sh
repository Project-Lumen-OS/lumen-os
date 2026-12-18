#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Google sign-in helper, runtime proof, step 0: READ ONLY. What Google decided for this unit's Google ID, and
# whether the helper is active. Changes nothing (adb root is undone at the end).
#   sh check.sh SERIAL            e.g. sh check.sh 192.0.2.50:5555
set -u
S=${1:?usage: check.sh ADB_SERIAL}
A="adb -s $S"
echo "== build and switch"
$A shell 'getprop ro.build.fingerprint; echo "gapps=$(getprop sys.z9x.gapps) gms_compat=$(getprop persist.sys.lumen.gms_compat) debug=$(getprop debug.lumen.gms_compat)"; echo "wrap=[$(getprop wrap.com.google.android.gms.unstable)]"'
echo "== accounts"
$A shell dumpsys account | grep -E "Accounts:|Account \{" | head -5
echo "== GMS compliance broker (Google's current verdict for this unit)"
$A shell dumpsys activity service com.google.android.gms/.chimera.PersistentBoundBrokerService 2>/dev/null |
    grep -i -E "complian|provisional|shouldAllow|uncertif" | head -20
echo "== Google ID and Google's uncertified status (needs adb root on this userdebug image, undone below)"
$A root > /dev/null 2>&1; sleep 3; $A wait-for-device
for db in /data/data/com.google.android.gsf/databases/gservices.db /data/data/com.google.android.gms/databases/gservices.db; do
    $A shell "[ -f $db ] && echo $db && sqlite3 $db \"select name, value from main where name in ('android_id','uncertified_status','uncertified_status_expiration_time_ms'); select 'override', name, value from overrides where name like 'uncertified%';\"" 2>/dev/null
done
$A shell 'p=$(pidof com.google.android.gms.unstable); echo "droidguard pid=${p:-none}"; [ -n "$p" ] && grep -c gmsprops /proc/$p/maps'
$A logcat -d -s LumenGmsProps | tail -3
$A unroot > /dev/null 2>&1
echo "== done (read only). uncertified_status: 1 allowed, 2 allowed until the expiry time, 3 blocked, 0/none not sent yet"
