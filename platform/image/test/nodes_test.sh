#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Host test of the Lumen root node helper (platform/image/lumen_nodes.sh, lumen_nodes.rc) on a fake root: getprop /
# setprop / pm are shims, the Core APK is a real zip (unzip -p reads its declared list).
# Checks: only Lumen Core's own request is taken (package name, platform signer, owner uid, token, no symlink); only
# what the installed APK declares (one path segment or property word per *, bad patterns skipped); the image's fence
# even for a declared name (block, storage, bus, firmware, debug, DLP, factory, calibration, power state, driver
# binding, panic, core_pattern; a symlink out of the fence; Lumen properties only, never the watchdog's); values
# printable and short, at most 32 lines; nothing done when one line is refused; a failure named by its line; a request
# that came while one ran; the journal trim; the rc.   sh platform/image/test/nodes_test.sh
# NODES_SH=<host mksh> runs the helper with Android's shell.
set -eu
HERE=$(cd "$(dirname "$0")" && pwd)
G=$(cd "$HERE/../../.." && pwd)
SCRIPT="${NODES_SCRIPT:-$G/platform/image/lumen_nodes.sh}"
RC="$G/platform/image/lumen_nodes.rc"
W=$(mktemp -d "${TMPDIR:-/tmp}/lumen_nodes.XXXXXX") && [ -d "$W" ] || { echo "FAIL cannot create a temp dir" >&2; exit 2; }
: "${W:?}"
trap 'rm -rf "$W"' EXIT
R=$W/root
B=$W/bin
TAB=$(printf '\t')
ME=$(id -u)
LSH=${NODES_SH:-sh}
CORE_DATA=/data/user/0/org.lumen.projector
APK=/data/app/~~a1/org.lumen.projector-b2/base.apk
LC_ALL=C
export LC_ALL

mkdir -p "$B" "$W/props" "$W/fail" "$W/apk/assets/lumen_core" "$R/data/system" "$R/data/app/~~a1/org.lumen.projector-b2" \
  "$R$CORE_DATA/files/lumen_nodes" "$R/sys/class/lumen_test/a" "$R/sys/class/lumen_test/a/b" "$R/sys/block/mmcblk0/queue" \
  "$R/sys/devices/platform/vendor_dlpc/ctl" "$R/proc/sys/kernel" "$R/proc/sys/vm" "$R/sys/devices/lumen_fan" "$W/outside"
cat > "$B/getprop" <<EOF
#!/bin/sh
if [ "\$1" = sys.lumen.nodes.req ] && [ -f "$W/queue" ]; then
  n=\$(cat "$W/queue.n" 2>/dev/null || echo 0); n=\$((n + 1)); echo "\$n" > "$W/queue.n"
  sed -n "\${n}p" "$W/queue" | grep . || tail -n 1 "$W/queue"
  exit 0
fi
cat "$W/props/\$1" 2>/dev/null || true
EOF
cat > "$B/setprop" <<EOF
#!/bin/sh
[ -f "$W/fail/\$1" ] && exit 1
printf '%s' "\$2" > "$W/props/\$1"
echo "setprop \$1 \$2" >> "$W/calls"
EOF
cat > "$B/pm" <<EOF
#!/bin/sh
[ "\$1" = path ] && [ "\$2" = "\$(cat "$W/pm_pkg" 2>/dev/null)" ] && echo "package:$APK"
exit 0
EOF
chmod +x "$B"/*
PATH=$B:$PATH
export PATH

pass=0; fail=0
check() {
  if [ "$2" = "$3" ]; then pass=$((pass + 1)); else fail=$((fail + 1)); echo "FAIL $1: got [$2] want [$3]"; fi
}
has() {
  if grep -qF -- "$3" "$2" 2>/dev/null; then pass=$((pass + 1)); else fail=$((fail + 1)); echo "FAIL $1: [$3] not in $2"; fi
}
hasnt() {
  if grep -qF -- "$3" "$2" 2>/dev/null; then fail=$((fail + 1)); echo "FAIL $1: [$3] in $2"; else pass=$((pass + 1)); fi
}

# the APK's declared list (wall 2)
declare_list() {
  printf '%s\n' "$@" > "$W/apk/assets/lumen_core/root_nodes.tsv"
  rm -f "$R$APK"
  (cd "$W/apk" && zip -qr "$R$APK" .)
}
DEFAULT_LIST="# kind<TAB>pattern
node${TAB}/sys/class/lumen_test/*/value
node${TAB}/sys/class/lumen_test/level
node${TAB}/proc/sys/vm/swappiness
node${TAB}/sys/block/mmcblk0/queue/read_ahead_kb
node${TAB}/sys/devices/platform/vendor_dlpc/ctl/mode
node${TAB}/proc/sys/kernel/core_pattern
node${TAB}/sys/class/lumen_test/link
node${TAB}/sys/class/lumen_test/away
node${TAB}/sys/class/lumen_test/rofile
node${TAB}/sys/class/lumen_test/bad[x]
prop${TAB}persist.lumen.feature.*
prop${TAB}sys.lumen.fan.speed
prop${TAB}persist.lumen.core.refused
prop${TAB}sys.lumen.core.health
prop${TAB}persist.sys.lumen
prop${TAB}ro.lumen.version
prop${TAB}vendor.lumen.wb"

