#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# run.sh: every host test of LumenDsuInstall (the install-from-DSU engine). Exit 0 only if all suites pass.
#   sh apps/live-installer/test/run.sh
# Optional real stock bytes (never committed; first MiB of super from the HB / X50 stock dumps):
#   LF_REAL_SUPER_HEADS="hb:/path/hb_super_head.bin x50:/path/x50_super_head.bin" sh .../run.sh
set -u
HERE=$(cd "$(dirname "$0")" && pwd)
APP=$(cd "$HERE/.." && pwd)
GSI=$(cd "$APP/../.." && pwd)
RC=0
JH=${JAVA_HOME:-$(/usr/libexec/java_home -v 17 2>/dev/null || /usr/libexec/java_home -v 21 2>/dev/null || true)}
[ -n "$JH" ] && [ -x "$JH/bin/javac" ] || { echo "no JDK 17/21"; exit 1; }
W=$(mktemp -d "${TMPDIR:-/tmp}/dsu_run.XXXXXX") || exit 1
trap 'rm -rf "$W"' EXIT
trap 'exit 1' HUP INT TERM
AVB=$GSI/tools/sign/third_party/avbtool.py
HEADS=$(printf '%s' "${LF_REAL_SUPER_HEADS:-}" | tr ' ' ',')
# Required real super heads for the stale COW cases (CowClearTests, never committed; on builder-llm in
# ~/dsu-cow-tmp/heads): the Z9X G0082 factory head (6.15.62 tester dump) and the RS30 G0155 head with the stale
# *_b-cow its merged stock OTA left. Without them the suite fails (the case "the real ... heads are given"):
#   LF_COW_HEADS="z9x:/path/z9x_super_head.bin rs30:/path/rs30_super_head.bin"
COWHEADS=$(printf '%s' "${LF_COW_HEADS:-}" | tr ' ' ',')
echo "== real super heads of the stale COW cases: ${COWHEADS:-NONE (the suite fails)}"
# Optional real slot partitions (never committed, on builder-llm in ~/dsu-cow-tmp/slotparts): tvconfig, tvservice and
# bootdata of real Z9X units cut down by test/TrimPart.java, with parts.txt (SlotSetTests.realParts):
#   LF_SLOT_PARTS=/path/slotparts
echo "== real slot partitions: ${LF_SLOT_PARTS:-NONE (skipped)}"
# Optional real stock post-install steps (XGIMI's vendor/bin/postinst_mtk, never committed, on builder-llm in
# ~/dsu-cow-tmp/postinst): the HB one (d57af229) and the mt5877 one of the Z9X / X50 (303152c9). The first-stage copy
# end to end runs only with them (a stand-in step is refused by its sha256, as on a projector with an unknown firmware):
#   LF_POSTINST="hb:/path/postinst_hb mt5877:/path/postinst_mt5877"
POSTINST=$(printf '%s' "${LF_POSTINST:-}" | tr ' ' ',')
echo "== real post-install steps: ${POSTINST:-NONE (the first-stage copy end to end skipped)}"
# Optional real Z9X boot images (never committed, on builder-llm in ~/z9xfac/kernels): boot_6.15.19.img,
# boot_6.15.58.img, boot_6.15.62.img of the official OTAs and unit58_boot_a.img (SlotSetTests.realKernels):
#   LF_KERNELS=/path/kernels
echo "== real kernels: ${LF_KERNELS:-NONE (skipped)}"
# Optional real stock APEX (never committed): the Z9X 6.15.58 VNDK APEX (/system/apex/com.android.vndk.current.apex,
# ext4 payload), LF_STOCK_VNDK_APEX=PATH or taken from the maintainer's stock dump next to the repo when it is there.
# The ext4 fixtures need mke2fs (platform-tools or e2fsprogs; test/Mkfs.java finds it).
STOCKAPEX=${LF_STOCK_VNDK_APEX:-}
DUMP_TAR=$GSI/../z9x-firmware-dump/fs/system.tar
if [ -z "$STOCKAPEX" ] && [ -f "$DUMP_TAR" ]; then
  tar -xf "$DUMP_TAR" -C "$W" system/apex/com.android.vndk.current.apex 2>/dev/null \
    && STOCKAPEX=$W/system/apex/com.android.vndk.current.apex
fi

