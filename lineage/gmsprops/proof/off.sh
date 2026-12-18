#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Google sign-in helper, runtime proof, step 2: OFF. Clears the two non-persistent properties, restarts DroidGuard
# without the library, removes /data/local/tmp/gmsp and gives adbd its normal state back. A reboot does the same
# for the properties. Never clears any Google data.
#   sh off.sh SERIAL
set -u
S=${1:?usage: off.sh ADB_SERIAL}
A="adb -s $S"
$A root > /dev/null 2>&1; sleep 3; $A wait-for-device
$A shell 'setprop wrap.com.google.android.gms.unstable ""; setprop debug.lumen.gms_compat ""'
$A shell 'pkill -f "^com.google.android.gms.unstable$"; rm -rf /data/local/tmp/gmsp'
$A shell 'echo "wrap=[$(getprop wrap.com.google.android.gms.unstable)] debug=[$(getprop debug.lumen.gms_compat)]"; ls /data/local/tmp/gmsp 2>&1 | head -1'
$A unroot > /dev/null 2>&1
echo "OFF."