reset() {
  rm -rf "$W/props" "$W/calls" "$W/queue" "$W/queue.n" "$W/fail" "$R/data/lumen" "$R$CORE_DATA/files/lumen_nodes/req"
  mkdir -p "$W/props" "$W/fail"
  for f in a/value a/b/value level link_target away_target rofile; do printf 'old' > "$R/sys/class/lumen_test/$f"; done
  printf 'old' > "$R/proc/sys/vm/swappiness"; printf 'old' > "$R/proc/sys/kernel/core_pattern"
  printf 'old' > "$R/sys/block/mmcblk0/queue/read_ahead_kb"; printf 'old' > "$R/sys/devices/platform/vendor_dlpc/ctl/mode"
  printf 'old' > "$W/outside/secret"
  rm -f "$R/sys/class/lumen_test/link" "$R/sys/class/lumen_test/away"
  ln -s "$R/sys/block/mmcblk0/queue/read_ahead_kb" "$R/sys/class/lumen_test/link"
  ln -s "$W/outside/secret" "$R/sys/class/lumen_test/away"
  chmod 0644 "$R/sys/class/lumen_test/rofile"
  echo "org.lumen.projector $ME 0 $CORE_DATA platform:privapp:targetSdkVersion=34 3003" > "$R/data/system/packages.list"
  echo org.lumen.projector > "$W/pm_pkg"
  declare_list "$DEFAULT_LIST"
}
# request TOKEN LINE...: Core's request file and the property
request() {
  tok=$1; shift
  { echo "req $tok"; for l in "$@"; do printf '%s\n' "$l"; done; } > "$R$CORE_DATA/files/lumen_nodes/req"
  printf '%s' "$tok" > "$W/props/sys.lumen.nodes.req"
}
run() { LUMEN_NODES_ROOT=$R "$LSH" "$SCRIPT" > "$W/out" 2>&1 || true; }
done_is() { cat "$W/props/sys.lumen.nodes.done" 2>/dev/null || echo none; }
node() { cat "$R$1"; }
prop() { cat "$W/props/$1" 2>/dev/null || echo unset; }

# --- nothing asked: nothing done
reset
run
check "no request" "$(done_is)" none
printf 'bad token!' > "$W/props/sys.lumen.nodes.req"
run
check "a token with other characters is no request" "$(done_is)" none
printf '%s' "t$(printf '%040d' 0)" > "$W/props/sys.lumen.nodes.req"
run
check "a token over 40 characters is no request" "$(done_is)" none
printf '%s' "$(printf '%040d' 0)" > "$W/props/sys.lumen.nodes.req"
run
check "a token of 40 characters is a request (no Core file: refused)" "$(done_is)" "$(printf '%040d' 0) refused caller"

# --- a good request: nodes written, properties set, in order, journal
reset
request r1 "write /sys/class/lumen_test/a/value 42" "write /sys/class/lumen_test/level high mode" \
  "write /proc/sys/vm/swappiness 10" "prop persist.lumen.feature.x on" "prop sys.lumen.fan.speed 3" "prop vendor.lumen.wb 1 2 3"
