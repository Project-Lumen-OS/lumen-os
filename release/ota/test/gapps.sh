#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Host tests of the Google services add-on of Lumen OS without Google: release/ota/image/lumen_gapps_addon.sh (checks
# and overlays the user's lumen_gapps_addon<slot> at post-fs-data, or 'check' for the installer) together with
# installer/lib/gapps_fill.sh (fills the partition on the projector), and the allow-list
# release/ota/image/gapps_allow.txt. POSIX sh, on the Mac, no projector, no Google file:
#   sh release/ota/test/gapps.sh          every case under sh, dash and ksh (the ones installed)
#   sh release/ota/test/gapps.sh bad_     only the cases whose name starts with this
#   GAPPS_SHELLS=sh sh release/ota/test/gapps.sh   only under these shells
# gapps_fixture.py makes a fake MindTheGapps zip (the real member paths, made-up contents) and its test
# allow-list by the real rules (release/ota/gapps_allow.py). Every case gets a fake root (Z9X_ROOT): the image's
# pieces (test allow-list, the real sysconfig layer, the overlay targets), the partition as a directory
# dev/block/mapper/lumen_gapps_addon_b filled by the real gapps_fill.sh from the fake zip (a round trip), metadata/ for
# the rescue counter and the marker, proc/uptime as a fake clock (it stands still unless a case makes a command
# 'slow': then each call of it moves the clock on). stubs/ stand in for getprop, setprop, log, timeout, mount
# (ext4 = copy of the partition directory; erofs the same, for a partition the case marks as erofs with the file
# DEV.fs, as the one-pass install's image; overlays recorded), umount, blockdev, chcon and chown. Every case
# also fails on any output of the boot script, and on a result (sys.lumen.gapps_addon) that does not come right after the
# shared signal sys.lumen.gapps in the same words (the Google sign-in helper starts on it). With the real MindTheGapps zip at lineage/gapps/ (a local input only, never
# copied) the 'allowlist' case also checks the real list against it.
# Exit status 0 only when every case passes. Never touches anything outside its temp dir.
set -u
HERE=$(cd "$(dirname "$0")" && pwd)
IMG=$(cd "$HERE/../image" && pwd)
GSI=$(cd "$HERE/../../.." && pwd)
FILL=$GSI/installer/lib/gapps_fill.sh
ONLY=${1-}
WORK=$(mktemp -d "${TMPDIR:-/tmp}/z9x_gapps_test.XXXXXX") || exit 1
WORK=$(cd "$WORK" && pwd)
trap 'rm -rf "$WORK"' EXIT
BIN=$WORK/bin
mkdir -p "$BIN"
for f in getprop setprop log timeout mount umount blockdev chcon chown sync; do
  cp "$HERE/stubs/$f" "$BIN/$f" && chmod 755 "$BIN/$f"
done
PASS=0; FAIL=0; CASE=; CFAIL=0; SHN=-
python3 "$HERE/gapps_fixture.py" make "$IMG/gapps_allow.txt" "$WORK/fx" || exit 1
ALLOW=$WORK/fx/allow.txt
ZIP=$(ls "$WORK/fx/zip/"*.zip)
ZSHA=$(sha256sum "$ZIP" | cut -d' ' -f1)
NFILES=$(awk '$1 !~ /^#/ && $1 !~ /^zip=/ && NF == 3' "$ALLOW" | wc -l | tr -d ' ')
SC=/system/etc/sysconfig; PR=/system/product; SEP=/system/system_ext/priv-app; SEE=/system/system_ext/etc/permissions
SA=/system/app; SEPM=/system/etc/permissions
BID=lumen-1.0.1-20261009fnp

fail() { echo "  FAIL [$CASE/$SHN] $*"; CFAIL=1; }
begin() {  # case name: slot B, Lumen OS without Google, the partition filled by gapps_fill.sh
  CASE=$1; CFAIL=0
  T=$WORK/$SHN/$1; R=$T/root
  mkdir -p "$R/system/etc/lumen/gapps/sysconfig" "$R/dev/block/mapper/lumen_gapps_addon_b/lost+found" "$R/mnt" "$R/metadata" \
    "$R/data/local/tmp/lumen-gapps" "$R$SC" "$R$PR/etc" "$R$SEP" "$R$SEE" "$R$SA" "$R$SEPM" "$R/proc" "$T/bin"
  echo "9.95 3.20" > "$R/proc/uptime"
  cp "$ALLOW" "$R/system/etc/lumen/gapps_allow.txt"
  cp "$IMG/lumen_gapps_addon.sh" "$R/system/etc/lumen/lumen_gapps_addon.sh"
  cp "$IMG/lumen-gapps-addon-sysconfig.xml" "$R/system/etc/lumen/gapps/sysconfig/lumen-gapps-addon.xml"
  cp "$ZIP" "$R/data/local/tmp/lumen-gapps/gapps.zip"
  printf '%s\n' ro.boot.slot_suffix=_b ro.lumen.gms=0 ro.lumen.build_id=$BID > "$T/props"
  env Z9X_ROOT="$R" Z9X_T="$T" PATH="$BIN:$PATH" $SH "$FILL" fill "$ZSHA" > "$T/fill.out" 2>&1 \
    || { fail "gapps_fill.sh: $(cat "$T/fill.out")"; }
  grep -qx "OK fill $NFILES files" "$T/fill.out" || fail "gapps_fill.sh said: $(cat "$T/fill.out")"
  : > "$T/setprop.log"; : > "$T/logcat"; : > "$T/out"; : > "$T/mount.log"; : > "$T/umount.log"; : > "$T/mounts"
  : > "$T/blockdev.log"
}
run() { env Z9X_ROOT="$R" Z9X_T="$T" PATH="$T/bin:$BIN:$PATH" $SH "$IMG/lumen_gapps_addon.sh" "$@" >> "$T/out" 2>&1; RC=$?; }
# slow CMD CS [ARG]: in this case every call of CMD (only those with the argument ARG, when given) moves the
# fake clock $R/proc/uptime on by CS centiseconds, then runs the stub or the real command
slow() {
  real=$BIN/$1; [ -x "$real" ] || real=$(command -v "$1")
  pat='*'; [ -z "${3-}" ] || pat="*\" $3 \"*"
  cat > "$T/bin/$1" <<EOF
#!/bin/sh
case " \$* " in $pat)
  read -r u _ < "$R/proc/uptime"; c=\${u%.*}\${u#*.}
  while :; do case "\$c" in 0?*) c=\${c#0} ;; *) break ;; esac; done
  c=\$((c + $2)); printf '%d.%02d 3.20\n' \$((c / 100)) \$((c % 100)) > "$R/proc/uptime" ;;
esac
exec "$real" "\$@"
EOF
  chmod 755 "$T/bin/$1"
}
prop() { Z9X_T=$T "$BIN/getprop" "$1"; }
expect_prop() { [ "$(prop "$1")" = "$2" ] || fail "$1='$(prop "$1")', want '$2'"; }
expect_log() { grep -q "$1" "$T/logcat" || fail "logcat lacks '$1': $(cat "$T/logcat")"; }
overlays() { awk '$2 == "overlay"' "$T/mounts" | wc -l | tr -d ' '; }
expect_nothing_mounted() {
  [ ! -s "$T/mounts" ] || fail "still mounted: $(cat "$T/mounts")"
  [ -z "$(prop ro.com.google.gmsversion)" ] || fail "gmsversion set"
}
mf() { echo "$R/dev/block/mapper/lumen_gapps_addon_b/MANIFEST"; }
part() { echo "$R/dev/block/mapper/lumen_gapps_addon_b"; }
# The repair cases: the partition's first 4 KiB as the test's file DEV.head, from the heads of test/gapps_heads
# (broken.hex: what the install from Lumen OS Live wrote between the rename of the add-on's erofs volume name and the
# fix; fixed.hex: what its writer writes now; the writer's own host test holds both to the writer and to the stock
# kernels), DEV.sectors its size for blockdev --getsz (the add-on of the heads has 16 blocks)
HEADS=$HERE/gapps_heads
python3 - "$HEADS" "$WORK" <<'PY' || exit 1
import sys
for n in ("broken", "fixed"):
    d = "".join(l.strip() for l in open(sys.argv[1] + "/" + n + ".hex") if not l.startswith("#"))
    open(sys.argv[2] + "/" + n + ".head", "wb").write(bytes.fromhex(d))
