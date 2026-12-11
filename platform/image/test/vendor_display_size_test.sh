#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Host test of platform/image/vendor_display_size.rc: what vendor.display-size the vendor composer reads ('late-fs')
# on a model's image, by an init model of the actions that touch it: the build.prop values, the rc files in init's
# parse order (/system/etc/init, then /product/etc/init, file names sorted), the boot triggers early-init, init,
# early-fs, fs, post-fs, late-fs, 'on <trigger> && property:K=V' (V '*' = any value), setprop with ${K} and ${K:-D}
# (a missing ${K} fails the command, as in init), and the base's 'exec ... lumen_uires.sh fs', which publishes the
# 1080p row on every image (kill switch ro.lumen.uires.allow=0: lumen_uires.sh 'fs'). The rc files of a model: the base
# rc (devices/g0082/image/lumen_uires/init.lineage.atv.scaling.rc) plus every .rc its model_steps.tsv places under
# {sys}/etc/init, found by name in the overlays of its model.toml.
#   sh platform/image/test/vendor_display_size_test.sh [ROOT]
# Cases: KD11CN with its stock vendor value (3840x2160, /vendor/build.prop:196 of 1.1.52.6) keeps it; the same image
# with a vendor that sets 1920x1080 or nothing gets 1920x1080 (the base's value); a model without the rc (g0111) keeps
# the base's value. Then the mutants of the rc and of the model rows: each must turn it red.
set -u
G=${1:-$(cd "$(dirname "$0")/../../.." && pwd)}
T=$(mktemp -d "${TMPDIR:-/tmp}/vdsize.XXXXXX")
case "$T" in *[!A-Za-z0-9._/-]*) echo "temp dir path has unusual characters: $T"; exit 1 ;; esac
trap 'rm -rf "$T"' EXIT
PASS=0
FAIL=0
BASE_RC=$G/devices/g0082/image/lumen_uires/init.lineage.atv.scaling.rc

# rcs CODE ROOT: the rc files of the model's image as "PARTITION PATH" lines in init's parse order
rcs() {
  steps=$2/devices/$1/image/model_steps.tsv
  [ -f "$steps" ] || steps=/dev/null
  awk -F'\t' '$2 == "place" && $4 ~ /^\{sys\}\/etc\/init\/[^\/]+\.rc$/ { print $3 }' "$steps" | sort | while read -r f; do
    p=$(tr "' " '\n\n' < "$2/devices/$1/model.toml" | grep -E "(^|/)$f\$" | head -1)
    [ -n "$p" ] && [ -f "$2/$p" ] && echo "system $2/$p"
  done
  echo "product $BASE_RC"
}