run
check "good: answer" "$(done_is)" "r1 ok"
check "good: node" "$(node /sys/class/lumen_test/a/value)" 42
check "good: a value with spaces" "$(node /sys/class/lumen_test/level)" "high mode"
check "good: sysctl" "$(node /proc/sys/vm/swappiness)" 10
check "good: persist prop" "$(prop persist.lumen.feature.x)" on
check "good: sys prop" "$(prop sys.lumen.fan.speed)" 3
check "good: vendor prop with spaces" "$(prop vendor.lumen.wb)" "1 2 3"
has "good: journal" "$R/data/lumen/nodes.log" "r1 write /sys/class/lumen_test/a/value"
has "good: journal prop" "$R/data/lumen/nodes.log" "r1 prop persist.lumen.feature.x"
check "good: in order" "$(grep -c 'setprop persist.lumen.feature.x\|setprop sys.lumen.fan.speed' "$W/calls")" 2

# --- the caller (wall 1)
caller() {   # name packages.list-line answer
  reset
  echo "$2" > "$R/data/system/packages.list"
  echo "${2%% *}" > "$W/pm_pkg"
  request c1 "write /sys/class/lumen_test/level new"
  run
  check "caller $1" "$(done_is)" "$3"
  check "caller $1: nothing written" "$(node /sys/class/lumen_test/level)" "$4"
}
caller "Core" "org.lumen.projector $ME 0 $CORE_DATA platform:privapp:targetSdkVersion=34" "c1 ok" new
caller "a line's Core" "org.lumen.line.projector $ME 0 $CORE_DATA platform:targetSdkVersion=34" "c1 ok" new
caller "seinfo platform alone" "org.lumen.projector $ME 0 $CORE_DATA platform" "c1 ok" new
caller "another uid" "org.lumen.projector $((ME + 1)) 0 $CORE_DATA platform:privapp" "c1 refused caller" old
caller "not platform-signed" "org.lumen.projector $ME 0 $CORE_DATA default:targetSdkVersion=34" "c1 refused caller" old
caller "a look-alike name" "org.lumen.projectorx $ME 0 $CORE_DATA platform:privapp" "c1 refused caller" old
caller "two words before projector" "org.lumen.a.b.projector $ME 0 $CORE_DATA platform:privapp" "c1 refused caller" old
caller "another app" "org.lumen.store $ME 0 $CORE_DATA platform:privapp" "c1 refused caller" old
caller "a uid that is no number" "org.lumen.projector x$ME 0 $CORE_DATA platform:privapp" "c1 refused caller" old
caller "a short line" "org.lumen.projector $ME 0 $CORE_DATA" "c1 refused caller" old
reset
request c2 "write /sys/class/lumen_test/level new"
printf 'c3' > "$W/props/sys.lumen.nodes.req"
run
check "another token than the file's" "$(done_is)" "c3 refused caller"
check "another token: nothing written" "$(node /sys/class/lumen_test/level)" old
reset
request c4 "write /sys/class/lumen_test/level new"
mv "$R$CORE_DATA/files/lumen_nodes/req" "$W/req.real"
ln -s "$W/req.real" "$R$CORE_DATA/files/lumen_nodes/req"
run
check "a request file that is a symlink" "$(done_is)" "c4 refused caller"
rm -f "$R$CORE_DATA/files/lumen_nodes/req"