PY
# poke FILE OFFSET HEX: those bytes at OFFSET of FILE
poke() { python3 -c 'import sys; f = open(sys.argv[1], "r+b"); f.seek(int(sys.argv[2])); f.write(bytes.fromhex(sys.argv[3]))' "$@"; }
# spy_dd [fail|wrong]: every dd of the case goes to $T/dd.log, and at a write (of=) the repair marker as it is then to
# $T/marker.at_write; fail = a write fails and writes nothing (it reads its stdin first, as a dd whose write
# fails does: a dd gone before the script's printf wrote into the pipe made dash's printf print "I/O error" wherever
# SIGPIPE is ignored, as in the CI lanes), wrong = a write puts other bytes than it was given (the read-back has to
# see it)
spy_dd() {
  real=$(command -v dd)
  cat > "$T/bin/dd" <<EOF
#!/bin/sh
echo "dd \$*" >> "$T/dd.log"
case " \$* " in *" of="*)
  cat "$R/metadata/lumen_gapps_addon/repair" > "$T/marker.at_write" 2>/dev/null
  case "${1-}" in fail) case " \$* " in *" if="*) ;; *) cat > /dev/null ;; esac; exit 1 ;; wrong) tr '\000' '\001' | "$real" "\$@"; exit \$? ;; esac ;;
esac
exec "$real" "\$@"
EOF
  chmod 755 "$T/bin/dd"; : > "$T/dd.log"
}
# rbegin NAME [HEAD]: an erofs partition whose head is HEAD (default broken), 128 sectors, dd spied
rbegin() {
  begin "$1"; rmdir "$(part)/lost+found"; echo erofs > "$(part).fs"; cp "$WORK/${2:-broken}.head" "$(part).head"
  echo 128 > "$(part).sectors"; spy_dd
}
writes() { grep -c ' of=' "$T/dd.log" | tr -d ' '; }
# refused WHY [setrw]: the run of a repair case that must not write: bad:mount with the reason, the head and the repair
# marker as before, nothing set read-write (setrw: one try to, which failed)
refused() {
  cp "$(part).head" "$T/head.before"; mk=$(cat "$R/metadata/lumen_gapps_addon/repair" 2>/dev/null); run
  expect_prop sys.lumen.gapps_addon bad:mount; expect_nothing_mounted
  expect_log "repair:refused $1"
  grep -q ": bad:mount: $(part) (repair:refused $1) (" "$R/metadata/lumen_gapps_addon/log.txt" 2>/dev/null \
    || fail "log: $(cat "$R/metadata/lumen_gapps_addon/log.txt" 2>&1)"
  cmp -s "$(part).head" "$T/head.before" || fail "the head was written"
  [ "$(writes)" = 0 ] || fail "dd wrote: $(cat "$T/dd.log")"
  [ "$(grep -c -- --setrw "$T/blockdev.log")" = "$([ -n "${2-}" ] && echo 1 || echo 0)" ] || fail "set read-write: $(cat "$T/blockdev.log")"
  [ "$(cat "$R/metadata/lumen_gapps_addon/repair" 2>/dev/null)" = "$mk" ] || fail "repair marker: $(cat "$R/metadata/lumen_gapps_addon/repair")"
}
# shared_signal: every sys.lumen.gapps_addon result of the case's runs comes right after the shared signal sys.lumen.gapps in
# the same words (ok = mounted:<overlays>, skip = builtin, anything else as is); prints what is wrong, else nothing
shared_signal() {
  awk 'index($0, "sys.lumen.gapps=") == 1 { s = substr($0, length("sys.lumen.gapps=") + 1); have = 1; next }
       index($0, "sys.lumen.gapps_addon=") == 1 { w = substr($0, length("sys.lumen.gapps_addon=") + 1)
         if (!have) print "no sys.lumen.gapps right before sys.lumen.gapps_addon=" w
         else if (w == "ok" ? s !~ /^mounted:[1-9][0-9]*$/ : (w == "skip" ? s != "builtin" : s != w))
           print "sys.lumen.gapps=" s " with sys.lumen.gapps_addon=" w
         have = 0; next }
       { have = 0 }' "$T/setprop.log"
}
end() {
  [ ! -s "$T/out" ] || [ "${KEEP_OUT-}" = 1 ] || fail "script output: $(cat "$T/out")"
  KEEP_OUT=
  sig=$(shared_signal); [ -z "$sig" ] || fail "shared signal: $sig"
  if [ "$CFAIL" = 0 ]; then PASS=$((PASS + 1)); echo "ok   $SHN $CASE"
  else FAIL=$((FAIL + 1)); echo "FAIL $SHN $CASE"; sed 's/^/     | /' "$T/logcat" | tail -5; fi
}
want() { [ -z "$ONLY" ] || case "$1" in "$ONLY"*) return 0 ;; *) return 1 ;; esac; }

