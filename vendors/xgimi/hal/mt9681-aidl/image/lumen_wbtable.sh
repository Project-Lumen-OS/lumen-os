#!/system/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Lumen laser table copy (/system/etc/lumen/lumen_wbtable.sh 0755, run once per boot by lumen_wbtable.rc as root).
# The option "Allow lowering brightness at F5.5 and F7" (org.lumen.projector UnitLaserTables, system uid) cannot open
# the vendor's tables: /mnt/vendor/xgimisps/whitebalance is 0700 root. This script only READS vendor files and writes
# copies into /dev/lumen_wb (tmpfs), so the app can work out how far each unit may lower the light:
#   wbElecsEN_LENS_THREE_SEG_*.json  the tables the vendor pre-generated from this unit's factory calibration
#   aperture.ini                     /mnt/vendor/xgimiconfig/<model>/aperture/aperture.ini (zoom segments, iris steps)
#   WbOtaElectric.json               /mnt/vendor/xgimiconfig/<model>/whitebalance/ (an OTA current over a table entry)
#   done                             written last: the copy is complete
# Nothing else: no vendor write, no vendor call. A missing aperture.ini, a file above MAX bytes, a link or more than
# MAX_FILES tables leave no "done", and the app then keeps the stock lock.
# mksh + toybox only.

# R is empty on the device (init gives services a clean environment); the host test sets it.
R=${LUMEN_WB_ROOT:-}
SRC=$R/mnt/vendor/xgimisps/whitebalance
OUT=$R/dev/lumen_wb
MAX=1048576
MAX_FILES=200

rm -rf "$OUT"
mkdir -p "$OUT" || exit 0
chmod 0750 "$OUT"
chown root:system "$OUT" 2>/dev/null

model=$(getprop ro.boot.xgimi.modelname)
case "$model" in ''|*[!A-Z0-9]*) exit 0 ;; esac
CFG=$R/mnt/vendor/xgimiconfig/$model

# put FILE NAME: a plain file up to MAX bytes copied as NAME (0640 root:system); a missing optional file is fine
put() {
  [ -e "$1" ] || return 0
  [ -f "$1" ] && [ ! -L "$1" ] || return 1
  [ "$(( $(wc -c < "$1") ))" -le "$MAX" ] || return 1
  cat "$1" > "$OUT/$2" || return 1
  chmod 0640 "$OUT/$2"
  chown root:system "$OUT/$2" 2>/dev/null
  return 0
}

[ -f "$CFG/aperture/aperture.ini" ] || exit 0
put "$CFG/aperture/aperture.ini" aperture.ini || exit 0
put "$CFG/whitebalance/WbOtaElectric.json" WbOtaElectric.json || exit 0
n=0
for f in "$SRC"/wbElecsEN_LENS_THREE_SEG_*.json; do
  [ -e "$f" ] || continue
  n=$((n + 1))
  [ "$n" -le "$MAX_FILES" ] || exit 0
  put "$f" "${f##*/}" || exit 0
done
[ "$n" -gt 0 ] || exit 0
echo ok > "$OUT/done"
chmod 0640 "$OUT/done"
chown root:system "$OUT/done" 2>/dev/null
exit 0