# --- the declared list (wall 2)
reset
rm -f "$R$APK"; (cd "$W" && mkdir -p empty && cd empty && echo x > x && zip -q "$R$APK" x)
request d1 "write /sys/class/lumen_test/level new"
run
check "an APK without the list" "$(done_is)" "d1 refused list"
reset
echo other.package > "$W/pm_pkg"
request d2 "write /sys/class/lumen_test/level new"
run
check "pm knows no path" "$(done_is)" "d2 refused list"
reset
request d3 "write /sys/class/lumen_test/a/b/value new"
run
check "* is one path segment" "$(done_is)" "d3 refused undeclared"
reset
request d4 "prop persist.lumen.feature.x.y on"
run
check "* is one property word" "$(done_is)" "d4 refused undeclared"
reset
request d5 "prop persist.lumen.featurex on"
run
check "a property just beside a pattern" "$(done_is)" "d5 refused undeclared"
reset
request d6 "write /sys/class/lumen_test/levels new"
run
check "a node just beside a declared one" "$(done_is)" "d6 refused undeclared"
reset
request d7 "write /sys/class/lumen_test/badx new"
run
check "a pattern with other characters is skipped" "$(done_is)" "d7 refused undeclared"
reset
request d8 "write /sys/class/lumen_test/rofile new"
declare_list "node${TAB}/sys/class/lumen_test/level"
request d8 "write /sys/class/lumen_test/rofile new"
run
check "a node the list does not name" "$(done_is)" "d8 refused undeclared"
reset
declare_list "prop${TAB}persist.lumen.feature.*" "node${TAB}/sys/class/lumen_test/level"
request d9 "write /sys/class/lumen_test/level new" "prop persist.lumen.feature.x on"
run
check "a list read from the APK the package has now" "$(done_is)" "d9 ok"
reset
declare_list "node /sys/class/lumen_test/level"
request d10 "write /sys/class/lumen_test/level new"
run
check "a list row needs the tab" "$(done_is)" "d10 refused undeclared"

# --- the image's fence (wall 3), even for declared names
fence() {   # name line
  reset
  request f1 "write /sys/class/lumen_test/level new" "$2"
  run
  check "fence $1" "$(done_is)" "f1 refused fence"
  check "fence $1: nothing written" "$(node /sys/class/lumen_test/level)" old
}
fence "a block node" "write /sys/block/mmcblk0/queue/read_ahead_kb 4096"
fence "the DLP controller" "write /sys/devices/platform/vendor_dlpc/ctl/mode 1"
fence "core_pattern" "write /proc/sys/kernel/core_pattern x"
fence "a symlink into a block node" "write /sys/class/lumen_test/link 4096"
fence "a symlink out of the root" "write /sys/class/lumen_test/away x"
fence "outside /sys" "write /data/lumen/x 1"
fence "dot dot" "write /sys/class/lumen_test/../lumen_test/level new"
fence "the watchdog's persist" "prop persist.lumen.core.refused 5"
fence "the watchdog's health" "prop sys.lumen.core.health x"
fence "a system property" "prop persist.sys.lumen x"
fence "a read-only property" "prop ro.lumen.version 1"
fence "upper case" "prop persist.lumen.Feature x"
fence "a property ending in a dot" "prop persist.lumen.feature. x"
check "fence: the DLP node untouched" "$(node /sys/devices/platform/vendor_dlpc/ctl/mode)" old
check "fence: the block node untouched" "$(node /sys/block/mmcblk0/queue/read_ahead_kb)" old
check "fence: outside untouched" "$(cat "$W/outside/secret")" old
check "fence: no watchdog property" "$(prop persist.lumen.core.refused)" unset
for n in /sys/firmware/x /sys/kernel/debug/x /sys/bus/i2c/devices/1-001b/x /sys/class/spi_master/x /sys/power/state \
  /sys/bus/platform/drivers/x/bind /sys/bus/platform/drivers/x/unbind /sys/devices/x/uevent /sys/devices/x/driver_override \
  /proc/sys/kernel/modules_disabled /proc/sys/kernel/sysrq /proc/sys/kernel/panic /proc/sys/kernel/modprobe \
  /sys/devices/factory/x /sys/devices/calibration/x /sys/devices/x/efuse /sys/devices/x/otp /sys/class/mmc_host/x \
  /sys/devices/x/flash_mode /proc/sys/kernel/usermodehelper/bset /sys/devices/x/reboot_mode; do
  if LUMEN_NODES_ROOT=$R "$LSH" -c "$(sed -n '/^fenced_node()/,/^}/p' "$SCRIPT"); fenced_node '$n'"; then
    fail=$((fail + 1)); echo "FAIL fence lets $n through"
  else pass=$((pass + 1)); fi
