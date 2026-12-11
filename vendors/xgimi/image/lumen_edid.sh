#!/system/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Lumen EDID bridge (/system/etc/lumen/lumen_edid.sh 0755, started by lumen_edid.rc as a root oneshot).
# The vendor HAL reads each HDMI input's EDID from /mnt/vendor/xgimiconfig/<model>/tv/<name>_<port>.bin whenever it
# writes that input's EDID index (research/devices/g0111/X50_EDID_STOCK.md); Lumen Core's hdmi_audio (lumen-core
# HdmiAudioCap) puts copies there that say LPCM 5.1 or 7.1. The app (system uid) cannot mount; it asks here:
#   sys.lumen.edid.req = "VERB-token"   VERB = stock | bind | unbind
#   sys.lumen.edid.done = "VERB-token STATUS"   STATUS = ok [N|was] | none | refused | failed
# stock   copy every stock edid*_[1-4].bin of this model to /dev/lumen_edid/stock (0640 root:system). Never while a
#         bind is up (the path then shows a copy): the stock copies of before the bind stay.
# bind    every file in /dev/lumen_edid/new must be a stock name with the stock size, differ from it in at most 5 bytes,
#         none in the base block (bytes 1..128): the LPCM descriptor, the speaker allocation and a checksum. Then the
#         copies go into a tmpfs of their own (read-only, the vendor file's SELinux label), each bound read-only over
#         the real path of its vendor file. Any failure: everything unbound, "failed". A bad file: nothing, "refused".
# unbind  every bind and the tmpfs away ("ok was" when there was a bind).
# Nothing else: no vendor write, no vendor call. mksh + toybox only.

# R is empty on the device (init gives services a clean environment); the host test sets it.
R=${LUMEN_EDID_ROOT:-}
D=$R/dev/lumen_edid
M=$R/mnt/lumen_edid
LIST=$D/bound.txt
MAX_DIFF=5
MODELS=" G0111 G0100 H0061 H0062 H0063 G0155 G0170 G0171 G0169 G0114 G0115 G0124 G0125 G0104 G0109 G0110 "

req=$(getprop sys.lumen.edid.req)
case "$req" in ''|*[!0-9a-z-]*) exit 0 ;; esac
[ "${#req}" -le 32 ] || exit 0
verb=${req%%-*}

answer() {
  setprop sys.lumen.edid.done "$req $1"
  exit 0
}

model=$(getprop ro.boot.xgimi.modelname)
case "$MODELS" in *" $model "*) ;; *) answer refused ;; esac
TV=$R/mnt/vendor/xgimiconfig/$model/tv
[ -d "$TV" ] || answer none

edid_name() {
  case "$1" in edid*_[1-4].bin) ;; *) return 1 ;; esac
  case "$1" in *[!a-z0-9_.]*) return 1 ;; esac
  return 0
}

unbind_all() {
  was=0
  if [ -s "$LIST" ]; then
    while IFS= read -r t; do
      [ -n "$t" ] && umount -l "$t" 2>/dev/null
      was=1
    done < "$LIST"
  fi
  rm -f "$LIST"
  grep -q " $M " "$R/proc/mounts" 2>/dev/null && { umount -l "$M" 2>/dev/null; was=1; }
  return 0
}

case "$verb" in
  stock)
    [ -s "$LIST" ] && { n=$(ls "$D/stock" 2>/dev/null | wc -l); [ "$n" -gt 0 ] && answer "ok $n"; answer none; }
    rm -rf "$D/stock"
    mkdir -p "$D/stock" || answer failed
    chmod 0750 "$D/stock"
    chown root:system "$D/stock" 2>/dev/null
    n=0
    for f in "$TV"/edid*_[1-4].bin; do
      [ -f "$f" ] || continue
      name=${f##*/}
      edid_name "$name" || continue
      size=$(wc -c < "$f")
      [ "$size" -ge 256 ] && [ "$size" -le 512 ] && [ $((size % 128)) -eq 0 ] || continue
      cat "$f" > "$D/stock/$name" || answer failed
      chmod 0640 "$D/stock/$name"
      chown root:system "$D/stock/$name" 2>/dev/null
      n=$((n + 1))
    done
    [ "$n" -gt 0 ] || answer none
    answer "ok $n"
    ;;
  bind)
    n=0
    for f in "$D/new"/*; do
      [ -f "$f" ] || continue
      name=${f##*/}
      edid_name "$name" || answer refused
      s=$D/stock/$name
      [ -f "$s" ] && [ -f "$TV/$name" ] || answer refused
      [ "$(wc -c < "$f")" -eq "$(wc -c < "$s")" ] || answer refused
      diffs=$(cmp -l "$s" "$f" 2>/dev/null | wc -l)
      [ "$diffs" -le "$MAX_DIFF" ] || answer refused
      low=$(cmp -l "$s" "$f" 2>/dev/null | while read -r off a b; do [ "$off" -le 128 ] && echo x; done | wc -l)
      [ "$low" -eq 0 ] || answer refused
      n=$((n + 1))
    done
    [ "$n" -gt 0 ] || answer refused
    unbind_all
    mkdir -p "$M" || answer failed
    mount -t tmpfs -o mode=0755,size=64k lumen_edid "$M" || answer failed
    : > "$LIST"
    for f in "$D/new"/*; do
      name=${f##*/}
      t=$(readlink -f "$TV/$name")
      [ -n "$t" ] && [ -f "$t" ] || { unbind_all; answer failed; }
      cat "$f" > "$M/$name" && chmod 0644 "$M/$name" || { unbind_all; answer failed; }
      label=$(ls -Z "$t" 2>/dev/null | cut -d' ' -f1)
      case "$label" in u:object_r:*) chcon "$label" "$M/$name" 2>/dev/null ;; esac
    done
    mount -o remount,ro "$M" || { unbind_all; answer failed; }
    for f in "$D/new"/*; do
      name=${f##*/}
      t=$(readlink -f "$TV/$name")
      mount -o bind,ro "$M/$name" "$t" || { unbind_all; answer failed; }
      echo "$t" >> "$LIST"
    done
    chmod 0600 "$LIST"
    answer "ok $n"
    ;;
  unbind)
    unbind_all
    [ "$was" -eq 1 ] && answer "ok was"
    answer ok
    ;;
  *)
    answer refused
    ;;
esac