cases() {
  if want ok; then
    begin ok; run
    expect_prop sys.lumen.gapps_addon ok; expect_prop sys.lumen.gapps_addon.zip "$ZSHA"; expect_prop ro.com.google.gmsversion 14_test
    expect_prop sys.lumen.gapps mounted:6
    expect_log "ok: $NFILES files of MindTheGapps-14.0.0-arm64-ATV-full-20240523_192016.zip (gmsversion 14_test, ext4)"
    M=$R/mnt/lumen_gapps_addon
    grep -qx "$M ext4 $(part) ro,nosuid,nodev,context=u:object_r:system_file:s0" "$T/mounts" || fail "ext4 mount: $(cat "$T/mounts")"
    grep -qx "blockdev --setro $(part)" "$T/blockdev.log" || fail "the block device was not set read-only"
    [ "$(overlays)" = 6 ] || fail "$(overlays) overlays, want 6"
    for x in "$R/system/etc/lumen/gapps/sysconfig $SC" "$M/product $PR" "$M/system_ext/priv-app $SEP" \
             "$M/system_ext/etc/permissions $SEE" "$M/system/app $SA" "$M/system/etc/permissions $SEPM"; do
      set -- $x
      grep -qx "$R$2 overlay - ro,lowerdir=$1:$R$2" "$T/mounts" || fail "overlay of $2: $(grep " overlay " "$T/mounts")"
    done
    # the sysconfig layer comes first (an overlay failure later takes it away again with the rest)
    head -n 2 "$T/mounts" | tail -n 1 | grep -q "^$R$SC overlay " || fail "sysconfig is not the first overlay"
    [ ! -s "$T/umount.log" ] || fail "umount called: $(cat "$T/umount.log")"
    [ -f "$M/product/priv-app/PrebuiltGmsCorePano/PrebuiltGmsCorePano.apk" ] || fail "GMS not in the mounted partition"
    [ ! -e "$M/product/priv-app/Katniss" ] && [ ! -e "$M/product/etc/init/gapps.rc" ] || fail "a member outside the list was copied"
    [ ! -e "$R/metadata/lumen_gapps_addon/off" ] || fail "marker written"
    end
  fi
  if want ok_erofs; then
    # the one-pass install's erofs partition (the same tree; the mount stub accepts erofs for it): mounted as
    # erofs with context=, checked and overlaid like ext4
    begin ok_erofs; rmdir "$(part)/lost+found"; echo erofs > "$(part).fs"; run
    expect_prop sys.lumen.gapps_addon ok; expect_prop sys.lumen.gapps_addon.fs erofs; expect_prop ro.com.google.gmsversion 14_test
    expect_prop sys.lumen.gapps mounted:6
    expect_log "ok: $NFILES files of MindTheGapps-14.0.0-arm64-ATV-full-20240523_192016.zip (gmsversion 14_test, erofs)"
    grep -qx "$R/mnt/lumen_gapps_addon erofs $(part) ro,nosuid,nodev,context=u:object_r:system_file:s0" "$T/mounts" || fail "erofs mount: $(cat "$T/mounts")"
    [ "$(grep -c '^mount -t ext4' "$T/mount.log")" = 0 ] || fail "ext4 tried after erofs worked"
    [ "$(overlays)" = 6 ] || fail "$(overlays) overlays, want 6"
    end
  fi
  if want ok_erofs_no_context; then
    # a kernel that refuses context= for erofs: mounted without it (the image carries the label itself)
    begin ok_erofs_no_context; rmdir "$(part)/lost+found"; echo erofs > "$(part).fs"; touch "$T/erofs_noctx"; run
    expect_prop sys.lumen.gapps_addon ok; expect_prop sys.lumen.gapps_addon.fs erofs
    grep -qx "$R/mnt/lumen_gapps_addon erofs $(part) ro,nosuid,nodev" "$T/mounts" || fail "erofs mount: $(cat "$T/mounts")"
    end
  fi
  if want ok_ext4_fs_prop; then
    # an ext4 partition (the 'gapps' fill, every partition made before erofs): erofs is tried and refused first
    begin ok_ext4_fs_prop; run
    expect_prop sys.lumen.gapps_addon ok; expect_prop sys.lumen.gapps_addon.fs ext4
    [ "$(grep -c '^mount -t erofs' "$T/mount.log")" = 2 ] || fail "erofs tries: $(cat "$T/mount.log")"
    end
  fi
  if want bad_mount_erofs_refused; then
    # neither erofs nor ext4 mounts: bad:mount, nothing else
    begin bad_mount_erofs_refused; echo erofs > "$(part).fs"; touch "$T/mount_fail_erofs"; run
    expect_prop sys.lumen.gapps_addon bad:mount; expect_nothing_mounted
    end
  fi
  # The one repair (lumen_gapps_addon.sh sbfix): the add-on of the install from Lumen OS Live between the rename of its
  # erofs volume name and the fix, refused by the kernels (the mount stub reads the head's feature_incompat like them)
  if want repair_broken_head; then
    # the real head of that writer: repaired once into the fixed writer's head, then mounted and checked as always
    rbegin repair_broken_head; run
    expect_prop sys.lumen.gapps_addon ok; expect_prop sys.lumen.gapps_addon.fs erofs; expect_prop sys.lumen.gapps mounted:6
    cmp -s "$(part).head" "$WORK/fixed.head" || fail "the head after the repair is not fixed.hex"
    expect_log "repair:done: $(part)"
    expect_log "ok: $NFILES files of MindTheGapps-14.0.0-arm64-ATV-full-20240523_192016.zip (gmsversion 14_test, erofs, repair:done)"
    grep -q ": ok: $NFILES files (erofs, repair:done) (" "$R/metadata/lumen_gapps_addon/log.txt" 2>/dev/null \
      || fail "log: $(cat "$R/metadata/lumen_gapps_addon/log.txt" 2>&1)"
    [ "$(cat "$R/metadata/lumen_gapps_addon/repair" 2>/dev/null)" = "done _b $BID" ] || fail "marker: $(cat "$R/metadata/lumen_gapps_addon/repair" 2>&1)"
    [ "$(cat "$T/marker.at_write" 2>/dev/null)" = "try _b $BID" ] || fail "marker at the write: $(cat "$T/marker.at_write" 2>&1)"
    [ "$(grep ' of=' "$T/dd.log")" = "dd of=$(part).head bs=1 seek=1088 count=20 conv=notrunc,fsync" ] || fail "writes: $(cat "$T/dd.log")"
    [ "$(grep -E -- '--set|--flush' "$T/blockdev.log" | tr '\n' ' ')" = \
      "blockdev --setro $(part) blockdev --setrw $(part) blockdev --setro $(part) blockdev --flushbufs $(part) " ] \
      || fail "read-only flag around the write: $(cat "$T/blockdev.log")"
    # the next start: the fixed head mounts at the first try, the repair neither looks nor writes
    : > "$T/blockdev.log"; : > "$T/mount.log"; : > "$T/mounts"; : > "$T/logcat"; : > "$T/dd.log"
    printf '%s\n' ro.boot.slot_suffix=_b ro.lumen.gms=0 ro.lumen.build_id=$BID > "$T/props"; run
    expect_prop sys.lumen.gapps_addon ok; [ "$(overlays)" = 6 ] || fail "$(overlays) overlays on the next start"
    [ "$(writes)" = 0 ] && ! grep -q -e --setrw -e --getsz "$T/blockdev.log" || fail "repaired again: $(cat "$T/blockdev.log" "$T/dd.log")"
    [ "$(grep -c '^mount -t erofs' "$T/mount.log")" = 1 ] || fail "mount tries: $(cat "$T/mount.log")"
    [ "$(cat "$R/metadata/lumen_gapps_addon/repair")" = "done _b $BID" ] || fail "the marker changed"
    cmp -s "$(part).head" "$WORK/fixed.head" || fail "the head changed on the next start"
    end
  fi
  if want repair_fixed_head; then
    # an add-on of the fixed writer: mounted at once, the repair never looks
    rbegin repair_fixed_head fixed; run
    expect_prop sys.lumen.gapps_addon ok; cmp -s "$(part).head" "$WORK/fixed.head" || fail "the head was written"
    [ "$(writes)" = 0 ] && ! grep -q -e --setrw -e --getsz "$T/blockdev.log" || fail "the repair ran"
    ! grep -q 'repair:' "$T/logcat" || fail "the repair looked: $(cat "$T/logcat")"
    [ ! -e "$R/metadata/lumen_gapps_addon/repair" ] || fail "repair marker written"
    end
  fi
  if want repair_check_never; then
    # 'check' (the installers, on a running system) never repairs and never writes
    rbegin repair_check_never; KEEP_OUT=1; run check
    [ "$RC" = 1 ] && [ "$(cat "$T/out")" = "bad:mount: $(part)" ] || fail "check: $RC $(cat "$T/out")"
    cmp -s "$(part).head" "$WORK/broken.head" || fail "check wrote the head"
    [ ! -s "$T/blockdev.log" ] && [ "$(writes)" = 0 ] && [ ! -e "$R/metadata/lumen_gapps_addon" ] || fail "check wrote"
    end
  fi
  # anything but that writer's exact head: no write, no marker, bad:mount with the reason in the log line
  if want repair_refused_mark; then rbegin repair_refused_mark; poke "$(part).head" 1103 58; refused mark; end; fi
  if want repair_refused_incompat; then rbegin repair_refused_incompat; poke "$(part).head" 1104 6f; refused mark; end; fi
  if want repair_refused_magic; then rbegin repair_refused_magic; poke "$(part).head" 1024 00000000; refused magic; end; fi
  if want repair_refused_checksum; then
    # a superblock checksum (feature_compat SB_CHKSUM, as mkfs.erofs writes): never that writer's
    rbegin repair_refused_checksum; poke "$(part).head" 1028 deadbeef01000000; refused checksum; end
  fi
  if want repair_refused_layout; then rbegin repair_refused_layout; poke "$(part).head" 1036 09; refused layout; end; fi
  if want repair_refused_inodes; then rbegin repair_refused_inodes; poke "$(part).head" 1042 01; refused inodes; end; fi
  if want repair_refused_time; then rbegin repair_refused_time; poke "$(part).head" 1048 00; refused time; end; fi
  if want repair_refused_uuid; then rbegin repair_refused_uuid; poke "$(part).head" 1072 01; refused uuid; end; fi
  if want repair_refused_tail; then rbegin repair_refused_tail; poke "$(part).head" 1110 01; refused tail; end; fi
  if want repair_refused_boot_area; then rbegin repair_refused_boot_area; poke "$(part).head" 0 eb; refused boot-area; end; fi
  if want repair_refused_root; then
    # the root inode's label (u:object_r:... from 1207) is not the add-on's
    rbegin repair_refused_root; poke "$(part).head" 1207 76; refused root; end
  fi
  if want repair_refused_size; then
    # 16 blocks (128 sectors) do not fit a partition of 120 sectors
    rbegin repair_refused_size; echo 120 > "$(part).sectors"; refused size; end
  fi
  if want repair_refused_no_size; then rbegin repair_refused_no_size; rm -f "$(part).sectors"; refused size; end; fi
  if want repair_refused_read_only; then
    # the block device stays read-only: nothing written, no marker (a later start may try again)
    rbegin repair_refused_read_only; touch "$(part).setrw_fail"; refused read-only setrw; end
  fi
  if want repair_refused_tried; then
    # an earlier start tried once already: never again
    rbegin repair_refused_tried; mkdir -p "$R/metadata/lumen_gapps_addon"; echo "fail _b $BID write" > "$R/metadata/lumen_gapps_addon/repair"
    refused tried-before:fail; end
  fi
  if want repair_failed_write; then
    # the write fails: bad:mount, the marker says so, read-only again; the next start does not try again
    rbegin repair_failed_write; spy_dd fail; run
    expect_prop sys.lumen.gapps_addon bad:mount; expect_nothing_mounted; expect_log "repair:failed write"
    [ "$(cat "$R/metadata/lumen_gapps_addon/repair" 2>/dev/null)" = "fail _b $BID write" ] || fail "marker: $(cat "$R/metadata/lumen_gapps_addon/repair" 2>&1)"
    [ "$(grep -e --setro -e --setrw "$T/blockdev.log" | tail -n 1)" = "blockdev --setro $(part)" ] || fail "not read-only again: $(cat "$T/blockdev.log")"
    : > "$T/blockdev.log"; : > "$T/logcat"; : > "$T/mounts"; spy_dd
    printf '%s\n' ro.boot.slot_suffix=_b ro.lumen.gms=0 ro.lumen.build_id=$BID > "$T/props"; refused tried-before:fail
    end
  fi
  if want repair_failed_readback; then
    # the device keeps other bytes than were written: the read-back sees it, bad:mount, the marker says so
    rbegin repair_failed_readback; spy_dd wrong; run
    expect_prop sys.lumen.gapps_addon bad:mount; expect_nothing_mounted; expect_log "repair:failed mark"
    [ "$(cat "$R/metadata/lumen_gapps_addon/repair" 2>/dev/null)" = "fail _b $BID mark" ] || fail "marker: $(cat "$R/metadata/lumen_gapps_addon/repair" 2>&1)"
    [ "$(writes)" = 1 ] || fail "writes: $(cat "$T/dd.log")"
    end
  fi
  if want repair_marker_unwritable; then
    # /metadata cannot take the marker: no write (the one-time rule could not hold), read-only again
    rbegin repair_marker_unwritable; mkdir -p "$R/metadata/lumen_gapps_addon"; chmod 0555 "$R/metadata/lumen_gapps_addon"; run
    chmod 0755 "$R/metadata/lumen_gapps_addon"
    expect_prop sys.lumen.gapps_addon bad:mount; expect_log "repair:refused marker"
    cmp -s "$(part).head" "$WORK/broken.head" && [ "$(writes)" = 0 ] || fail "written without the marker"
    [ "$(grep -e --setro -e --setrw "$T/blockdev.log" | tail -n 1)" = "blockdev --setro $(part)" ] || fail "not read-only again: $(cat "$T/blockdev.log")"
    end
  fi
  if want repair_over_budget; then
    # the mount tries used the boot run's time budget up: bad:slow before the repair reads anything
    rbegin repair_over_budget; slow mount 100 erofs; run
    expect_prop sys.lumen.gapps_addon bad:slow; expect_log "bad:slow: 2000 ms, at repair"
    cmp -s "$(part).head" "$WORK/broken.head" && [ "$(writes)" = 0 ] || fail "written over the budget"
    end
  fi
  if want check_ok_erofs; then
    begin check_ok_erofs; KEEP_OUT=1; rmdir "$(part)/lost+found"; echo erofs > "$(part).fs"; run check
    [ "$RC" = 0 ] || fail "check exit $RC"
    [ "$(cat "$T/out")" = "ok: $NFILES files of MindTheGapps-14.0.0-arm64-ATV-full-20240523_192016.zip (erofs)" ] || fail "check said: $(cat "$T/out")"
    [ ! -s "$T/setprop.log" ] || fail "check set properties: $(cat "$T/setprop.log")"
    expect_nothing_mounted
    end
  fi
  if want ok_again; then
    begin ok_again; run; : > "$T/mount.log"; run
    expect_prop sys.lumen.gapps_addon ok; [ ! -s "$T/mount.log" ] || fail "mounted again"
    end
  fi
  if want ok_slot_a; then
    begin ok_slot_a; printf '%s\n' ro.boot.slot_suffix=_a ro.lumen.gms=0 ro.lumen.build_id=$BID > "$T/props"
    mv "$(part)" "$R/dev/block/mapper/lumen_gapps_addon_a"; run
    expect_prop sys.lumen.gapps_addon ok; [ "$(overlays)" = 6 ] || fail "$(overlays) overlays"
    end
  fi
  if want ok_failed_once; then
    # one earlier start of this slot did not complete (the counter includes this start): still on
    begin ok_failed_once; mkdir -p "$R/metadata/lumen_rescue"; echo "2 _b" > "$R/metadata/lumen_rescue/count"; run
    expect_prop sys.lumen.gapps_addon ok
    end
  fi
  if want ok_other_slot_count; then
    begin ok_other_slot_count; mkdir -p "$R/metadata/lumen_rescue"; echo "5 _a" > "$R/metadata/lumen_rescue/count"; run
    expect_prop sys.lumen.gapps_addon ok
    end
  fi
  if want none_no_partition; then
    begin none_no_partition; rm -rf "$(part)"; run
    expect_prop sys.lumen.gapps_addon none; [ ! -s "$T/mount.log" ] && [ ! -s "$T/blockdev.log" ] || fail "mount / blockdev called"
    expect_prop sys.lumen.gapps none
    expect_log "none: no lumen_gapps_addon_b"
    end
  fi
  if want none_no_slot; then
    begin none_no_slot; printf '%s\n' ro.boot.slot_suffix= ro.lumen.gms=0 > "$T/props"; run
    expect_prop sys.lumen.gapps_addon none; [ ! -s "$T/mount.log" ] || fail "mount called"
    end
  fi
  if want skip_google_edition; then
    begin skip_google_edition; printf '%s\n' ro.boot.slot_suffix=_b ro.lumen.build_id=$BID > "$T/props"; run
    expect_prop sys.lumen.gapps_addon skip; [ ! -s "$T/mount.log" ] || fail "mount called"
    expect_prop sys.lumen.gapps builtin
    end
  fi
  if want off_marker; then
    begin off_marker; mkdir -p "$R/metadata/lumen_gapps_addon"; echo "3 _b $BID" > "$R/metadata/lumen_gapps_addon/off"; run
    expect_prop sys.lumen.gapps_addon off; [ ! -s "$T/mount.log" ] || fail "mount called"
    expect_log "turned off after failed starts of _b $BID"
    end
  fi
  if want off_marker_other_slot; then
    # the marker of the update slot _b that did not start; the gate rolled back to _a: Google services stay
    begin off_marker_other_slot; mkdir -p "$R/metadata/lumen_gapps_addon"; echo "3 _a $BID" > "$R/metadata/lumen_gapps_addon/off"; run
    expect_prop sys.lumen.gapps_addon ok; expect_log "ignoring $R/metadata/lumen_gapps_addon/off (_a $BID): another slot or build"
    [ "$(cat "$R/metadata/lumen_gapps_addon/off")" = "3 _a $BID" ] || fail "the marker changed"
    end
  fi
  if want off_marker_other_build; then
    # the same slot, written again with another build (a 'flash --keep-data' or a later update): Google services stay
    begin off_marker_other_build; mkdir -p "$R/metadata/lumen_gapps_addon"; echo "3 _b lumen-1.0.0-20261001p" > "$R/metadata/lumen_gapps_addon/off"; run
    expect_prop sys.lumen.gapps_addon ok; expect_log "(_b lumen-1.0.0-20261001p): another slot or build"
    end
  fi
  if want off_marker_no_build; then
    begin off_marker_no_build; mkdir -p "$R/metadata/lumen_gapps_addon"; echo "3 _b" > "$R/metadata/lumen_gapps_addon/off"; run
    expect_prop sys.lumen.gapps_addon ok; expect_log "(_b ?): another slot or build"
    end
  fi
  if want off_after_failed_starts; then
    begin off_after_failed_starts; mkdir -p "$R/metadata/lumen_rescue"; echo "3 _b" > "$R/metadata/lumen_rescue/count"; run
    expect_prop sys.lumen.gapps_addon off; [ ! -s "$T/mount.log" ] || fail "mount called"
    [ "$(cat "$R/metadata/lumen_gapps_addon/off" 2>/dev/null)" = "3 _b $BID" ] || fail "marker: $(cat "$R/metadata/lumen_gapps_addon/off" 2>&1)"
    expect_log "start 3 of _b in a row without a completed boot: from now on without Google services on _b $BID"
    end
  fi
  if want off_then_rollback; then
    # an update on _b fails 3 times (the marker), the OTA gate rolls back at its 4th attempt: the old build on _a
    # starts with its Google services; the failed slot and build would stay off
    begin off_then_rollback; mkdir -p "$R/metadata/lumen_rescue"; echo "3 _b" > "$R/metadata/lumen_rescue/count"; run
    expect_prop sys.lumen.gapps_addon off
    printf '%s\n' ro.boot.slot_suffix=_a ro.lumen.gms=0 ro.lumen.build_id=lumen-1.0.1-20261009enp > "$T/props"
    echo "1 _a" > "$R/metadata/lumen_rescue/count"; mv "$(part)" "$R/dev/block/mapper/lumen_gapps_addon_a"; run
    expect_prop sys.lumen.gapps_addon ok; [ "$(overlays)" = 6 ] || fail "$(overlays) overlays after the rollback"
    expect_prop ro.com.google.gmsversion 14_test
    end
  fi
  if want ota_slot_keeps_addon; then
    # an update slot (libsnapshot's indicator names the old slot _a) whose first two starts did not complete:
    # the third start is still the OTA gate's, which rolls back at its 4th attempt to _a with its Google
    # services. The add-on stays on, no marker: once this start completes, the updated build keeps them
    begin ota_slot_keeps_addon; mkdir -p "$R/metadata/lumen_rescue" "$R/metadata/ota"
    echo "3 _b" > "$R/metadata/lumen_rescue/count"; echo "_a" > "$R/metadata/ota/snapshot-boot"; run
    expect_prop sys.lumen.gapps_addon ok; [ "$(overlays)" = 6 ] || fail "$(overlays) overlays, want 6"
    [ ! -e "$R/metadata/lumen_gapps_addon/off" ] || fail "marker on an update slot: $(cat "$R/metadata/lumen_gapps_addon/off")"
    expect_log "start 3 of _b in a row without a completed boot, on an update slot: Google services stay on"
    # the start completed (vold marked the slot, the merge ended, the indicator is gone): the next start
    rm -f "$R/metadata/ota/snapshot-boot"; echo "1 _b" > "$R/metadata/lumen_rescue/count"; rm -rf "$R/mnt/lumen_gapps_addon"
    : > "$T/mounts"; printf '%s\n' ro.boot.slot_suffix=_b ro.lumen.gms=0 ro.lumen.build_id=$BID > "$T/props"; run
    expect_prop sys.lumen.gapps_addon ok; [ "$(overlays)" = 6 ] || fail "$(overlays) overlays on the next start, want 6"
    end
  fi
  if want ota_slot_attempt4; then
    # the 4th start of the update slot (the gate rolls back in this same post-fs-data): still no marker
    begin ota_slot_attempt4; mkdir -p "$R/metadata/lumen_rescue" "$R/metadata/ota"
    echo "4 _b" > "$R/metadata/lumen_rescue/count"; echo "_a" > "$R/metadata/ota/snapshot-boot"; run
    expect_prop sys.lumen.gapps_addon ok; [ ! -e "$R/metadata/lumen_gapps_addon/off" ] || fail "marker written"
    end
  fi
  if want ota_slot_no_rollback_off; then
    # the gate cannot roll this slot back any more (marked successful, HAL failure, ...): the rule of a normal
    # slot, off with the marker
    begin ota_slot_no_rollback_off; mkdir -p "$R/metadata/lumen_rescue" "$R/metadata/ota" "$R/metadata/lumen_ota_v1"
    echo "3 _b" > "$R/metadata/lumen_rescue/count"; echo "_a" > "$R/metadata/ota/snapshot-boot"
    echo "_b marked successful" > "$R/metadata/lumen_ota_v1/no_rollback"; run
    expect_prop sys.lumen.gapps_addon off; [ "$(cat "$R/metadata/lumen_gapps_addon/off" 2>/dev/null)" = "3 _b $BID" ] || fail "no marker"
    end
  fi
  if want ota_slot_gate_off; then
    # an image with the OTA gate turned off (ro.lumen.ota.gate=0) has no rollback: the rule of a normal slot
    begin ota_slot_gate_off; mkdir -p "$R/metadata/lumen_rescue" "$R/metadata/ota"
    echo "3 _b" > "$R/metadata/lumen_rescue/count"; echo "_a" > "$R/metadata/ota/snapshot-boot"
    echo ro.lumen.ota.gate=0 >> "$T/props"; run
    expect_prop sys.lumen.gapps_addon off; [ -e "$R/metadata/lumen_gapps_addon/off" ] || fail "no marker"
    end
  fi
  if want ota_slot_indicator_own; then
    # the indicator names this slot (the update went to the other slot and was not started yet): a normal slot
    begin ota_slot_indicator_own; mkdir -p "$R/metadata/lumen_rescue" "$R/metadata/ota"
    echo "3 _b" > "$R/metadata/lumen_rescue/count"; echo "_b" > "$R/metadata/ota/snapshot-boot"; run
    expect_prop sys.lumen.gapps_addon off; [ -e "$R/metadata/lumen_gapps_addon/off" ] || fail "no marker"
    end
  fi
  if want log_ok; then
    # every boot run with the partition leaves one line in /metadata/lumen_gapps_addon/log.txt (logcat is gone after the
    # next restart): slot, build, start number, update slot or not, the result and the time it took
    begin log_ok; mkdir -p "$R/metadata/lumen_rescue"; echo "1 _b" > "$R/metadata/lumen_rescue/count"; run
    expect_prop sys.lumen.gapps_addon ok
    L=$R/metadata/lumen_gapps_addon/log.txt
    [ "$(wc -l < "$L" 2>/dev/null | tr -d ' ')" = 1 ] || fail "log: $(cat "$L" 2>&1)"
    grep -Eq "^[0-9]{4}-[0-9]{6} up 9s _b $BID start 1 update 0: ok: $NFILES files \(ext4\) \([0-9]+ ms\)$" "$L" \
      || fail "log line: $(cat "$L" 2>&1)"
    [ ! -e "$R/metadata/lumen_gapps_addon/off" ] || fail "marker written"
    end
  fi
  if want log_two_boots; then
    begin log_two_boots; run; printf '%s\n' ro.boot.slot_suffix=_b ro.lumen.gms=0 ro.lumen.build_id=$BID > "$T/props"
    rm -rf "$R/mnt/lumen_gapps_addon"; : > "$T/mounts"; run
    [ "$(grep -c ': ok: ' "$R/metadata/lumen_gapps_addon/log.txt" 2>/dev/null)" = 2 ] || fail "log: $(cat "$R/metadata/lumen_gapps_addon/log.txt" 2>&1)"
    end
  fi
  if want log_update_slot; then
    begin log_update_slot; mkdir -p "$R/metadata/lumen_rescue" "$R/metadata/ota"
    echo "3 _b" > "$R/metadata/lumen_rescue/count"; echo "_a" > "$R/metadata/ota/snapshot-boot"; run
    grep -q " _b $BID start 3 update 1: ok: " "$R/metadata/lumen_gapps_addon/log.txt" 2>/dev/null \
      || fail "log: $(cat "$R/metadata/lumen_gapps_addon/log.txt" 2>&1)"
    end
  fi
  if want log_off; then
    begin log_off; mkdir -p "$R/metadata/lumen_rescue"; echo "3 _b" > "$R/metadata/lumen_rescue/count"; run
    expect_prop sys.lumen.gapps_addon off
    grep -q " _b $BID start 3 update 0: off: start 3 of _b in a row" "$R/metadata/lumen_gapps_addon/log.txt" 2>/dev/null \
      || fail "log: $(cat "$R/metadata/lumen_gapps_addon/log.txt" 2>&1)"
    end
  fi
  if want log_off_marker; then
    begin log_off_marker; mkdir -p "$R/metadata/lumen_gapps_addon"; echo "3 _b $BID" > "$R/metadata/lumen_gapps_addon/off"; run
    grep -q ": off: turned off after failed starts of _b $BID" "$R/metadata/lumen_gapps_addon/log.txt" 2>/dev/null \
      || fail "log: $(cat "$R/metadata/lumen_gapps_addon/log.txt" 2>&1)"
    end
  fi
  if want log_bad; then
    begin log_bad; : > "$T/mount_fail_ext4"; run
    expect_prop sys.lumen.gapps_addon bad:mount
    grep -q ": bad:mount: $(part) (repair:refused magic) ([0-9]* ms)$" "$R/metadata/lumen_gapps_addon/log.txt" 2>/dev/null \
      || fail "log: $(cat "$R/metadata/lumen_gapps_addon/log.txt" 2>&1)"
    end
  fi
  if want log_slow; then
    # the budget used up: the line says where and how long it took
    begin log_slow; slow find 150; run
    expect_prop sys.lumen.gapps_addon bad:slow
    grep -q ": bad:slow: [0-9]* ms, at " "$R/metadata/lumen_gapps_addon/log.txt" 2>/dev/null \
      || fail "log: $(cat "$R/metadata/lumen_gapps_addon/log.txt" 2>&1)"
    end
  fi
  if want log_none_nothing; then
    # no partition (most projectors) or the Google edition: nothing is written at all
    begin log_none_nothing; rm -rf "$(part)"; run
    expect_prop sys.lumen.gapps_addon none; [ ! -e "$R/metadata/lumen_gapps_addon" ] || fail "wrote $(ls -R "$R/metadata/lumen_gapps_addon")"
    end
  fi
  if want log_skip_nothing; then
    begin log_skip_nothing; printf '%s\n' ro.boot.slot_suffix=_b ro.lumen.build_id=$BID > "$T/props"; run
    expect_prop sys.lumen.gapps_addon skip; [ ! -e "$R/metadata/lumen_gapps_addon" ] || fail "wrote $(ls -R "$R/metadata/lumen_gapps_addon")"
    end
  fi
  if want log_rotate; then
    # at 16 KiB the log moves to log.old, so it never grows
    begin log_rotate; mkdir -p "$R/metadata/lumen_gapps_addon"
    head -c 17000 /dev/zero | tr '\0' 'x' > "$R/metadata/lumen_gapps_addon/log.txt"; run
    expect_prop sys.lumen.gapps_addon ok
    [ "$(wc -c < "$R/metadata/lumen_gapps_addon/log.old" 2>/dev/null | tr -d ' ')" = 17000 ] || fail "log.old: $(ls -l "$R/metadata/lumen_gapps_addon")"
    [ "$(wc -l < "$R/metadata/lumen_gapps_addon/log.txt" | tr -d ' ')" = 1 ] || fail "log.txt not started over"
    end
  fi
  if want log_unwritable; then
    # /metadata cannot be written: the run is the same, no output (end checks), no marker problem
    begin log_unwritable; mkdir -p "$R/metadata/lumen_gapps_addon"; : > "$R/metadata/lumen_gapps_addon/log.txt"
    chmod 0444 "$R/metadata/lumen_gapps_addon/log.txt"; chmod 0555 "$R/metadata/lumen_gapps_addon"; run
    expect_prop sys.lumen.gapps_addon ok; [ "$(overlays)" = 6 ] || fail "$(overlays) overlays, want 6"
    chmod 0755 "$R/metadata/lumen_gapps_addon"; chmod 0644 "$R/metadata/lumen_gapps_addon/log.txt"
    end
  fi
  if want bad_allow; then
    begin bad_allow; rm -f "$R/system/etc/lumen/gapps_allow.txt"; run
    expect_prop sys.lumen.gapps_addon bad:allow; [ ! -s "$T/mount.log" ] || fail "mount called"
    end
  fi
  if want bad_config; then
    begin bad_config; rm -f "$R/system/etc/lumen/gapps/sysconfig/lumen-gapps-addon.xml"; run
    expect_prop sys.lumen.gapps_addon bad:config; [ ! -s "$T/mount.log" ] || fail "mount called"
    end
  fi
  if want bad_mount; then
    begin bad_mount; : > "$T/mount_fail_ext4"; run
    expect_prop sys.lumen.gapps_addon bad:mount; expect_nothing_mounted
    end
  fi
  if want bad_manifest_missing; then
    begin bad_manifest_missing; rm -f "$(mf)"; run
    expect_prop sys.lumen.gapps_addon bad:manifest; expect_nothing_mounted
    grep -qx "umount $R/mnt/lumen_gapps_addon" "$T/umount.log" || fail "the partition was not unmounted"
    end
  fi
  if want bad_manifest_big; then
    begin bad_manifest_big; head -c 20000 /dev/zero | tr '\0' '#' >> "$(mf)"; run
    expect_prop sys.lumen.gapps_addon bad:manifest; expect_log "larger than 16 KiB"; expect_nothing_mounted
    end
  fi
  if want bad_manifest_line; then
    begin bad_manifest_line; sed -i.bak '$d' "$(mf)"; rm -f "$(mf).bak"; run
    expect_prop sys.lumen.gapps_addon bad:manifest; expect_log "file lines differ"; expect_nothing_mounted
    end
  fi
  if want bad_manifest_two_zips; then
    begin bad_manifest_two_zips; z=$(grep '^zip=' "$(mf)"); echo "$z" >> "$(mf)"; run   # GNU grep refuses FILE >> FILE
    expect_prop sys.lumen.gapps_addon bad:manifest; expect_nothing_mounted
    end
  fi
  if want bad_zip; then
    begin bad_zip; sed -i.bak "s/^zip=$ZSHA /zip=$(echo "$ZSHA" | tr '0-9a-f' 'f0-9a-e') /" "$(mf)"; rm -f "$(mf).bak"; run
    expect_prop sys.lumen.gapps_addon bad:zip; expect_nothing_mounted
    end
  fi
  if want bad_size; then
    begin bad_size; echo tampered >> "$(part)/product/priv-app/Tubesky/Tubesky.apk"; run
    expect_prop sys.lumen.gapps_addon bad:size; expect_log "bad:size: product/priv-app/Tubesky/Tubesky.apk"; expect_nothing_mounted
    end
  fi
  if want bad_missing; then
    begin bad_missing; rm -f "$(part)/system/app/GoogleExtShared/GoogleExtShared.apk"; run
    expect_prop sys.lumen.gapps_addon bad:missing; expect_nothing_mounted
    end
  fi
  if want bad_symlink; then
    # a listed file that is a symlink (to a file of the right size outside the partition)
    begin bad_symlink; f=$(part)/product/app/talkback/talkback.apk; cp "$f" "$T/outside.apk"; rm -f "$f"
    ln -s "$T/outside.apk" "$f"; run
    expect_prop sys.lumen.gapps_addon bad:missing; expect_nothing_mounted
    end
  fi
  if want bad_extra_file; then
    begin bad_extra_file; echo x > "$(part)/product/etc/sysconfig/extra.xml"; run
    expect_prop sys.lumen.gapps_addon bad:entry; expect_nothing_mounted
    end
  fi
  if want bad_extra_link; then
    begin bad_extra_link; ln -s /system/bin/sh "$(part)/product/sh"; run
    expect_prop sys.lumen.gapps_addon bad:entry; expect_log "bad:entry: product/sh"; expect_nothing_mounted
    end
  fi
  if want bad_extra_dir; then
    begin bad_extra_dir; mkdir -p "$(part)/product/framework"; run
    expect_prop sys.lumen.gapps_addon bad:entry; expect_log "directories differ"; expect_nothing_mounted
    end
  fi
  if want bad_overlay; then
    # the 5th overlay fails: the four before it and the partition are unmounted again, nothing is set
    begin bad_overlay; echo "$SA" > "$T/overlay_fail"; run
    expect_prop sys.lumen.gapps_addon bad:overlay; expect_nothing_mounted
    [ "$(sed -n 's/^umount //p' "$T/umount.log" | tr '\n' ' ')" = "$R$SEE $R$SEP $R$PR $R$SC $R/mnt/lumen_gapps_addon " ] \
      || fail "undo order: $(tr '\n' ' ' < "$T/umount.log")"
    [ -z "$(prop sys.lumen.gapps_addon.zip)" ] || fail "sys.lumen.gapps_addon.zip set"
    end
  fi
  if want ok_no_clock; then
    begin ok_no_clock; rm -f "$R/proc/uptime"; run
    expect_prop sys.lumen.gapps_addon ok
    end
  fi
  if want ok_within_budget; then
    # every find takes 50 ms (about 27 of them, 1.35 s): within the 2 s budget
    begin ok_within_budget; slow find 5; run
    expect_prop sys.lumen.gapps_addon ok; [ "$(overlays)" = 6 ] || fail "$(overlays) overlays"
    end
  fi
  if want bad_slow_mount; then
    # the ext4 mount takes 2.5 s: the run stops before its first find, the partition is unmounted again
    begin bad_slow_mount; slow mount 250 ext4; run
    expect_prop sys.lumen.gapps_addon bad:slow; expect_log "bad:slow: 2500 ms, at MANIFEST"; expect_nothing_mounted
    grep -qx "umount $R/mnt/lumen_gapps_addon" "$T/umount.log" || fail "the partition was not unmounted"
    end
  fi
  if want bad_slow_files; then
    # every find takes 100 ms: the budget runs out at the 20th listed file (the MANIFEST size check is the 1st find)
    begin bad_slow_files; slow find 10; run
    f20=$(awk '$1 !~ /^#/ && $1 !~ /^zip=/ && NF == 3 { if (++n == 20) print $3 }' "$ALLOW")
    expect_prop sys.lumen.gapps_addon bad:slow; expect_log "bad:slow: 2000 ms, at $f20\$"; expect_nothing_mounted
    [ -z "$(prop sys.lumen.gapps_addon.zip)" ] || fail "sys.lumen.gapps_addon.zip set"
    end
  fi
  if want bad_slow_overlay; then
    # every overlay mount takes 1 s: the third one is not started, the two before it and the partition go
    begin bad_slow_overlay; slow mount 100 overlay; run
    expect_prop sys.lumen.gapps_addon bad:slow; expect_log "at overlay $SEP"; expect_nothing_mounted
    [ "$(sed -n 's/^umount //p' "$T/umount.log" | tr '\n' ' ')" = "$R$PR $R$SC $R/mnt/lumen_gapps_addon " ] \
      || fail "undo order: $(tr '\n' ' ' < "$T/umount.log")"
    end
  fi
  if want check_no_budget; then
    # 'check' (the installer, on a running system) has no time budget
    begin check_no_budget; KEEP_OUT=1; slow find 10; run check
    [ "$RC" = 0 ] || fail "check exit $RC: $(cat "$T/out")"
    end
  fi
  if want bad_overlay_target; then
    begin bad_overlay_target; rmdir "$R$SEPM"; run
    expect_prop sys.lumen.gapps_addon bad:overlay; expect_nothing_mounted
    end
  fi
  if want check_ok; then
    begin check_ok; KEEP_OUT=1; run check
    [ "$RC" = 0 ] || fail "check exit $RC"
    [ "$(cat "$T/out")" = "ok: $NFILES files of MindTheGapps-14.0.0-arm64-ATV-full-20240523_192016.zip (ext4)" ] || fail "check said: $(cat "$T/out")"
    [ ! -s "$T/setprop.log" ] || fail "check set properties: $(cat "$T/setprop.log")"
    [ ! -s "$T/blockdev.log" ] || fail "check changed the read-only flag"
    grep -q "^mount -t ext4 -o ro,nosuid,nodev,context=u:object_r:system_file:s0 $(part) $R/mnt/lumen_gapps_addon_check$" "$T/mount.log" \
      || fail "check mount: $(cat "$T/mount.log")"
    expect_nothing_mounted
    end
  fi
  if want check_bad; then
    begin check_bad; KEEP_OUT=1; echo tampered >> "$(part)/product/overlay/ATVOverlay.apk"; run check
    [ "$RC" = 1 ] || fail "check exit $RC"
    [ "$(cat "$T/out")" = "bad:size: product/overlay/ATVOverlay.apk" ] || fail "check said: $(cat "$T/out")"
    [ ! -s "$T/setprop.log" ] || fail "check set properties"
    expect_nothing_mounted
    end
  fi
  if want check_ignores_marker; then
    begin check_ignores_marker; KEEP_OUT=1; mkdir -p "$R/metadata/lumen_gapps_addon"; echo "3 _b" > "$R/metadata/lumen_gapps_addon/off"; run check
    [ "$RC" = 0 ] || fail "check exit $RC: $(cat "$T/out")"
    end
  fi
}