done
for n in /sys/class/lumen_test/level /proc/sys/vm/swappiness /sys/devices/platform/fan/speed; do
  if LUMEN_NODES_ROOT=$R "$LSH" -c "$(sed -n '/^fenced_node()/,/^}/p' "$SCRIPT"); fenced_node '$n'"; then
    pass=$((pass + 1)); else fail=$((fail + 1)); echo "FAIL fence stops $n"; fi
done

# --- values and lines
value() {   # name line answer
  reset
  request v1 "write /sys/class/lumen_test/level new" "$2"
  run
  check "value $1" "$(done_is)" "$3"
}
value "a tab" "write /sys/class/lumen_test/a/value 1${TAB}2" "v1 refused value"
value "a control character" "write /sys/class/lumen_test/a/value 1$(printf '\033')2" "v1 refused value"
value "a non-ASCII byte" "write /sys/class/lumen_test/a/value 1$(printf '\303\251')" "v1 refused value"
value "no value" "write /sys/class/lumen_test/a/value" "v1 refused line"
value "an unknown verb" "chmod /sys/class/lumen_test/a/value 777" "v1 refused verb"
value "256 characters" "write /sys/class/lumen_test/a/value $(printf '%0256d' 0)" "v1 ok"
value "257 characters" "write /sys/class/lumen_test/a/value $(printf '%0257d' 0)" "v1 refused value"
value "a property of 91" "prop persist.lumen.feature.x $(printf '%091d' 0)" "v1 ok"
value "a property of 92" "prop persist.lumen.feature.x $(printf '%092d' 0)" "v1 refused value"
value "a missing node" "write /sys/class/lumen_test/none/value 1" "v1 refused missing"
reset
chmod 0444 "$R/sys/class/lumen_test/rofile"
request v2 "write /sys/class/lumen_test/rofile 1"
run
if [ "$ME" = 0 ]; then check "a read-only node (root writes anyway)" "$(done_is)" "v2 ok"
else check "a read-only node" "$(done_is)" "v2 refused missing"; fi
chmod 0644 "$R/sys/class/lumen_test/rofile"
reset
set -- ; i=0; while [ "$i" -lt 32 ]; do set -- "$@" "write /sys/class/lumen_test/level $i"; i=$((i + 1)); done
request l1 "$@"
run
check "32 lines" "$(done_is)" "l1 ok"
check "32 lines: the last value" "$(node /sys/class/lumen_test/level)" 31
reset
request l2 "$@" "write /sys/class/lumen_test/level 32"
run
check "33 lines" "$(done_is)" "l2 refused size"
check "33 lines: nothing written" "$(node /sys/class/lumen_test/level)" old
reset
request l3 "write /sys/class/lumen_test/level new" "prop persist.lumen.feature.x on" "write /sys/class/lumen_test/a/b/value x"
run
check "a refused last line: answer" "$(done_is)" "l3 refused undeclared"
check "a refused last line: no node written" "$(node /sys/class/lumen_test/level)" old
check "a refused last line: no property set" "$(prop persist.lumen.feature.x)" unset
has "a refused line in the journal" "$R/data/lumen/nodes.log" "l3 refused undeclared line 4"

# --- a failure is named by its line
reset
: > "$W/fail/sys.lumen.fan.speed"
request x1 "write /sys/class/lumen_test/level new" "prop sys.lumen.fan.speed 3" "prop persist.lumen.feature.x on"
run
check "a failed line" "$(done_is)" "x1 failed 3"
check "a failed line: the lines before are done" "$(node /sys/class/lumen_test/level)" new
check "a failed line: the lines after are not" "$(prop persist.lumen.feature.x)" unset

# --- a request that came while one ran
reset
request q1 "write /sys/class/lumen_test/level one"
printf 'q1\nq2\nq2\n' > "$W/queue"
cp "$R$CORE_DATA/files/lumen_nodes/req" "$W/req.q1"
cat > "$B/setprop" <<EOF
#!/bin/sh
[ -f "$W/fail/\$1" ] && exit 1
printf '%s' "\$2" > "$W/props/\$1"
echo "setprop \$1 \$2" >> "$W/calls"
if [ "\$1" = sys.lumen.nodes.done ] && [ "\$2" = "q1 ok" ]; then
  { echo "req q2"; echo "write /sys/class/lumen_test/level two"; } > "$R$CORE_DATA/files/lumen_nodes/req"