echo "== javac (engine + the lumen-snapshot, lumen-fwcopy and lumen-download modules + tests, no android.* class in the engine)"
: > "$W/srcs"
for f in "$APP"/src/org/lumen/dsuinstall/*.java "$GSI"/apps/core/lumen-snapshot/src/org/lumen/snapshot/*.java \
         "$GSI"/vendors/xgimi/modules/lumen-fwcopy/src/org/lumen/fwcopy/*.java \
         "$GSI"/apps/core/lumen-download/src/org/lumen/download/*.java \
         "$GSI"/apps/core/lumen-download/test/org/lumen/download/RedirectMock.java \
         "$GSI"/apps/core/lumen-icons/src/org/lumen/icons/IconStatus.java \
         "$GSI"/apps/core/lumen-privacy/src/org/lumen/privacy/Choice.java \
         "$GSI"/apps/core/lumen-privacy/src/org/lumen/privacy/LumenServers.java "$HERE"/*.java; do
  grep -q '^import android\.' "$f" && continue      # the UI (InstallActivity) is built by build.sh only
  printf '"%s"\n' "$f" >> "$W/srcs"
done
grep -q 'InstallActivity' "$W/srcs" && { echo "an android class slipped into the host build"; exit 1; }
"$JH/bin/javac" -Xlint:all,-serial -Werror -d "$W/c" @"$W/srcs" || { echo "javac failed"; exit 1; }

echo "== engine tests (formats, planning, fake HB end to end, refusals, failures)"
"$JH/bin/java" -Davbtool="$AVB" -Dgsi="$GSI" -Dheads="$HEADS" -Dcowheads="$COWHEADS" -Dstockapex="$STOCKAPEX" -Dslotparts="${LF_SLOT_PARTS:-}" -Dkernels="${LF_KERNELS:-}" -Dpostinst="$POSTINST" -cp "$W/c" org.lumen.dsuinstall.DsuTests || RC=1

echo "== check details on screen: every engine report line shows as a plain string of the app (CheckText)"
"$JH/bin/java" -Dgsi="$GSI" -cp "$W/c" org.lumen.dsuinstall.CheckTextTest || RC=1

echo "== the Google services add-on image as the stock kernels read its superblock (AddonImageTest)"
"$JH/bin/java" -Djava.io.tmpdir="$W" -cp "$W/c" org.lumen.dsuinstall.AddonImageTest "$GSI/release/ota/test/gapps_heads" || RC=1

echo "== LP plan: the Java port and its Python reference flasherlib.py give the same table"
if [ -n "$HEADS" ]; then
  for kv in $(printf '%s' "$HEADS" | tr ',' ' '); do
    n=${kv%%:*}; f=${kv#*:}
    j=$("$JH/bin/java" -cp "$W/c" org.lumen.dsuinstall.Cli plan "$f" 633720832) || { echo "FAIL java plan $n"; RC=1; continue; }
    p=$(python3 - "$f" "$HERE" <<'EOF'
import sys
sys.path.insert(0, sys.argv[2])
import flasherlib as F
head = open(sys.argv[1], "rb").read()
plan, blob = F.lp_plan_inactive(head, 633720832)
print(plan["new_table_sha256"], plan["image_start_sector"])
EOF
)
    if [ "$j" = "$p" ]; then echo "ok   $n: $j"; else echo "FAIL $n: java '$j' python '$p'"; RC=1; fi
  done
else
  echo "skip (no LF_REAL_SUPER_HEADS)"
fi

echo "== the image's own blobs reader (lumen_blobs.sh with each model's blobs.conf) accepts the partition this engine builds"
T=$W/blobs; R=$T/root; BIN=$W/bin
mkdir -p "$BIN" "$T/files" "$R/system/etc/lumen" "$R/dev/block/mapper" "$R/mnt"
for f in getprop setprop log timeout mount chcon chown; do cp "$GSI/release/ota/test/stubs/$f" "$BIN/$f"; chmod 755 "$BIN/$f"; done
# id:allow-list:the model's reader settings:allow-list path in the image:partition size (one reader, release/ota/image)
reader=$GSI/release/ota/image/lumen_blobs.sh
for name in z9x:release/ota/image/blobs_allow.txt:release/ota/image/blobs.conf:blobs_allow.txt:4194304 \
            hb:installer/lib/hb/blobs_allow.txt:devices/g0130/image/blobs.conf:blobs_allow.txt:4194304 \
            x50:devices/g0111/image/x50_blobs_allow.txt:devices/g0111/image/blobs.conf:x50_blobs_allow.txt:16777216; do
  id=${name%%:*}; rest=${name#*:}; real=$GSI/${rest%%:*}; rest=${rest#*:}; conf=$GSI/${rest%%:*}; rest=${rest#*:}
  inimg=${rest%%:*}; psize=${rest#*:}
  [ -f "$real" ] && [ -f "$conf" ] || { echo "skip $id (no $real or $conf in this tree)"; continue; }
  rm -rf "$T/files" "$R"; mkdir -p "$T/files" "$R/system/etc/lumen" "$R/dev/block/mapper" "$R/mnt"
  python3 "$GSI/release/ota/test/blobs_fixture.py" allow "$real" "$T/allow.txt" "$T/files" || { echo "FAIL fixture $id"; RC=1; continue; }
  cp "$T/allow.txt" "$R/system/etc/lumen/$inimg"; cp "$conf" "$R/system/etc/lumen/blobs.conf"
  awk '$1 !~ /^#/ && $1 !~ /^set=/ && NF >= 3 { t = "/system/" $2; for (i = 4; i <= NF; i++) if ($i ~ /^bind=/) t = substr($i, 6); print t }' "$T/allow.txt" |
    while read -r t; do mkdir -p "$(dirname "$R$t")"; case "$t" in /system/*) : > "$R$t" ;; *) echo "own $t" > "$R$t" ;; esac; done
  "$JH/bin/java" -cp "$W/c" org.lumen.dsuinstall.Cli blobsimg "$T/allow.txt" "$T/files" "$R/dev/block/mapper/lumen_blobs_b" "$psize" || { echo "FAIL blobsimg $id"; RC=1; continue; }
  printf '%s\n' ro.boot.slot_suffix=_b > "$T/props"; : > "$T/setprop.log"; : > "$T/logcat"; : > "$T/binds"; : > "$T/mount.log"
  out=$(env Z9X_ROOT="$R" Z9X_T="$T" PATH="$BIN:$PATH" sh "$reader" 2>&1)
  st=$(Z9X_T=$T "$BIN/getprop" sys.lumen.blobs)
  n=$(grep -c . "$T/binds" | tr -d ' ')
  want=$(awk '$1 !~ /^#/ && $1 !~ /^set=/ && NF >= 3' "$T/allow.txt" | grep -c .)
  nui=$(Z9X_T=$T "$BIN/getprop" sys.lumen.nui)
  if [ "$id" = x50 ] && [ "$nui" != ok ]; then echo "FAIL x50: sys.lumen.nui=$nui (the eye-protection drawer lines)"; RC=1
  elif [ "$st" = ok ] && [ "$n" = "$want" ] && [ -z "$out" ]; then echo "ok   $id allow-list: sys.lumen.blobs=ok, $n of $want files bound${nui:+, sys.lumen.nui=$nui}"
  else echo "FAIL $id: sys.lumen.blobs=$st, $n of $want bound, output '$out'"; tail -3 "$T/logcat"; RC=1; fi
done

echo "== Z9X: the image's lumen_blobs.sh reads the lumen_blobs_b the engine wrote on the fake Z9X (MANIFEST with the stock record)"
ZO=$W/z9xfx; R=$ZO/root; T=$ZO/t
if "$JH/bin/java" -Davbtool="$AVB" -Dgsi="$GSI" -cp "$W/c" org.lumen.dsuinstall.Cli z9xinstall "$ZO" > "$ZO.out" 2>&1; then
  mkdir -p "$R/system/etc/lumen" "$R/dev/block/mapper" "$R/mnt" "$T"
  cp "$ZO/allow.txt" "$R/system/etc/lumen/blobs_allow.txt"; cp "$GSI/release/ota/image/blobs.conf" "$R/system/etc/lumen/blobs.conf"
  cp "$ZO/lumen_blobs_b.img" "$R/dev/block/mapper/lumen_blobs_b"
  awk '$1 !~ /^#/ && $1 !~ /^set=/ && NF >= 3 { t = "/system/" $2; for (i = 4; i <= NF; i++) if ($i ~ /^bind=/) t = substr($i, 6); print t }' "$ZO/allow.txt" |
    while read -r t; do mkdir -p "$(dirname "$R$t")"; case "$t" in /system/*) : > "$R$t" ;; *) echo "own $t" > "$R$t" ;; esac; done
  printf '%s\n' ro.boot.slot_suffix=_b > "$T/props"; : > "$T/setprop.log"; : > "$T/logcat"; : > "$T/binds"; : > "$T/mount.log"
  out=$(env Z9X_ROOT="$R" Z9X_T="$T" PATH="$BIN:$PATH" sh "$GSI/release/ota/image/lumen_blobs.sh" 2>&1)
  st=$(Z9X_T=$T "$BIN/getprop" sys.lumen.blobs); set_=$(Z9X_T=$T "$BIN/getprop" sys.lumen.blobs.set)
  n=$(grep -c . "$T/binds" | tr -d ' '); want=$(awk '$1 !~ /^#/ && $1 !~ /^set=/ && NF >= 3' "$ZO/allow.txt" | grep -c .)
  if [ "$st" = ok ] && [ "$set_" = z9x-v61558-b ] && [ "$n" = "$want" ] && [ -z "$out" ]; then
    echo "ok   z9x engine install: sys.lumen.blobs=ok, set $set_, $n of $want files bound (MANIFEST carries the stock record)"
  else echo "FAIL z9x engine install: sys.lumen.blobs=$st set=$set_, $n of $want bound, output '$out'"; tail -3 "$T/logcat"; RC=1; fi
else echo "FAIL Cli z9xinstall:"; tail -5 "$ZO.out"; RC=1; fi

echo "== the Google services add-on image (Erofs.java): erofs-utils and the image's own lumen_gapps_addon.sh accept it"
bash "$HERE/gapps_image_tests.sh" "$W/c" || RC=1

echo "== user texts of both installer apps: plain sentences (no ';', no long dashes), every locale has every key"
python3 "$HERE/strings_check.py" "$GSI" || RC=1

echo "== the dark and quiet warning before the install (ready list, confirmation, Restart screen) and its mutants"
python3 "$HERE/warn_check.py" "$APP" || RC=1
python3 "$HERE/warn_mutate.py" "$APP" || RC=1

echo "== the first-start escape (lumen_ota.sh tostock auto, stock_record) accepts the stock record and partitions this engine writes"
# 1.0.10-beta6: the fake HB installed by the engine; the gate's hb_tostock_b6_engine cases read its super, lumen_blobs_b
# and vbmeta_a as the installed slot b sees them on its first start (system_a not mapped)
if "$JH/bin/java" -Davbtool="$AVB" -Dgsi="$GSI" -cp "$W/c" org.lumen.dsuinstall.Cli hbinstall "$W/engfx" > "$W/engfx.rec" 2>&1; then
  sed 's/^/     /' "$W/engfx.rec"
  if LF_ENGINE_FIXTURE="$W/engfx" SH=sh sh "$GSI/tools/devices/test/lumen_ota_test.sh" hb_tostock_b6_engine > "$W/engfx.log" 2>&1 \
     && grep -q '^ok   hb_tostock_b6_engine$' "$W/engfx.log" && grep -q '^ok   hb_tostock_b6_engine_table$' "$W/engfx.log"; then
    echo "ok   lumen_ota.sh: a hung first start of the engine's install goes back to stock; refused once slot a's table changes"
  else echo "FAIL lumen_ota.sh on the engine's install:"; tail -8 "$W/engfx.log"; RC=1; fi
else echo "FAIL Cli hbinstall:"; tail -5 "$W/engfx.rec"; RC=1; fi

echo "== root wrapper and init rc"
sh "$HERE/wrapper_tests.sh" || RC=1

echo "== the lock of the final install (InstallLock, WriteActivity, keys, heartbeat)"
sh "$HERE/lock_tests.sh" || RC=1

echo "== Setup / Updater hooks stay gated on ro.gsid.image_running"
sh "$HERE/hooks_tests.sh" || RC=1

echo "== gsid loop-fallback patch (lineage/patches/dsu) applies to the pinned source"
if [ -n "${LUMEN_FIEMAP_SRC:-}" ]; then sh "$GSI/lineage/patches/dsu/check.sh" "$LUMEN_FIEMAP_SRC" || RC=1
else echo "skip (no LUMEN_FIEMAP_SRC=<pinned fs_mgr/libfiemap/image_manager.cpp>)"; fi

[ $RC = 0 ] && echo "ALL LUMENDSUINSTALL TESTS PASSED" || echo "LUMENDSUINSTALL TESTS FAILED"
exit $RC