# the image's allow-list and the installer's are one file; its rules (release/ota/gapps_allow.py); the fill
# script writes nothing in its 'pre' step and refuses an unknown zip or a used partition
if [ -z "$ONLY" ] || [ "$ONLY" = allowlist ]; then
  CASE=allowlist; CFAIL=0
  cmp -s "$IMG/gapps_allow.txt" "$GSI/installer/lib/gapps_allow.txt" || fail "installer/lib/gapps_allow.txt differs from release/ota/image/gapps_allow.txt"
  set --
  for z in "$GSI"/lineage/gapps/MindTheGapps-*-arm64-ATV-*.zip; do [ -f "$z" ] && set -- "$@" "$z"; done
  python3 "$GSI/release/ota/gapps_allow.py" check "$IMG/gapps_allow.txt" "$@" > "$WORK/allow.out" 2>&1 || fail "$(cat "$WORK/allow.out")"
  [ $# -gt 0 ] && echo "     (with the local MindTheGapps zip: $(cat "$WORK/allow.out"))"
  python3 "$GSI/release/ota/gapps_allow.py" check "$ALLOW" "$ZIP" > "$WORK/allow2.out" 2>&1 || fail "test list: $(cat "$WORK/allow2.out")"
  # the rules refuse: a file the no-Google edition keeps, gapps.rc, a wrong part=, a path outside the trees, a
  # zip whose block differs from its contents
  python3 - "$GSI/release/ota" "$ALLOW" "$WORK" "$WORK/fx/other/"*.zip <<'PY' > "$WORK/allow3.out" 2>&1 || fail "negative rules: $(cat "$WORK/allow3.out")"
import re, sys
sys.path.insert(0, sys.argv[1])
import gapps_allow as g
src, work, other = sys.argv[2], sys.argv[3], sys.argv[4]
text = open(src).read()
def errs(t, zips=()):
    p = work + "/neg.txt"
    open(p, "w").write(t)
    return g.check(p, zips)
lines = text.splitlines()
i = next(n for n, l in enumerate(lines) if l.startswith("zip="))
f = lines[i + 1].split()
cases = {
    "kept file": text.replace(lines[i + 1], f"{f[0]} {f[1]} product/app/Webview/webview.apk"),
    "gapps.rc": text.replace(lines[i + 1], f"{f[0]} {f[1]} product/etc/init/gapps.rc"),
    "outside": text.replace(lines[i + 1], f"{f[0]} {f[1]} vendor/app/x/x.apk"),
    "part": re.sub(r"part=\d+", "part=1048576", text),
}
for name, t in cases.items():
    assert errs(t), name
# the other zip has the same name but other contents: its sha256 has no block
assert any("has no block" in e for e in errs(text, [other])), "other zip"
assert not errs(text), errs(text)
print("negative rules ok")
PY
  if [ "$CFAIL" = 0 ]; then PASS=$((PASS + 1)); echo "ok   - allowlist"; else FAIL=$((FAIL + 1)); echo "FAIL - allowlist"; fi
fi
if [ -z "$ONLY" ] || [ "$ONLY" = fill ]; then
  SHN=sh; CASE=fill_pre; CFAIL=0; SH=sh
  begin fill_pre
  rm -rf "$(part)"; mkdir -p "$(part)/lost+found"
  o=$(env Z9X_ROOT="$R" Z9X_T="$T" PATH="$BIN:$PATH" sh "$FILL" pre "$ZSHA" 1000 2>&1); [ "$o" = "OK pre $NFILES files" ] || fail "pre: $o"
  [ ! -s "$T/mount.log" ] && [ "$(ls -A "$(part)")" = lost+found ] || fail "pre wrote something"
  OTHER=$(sha256sum "$WORK/fx/other/"*.zip | cut -d' ' -f1)
  o=$(env Z9X_ROOT="$R" Z9X_T="$T" PATH="$BIN:$PATH" sh "$FILL" pre "$OTHER" 1000 2>&1)
  [ "$o" = "FAIL this zip is not in the projector's gapps_allow.txt" ] || fail "unknown zip: $o"
  cp "$WORK/fx/other/"*.zip "$R/data/local/tmp/lumen-gapps/gapps.zip"
  o=$(env Z9X_ROOT="$R" Z9X_T="$T" PATH="$BIN:$PATH" sh "$FILL" fill "$ZSHA" 2>&1)
  case "$o" in "FAIL the zip on the projector has sha256 '$OTHER'") ;; *) fail "fill with another zip: $o" ;; esac
  [ ! -s "$T/mount.log" ] || fail "fill mounted although the zip is wrong"
  cp "$ZIP" "$R/data/local/tmp/lumen-gapps/gapps.zip"; echo stale > "$(part)/stale"
  o=$(env Z9X_ROOT="$R" Z9X_T="$T" PATH="$BIN:$PATH" sh "$FILL" fill "$ZSHA" 2>&1)
  [ "$o" = "FAIL lumen_gapps_addon_b is not empty (it must be formatted first)" ] || fail "fill of a used partition: $o"
  [ ! -s "$T/mounts" ] || fail "left mounted: $(cat "$T/mounts")"
  printf '%s\n' ro.boot.slot_suffix=_b > "$T/props"
  o=$(env Z9X_ROOT="$R" Z9X_T="$T" PATH="$BIN:$PATH" sh "$FILL" pre "$ZSHA" 1000 2>&1)
  [ "$o" = "FAIL not Lumen OS without Google" ] || fail "Google edition: $o"
  if [ "$CFAIL" = 0 ]; then PASS=$((PASS + 1)); echo "ok   - fill_pre"; else FAIL=$((FAIL + 1)); echo "FAIL - fill_pre"; fi
fi

for SH in ${GAPPS_SHELLS:-sh dash ksh}; do   # GAPPS_SHELLS: fewer shells (gapps_mutate.py runs sh only)
  command -v $SH >/dev/null 2>&1 || continue
  SHN=$SH
  cases
done
echo "gapps: $PASS passed, $FAIL failed"
[ "$FAIL" = 0 ]
