#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Host test of vendors/xgimi/image/vendor_fast_connect.rc (the stock USB fast connect of the Wi-Fi and Bluetooth dongle
# once more after the boot) and of its staging in the HB recipe. Stock facts: fast_connect_stock.tsv next to this file.
# A small model of init runs the boot as the HB logs show it (fast_connect, then the firmware load that plugs the
# dongle in again as a new USB device, then boot completed) and checks which USB device ends with persist 1.
#   sh vendors/xgimi/image/test/vendor_fast_connect_test.sh [RC [STEPS]]   (mutants: vendor_fast_connect_mutate.sh)
set -u
G=$(cd "$(dirname "$0")/../../../.." && pwd)
RC=${1:-$G/vendors/xgimi/image/vendor_fast_connect.rc}
STEPS=${2:-$G/devices/g0130/image/steps.tsv}
FACTS=$G/vendors/xgimi/image/test/fast_connect_stock.tsv
PASS=0
FAIL=0
ok() { PASS=$((PASS + 1)); }
bad() { FAIL=$((FAIL + 1)); echo "FAIL $*"; }
check() { if eval "$2"; then ok; else bad "$1: $2"; fi; }
fact() { awk -F '\t' -v k="$1" '$1 == k { print $2; exit }' "$FACTS"; }

SVC=$(fact service)
check "stock fact: the vendor service name" "[ '$SVC' = fast_connect ]"
check "stock fact: G0148 marks the AIC combo fast connect" "fact g0148_aic | grep -q '368b:8d91 368b:8d90 wlan_fast_connect=1'"

# ---- the rc as init reads it: trigger -> commands (comments and blank lines dropped)
BLOCKS=$(awk '/^[ \t]*#/ || /^[ \t]*$/ { next } /^on / { t = $0; next } { sub(/^[ \t]+/, ""); print t "|" $0 }' "$RC")
check "exactly one command in the rc" "[ \$(printf '%s\n' \"\$BLOCKS\" | grep -c .) -eq 1 ]"
check "the vendor service starts again once the boot completed" \
  "printf '%s\n' \"\$BLOCKS\" | grep -qx 'on property:sys.boot_completed=1|start $SVC'"
check "no service of our own, no vendor file written" "! grep -q -E '^(service|import)|^[ \t]+(write|mount|copy|exec|restart|stop) ' '$RC'"

# ---- a model of the boot (times of a user report start-0): USB devices are port:id:persist; fast_connect writes persist 1
# on every present device that fast_connect_stock.tsv marks, as the stock code does; the firmware load replaces the
# 8d90 device by a new 8d91 device with the kernel default 0
MARKED=$(fact g0148_aic | sed 's/ wlan_fast_connect=1//')
usb='3-1:368b:8d90:0 1-2:05e3:0610:1'
fast_connect() {
  out=''
  for d in $usb; do
    id=${d#*:}; id=${id%:*}
    case " $MARKED " in *" $id "*) d=${d%:*}:1 ;; esac
    out="$out $d"
  done
  usb=${out# }
}
firmware_load() { usb=$(printf '%s\n' $usb | sed 's/^3-1:368b:8d90:[01]$/3-1:368b:8d91:0/' | tr '\n' ' '); usb=${usb% }; }
# init: the actions of the rc for one property change (only what this rc asks for, the rest of init is not modelled)
init_prop() {
  printf '%s\n' "$BLOCKS" | while IFS='|' read -r trig cmd; do
    [ "$trig" = "on property:$1" ] && echo "$cmd"
  done
}
fast_connect                      # class main, 22.6 s
firmware_load                     # wlan_dongle_detect, 23.05-25.05 s
check "without the rc the final dongle has persist 0 (the reports)" "printf '%s\n' $usb | grep -qx '3-1:368b:8d91:0'"
for c in $(init_prop sys.boot_completed=1 | tr ' ' '#'); do
  [ "$c" = "start#$SVC" ] && fast_connect
done
check "after boot the final dongle has persist 1" "printf '%s\n' $usb | grep -qx '3-1:368b:8d91:1'"
check "a hub keeps its own persist" "printf '%s\n' $usb | grep -qx '1-2:05e3:0610:1'"
check "nothing before the boot completed" "[ -z \"\$(init_prop sys.boot_completed=0)\" ]"

# ---- staging in the HB recipe (the image of G0130, G0118 and G0148)
check "HB recipe needs the rc" "grep -qx 'lumen	need	vendor_fast_connect.rc' '$STEPS'"
check "HB recipe guards the start line" "grep -qx 'lumen	line	vendor_fast_connect.rc	    start fast_connect' '$STEPS'"
check "HB recipe installs it as a system init file" \
  "grep -qx 'lumen	install	0644	vendor_fast_connect.rc	{sys}/etc/init/vendor_fast_connect.rc' '$STEPS'"
check "the rc exists where the recipes find vendor files" "[ -f '$G/vendors/xgimi/image/vendor_fast_connect.rc' ]"

echo "vendor_fast_connect: $PASS passed, $FAIL failed"
[ "$FAIL" -eq 0 ]