# boot PROPS RCLIST: the value of vendor.display-size when 'late-fs' starts the composer ("<unset>" if none)
boot() {
  awk -v props="$1" -v list="$2" '
    function expand(s,   out, m, k, d, i, j) {
      out = ""
      while ((i = index(s, "${")) > 0) {
        j = index(substr(s, i), "}"); if (j == 0) return s
        m = substr(s, i + 2, j - 3); d = ""; k = m
        if ((p = index(m, ":-")) > 0) { k = substr(m, 1, p - 1); d = substr(m, p + 2) }
        if (k in P && P[k] != "") v = P[k]
        else if (p > 0) v = d
        else { FAILED = 1; return "" }
        out = out substr(s, 1, i - 1) v; s = substr(s, i + j)
      }
      return out s
    }
    BEGIN {
      while ((getline l < props) > 0) if (l ~ /=/) { k = l; sub(/=.*/, "", k); v = l; sub(/^[^=]*=/, "", v); P[k] = v }
      n = 0
      while ((getline l < list) > 0) {
        split(l, a, " "); f = a[2]; sec = 0
        while ((getline r < f) > 0) {
          sub(/^[ \t]+/, "", r); if (r == "" || r ~ /^#/) continue
          if (r ~ /^on /) { n++; sec = n; HEAD[n] = substr(r, 4); CMDS[n] = ""; continue }
          if (r ~ /^(service|import) /) { sec = 0; continue }
          if (sec) CMDS[sec] = CMDS[sec] r "\n"
        }
        close(f)
      }
      split("early-init init early-fs fs post-fs late-fs", TR, " ")
      for (t = 1; t <= 6; t++) for (s = 1; s <= n; s++) {
        c = split(HEAD[s], w, /[ \t]*&&[ \t]*/); if (w[1] != TR[t]) continue
        ok = 1
        for (q = 2; q <= c; q++) {
          if (w[q] !~ /^property:/) { ok = 0; break }
          kv = substr(w[q], 10); k = kv; sub(/=.*/, "", k); v = kv; sub(/^[^=]*=/, "", v)
          if (!(k in P) || P[k] == "" || (v != "*" && P[k] != v)) { ok = 0; break }
        }
        if (!ok) continue
        m = split(CMDS[s], L, "\n")
        for (i = 1; i <= m; i++) {
          if (L[i] ~ /^setprop /) {
            split(L[i], x, /[ \t]+/); FAILED = 0; val = expand(x[3])
            if (!FAILED && !(x[2] ~ /^ro\./ && (x[2] in P) && P[x[2]] != "")) P[x[2]] = val
          } else if (L[i] ~ /^exec .*lumen_uires\.sh fs$/) {
            P["sys.lumen.ui_res.display_size"] = "1920x1080"; P["sys.lumen.ui_res.resize_fb"] = "1"
            P["sys.lumen.ui_res.size_override"] = "1920,1080"
          }
        }
      }
      print (("vendor.display-size" in P) && P["vendor.display-size"] != "") ? P["vendor.display-size"] : "<unset>"
    }'
}

# expect NAME CODE ROOT VENDOR_VALUE WANT
expect() {
  rcs "$2" "$3" > "$T/list"
  if [ -n "$4" ]; then echo "vendor.display-size=$4" > "$T/props"; else : > "$T/props"; fi
  got=$(boot "$T/props" "$T/list")
  if [ "$got" = "$5" ]; then PASS=$((PASS + 1)); else FAIL=$((FAIL + 1)); echo "FAIL $1: vendor.display-size $got, want $5"; fi
}

cases() {  # ROOT: the cases on that tree; prints nothing when all pass
  FAIL=0
  expect "kd11cn keeps its stock vendor value" kd11cn "$1" 3840x2160 3840x2160
  expect "a vendor value of 1920x1080 stays" kd11cn "$1" 1920x1080 1920x1080
  expect "no vendor value: the base's" kd11cn "$1" "" 1920x1080
  expect "a model without the rc: the base's" g0111 "$1" 3840x2160 1920x1080
  return $FAIL
}

cases "$G" || { echo "vendor_display_size: $PASS passed, $FAIL failed"; exit 1; }

# mutants: a copy of the files they change in a tree of links, each must make cases() red
M=$T/m
mutant() {  # NAME FILE SED-EXPRESSION
  rm -rf "$M"; mkdir -p "$M/devices" "$M/platform/image" "$M/devices/kd11cn/image"
  for e in "$G"/devices/*; do b=${e##*/}; [ "$b" = kd11cn ] || ln -s "$e" "$M/devices/$b"; done
  for e in "$G"/devices/kd11cn/*; do b=${e##*/}; [ "$b" = image ] || ln -s "$e" "$M/devices/kd11cn/$b"; done
  for e in "$G"/devices/kd11cn/image/*; do ln -s "$e" "$M/devices/kd11cn/image/${e##*/}"; done
  for e in "$G"/platform/image/*; do ln -s "$e" "$M/platform/image/${e##*/}"; done
  ln -s "$G/vendors" "$M/vendors"
  rm -f "$M/$2"; sed -e "$3" "$G/$2" > "$M/$2"
  if cmp -s "$G/$2" "$M/$2"; then FAIL=$((FAIL + 1)); echo "FAIL mutant '$1' changes nothing (stale pattern)"; return; fi
  if (cases "$M" >/dev/null); then FAIL=$((FAIL + 1)); echo "FAIL mutant '$1' survives"; else PASS=$((PASS + 1)); fi
}
R=platform/image/vendor_display_size.rc
S=devices/kd11cn/image/model_steps.tsv
mutant "no capture at 'on init'" $R '/^on init$/,/^$/{/setprop/d;}'
mutant "captured after the base rc set it (post-fs)" $R 's/^on init$/on late-fs/'
mutant "restored before the base rc ('early-fs')" $R 's/^on post-fs && /on early-fs \&\& /'
mutant "restored inside 'fs' (system rcs run before product)" $R 's/^on post-fs && /on fs \&\& /'
mutant "restored too late ('boot')" $R 's/^on post-fs && /on boot \&\& /'
mutant "trigger that never fires" $R 's/display_size=\*/display_size=1/'
mutant "a fixed value instead of the vendor's" $R 's/\${ro.lumen.vendor.display_size}/1920x1080/'
mutant "the model does not place the rc" $S '/vendor_display_size\.rc/d'
mutant "placed outside /system/etc/init" $S 's#{sys}/etc/init/vendor_display_size\.rc#{sys}/etc/lumen/vendor_display_size.rc#'
echo "vendor_display_size: $PASS passed, $FAIL failed"
[ "$FAIL" = 0 ]