fi
EOF
run
check "the second request served" "$(done_is)" "q2 ok"
check "the second request's value" "$(node /sys/class/lumen_test/level)" two
has "the first request answered too" "$W/calls" "setprop sys.lumen.nodes.done q1 ok"
cat > "$B/setprop" <<EOF
#!/bin/sh
[ -f "$W/fail/\$1" ] && exit 1
printf '%s' "\$2" > "$W/props/\$1"
echo "setprop \$1 \$2" >> "$W/calls"
EOF
chmod +x "$B/setprop"

# --- a request that has its answer: init only looked for a newer one (lumen_nodes.rc)
reset
request e1 "write /sys/class/lumen_test/level new"
run
printf 'old' > "$R/sys/class/lumen_test/level"
run
check "a request that has its answer is not served again" "$(node /sys/class/lumen_test/level)" old

# --- the journal keeps its last 200 lines
reset
mkdir -p "$R/data/lumen"
i=0; while [ "$i" -lt 250 ]; do echo "0 old line $i"; i=$((i + 1)); done > "$R/data/lumen/nodes.log"
request j1 "write /sys/class/lumen_test/level new"
run
check "journal trimmed" "$(wc -l < "$R/data/lumen/nodes.log" | tr -d ' ')" 200
has "journal keeps the newest" "$R/data/lumen/nodes.log" "j1 write /sys/class/lumen_test/level"
hasnt "journal drops the oldest" "$R/data/lumen/nodes.log" "old line 49"
check "no staged list left" "$(ls "$R/dev/lumen_nodes" 2>/dev/null | wc -l | tr -d ' ')" 0

# --- the tree's Core list (apps/core/lumen-core/assets/lumen_core/root_nodes.tsv): rows the helper takes, in the fence
LIST=$G/apps/core/lumen-core/assets/lumen_core/root_nodes.tsv
if [ -f "$LIST" ]; then
  pass=$((pass + 1))
  bad_rows=$(grep -v '^#' "$LIST" | grep -v '^$' | while IFS="$TAB" read -r k p extra; do
    case "$k" in node|prop) ;; *) echo "kind $k"; continue ;; esac
    case "$p" in ''|*[!A-Za-z0-9_./*:-]*) echo "pattern $p"; continue ;; esac
    [ -z "$extra" ] || echo "extra $p"
    if [ "$k" = node ]; then
      LUMEN_NODES_ROOT=$R "$LSH" -c "$(sed -n '/^fenced_node()/,/^}/p' "$SCRIPT"); fenced_node '$p'" || echo "fence $p"
    else
      case "$p" in persist.lumen.core.*|sys.lumen.core.*) echo "watchdog $p" ;; persist.lumen.?*|sys.lumen.?*|vendor.lumen.?*) ;;
        *) echo "fence $p" ;; esac
    fi
  done)
  check "the tree's Core list: every row taken" "$bad_rows" ""
else
  fail=$((fail + 1)); echo "FAIL the Core APK's list is missing: $LIST"
fi

# --- the rc
has "rc: the service" "$RC" "service lumen_nodes /system/bin/sh /system/etc/lumen/lumen_nodes.sh"
has "rc: only after the boot" "$RC" "on property:sys.lumen.nodes.req=* && property:sys.boot_completed=1"
has "rc: root" "$RC" "    user root"
has "rc: the label of the Lumen root helpers" "$RC" "    seclabel u:r:su:s0"
has "rc: oneshot" "$RC" "    oneshot"
has "rc: disabled" "$RC" "    disabled"
has "rc: the staging folder root only" "$RC" "    mkdir /dev/lumen_nodes 0700 root root"
check "script: the list in the Core APK" "$(sed -n 's/^ASSET=//p' "$SCRIPT")" "assets/lumen_core/root_nodes.tsv"

echo "nodes_test: $pass passed, $fail failed"
[ "$fail" = 0 ]
