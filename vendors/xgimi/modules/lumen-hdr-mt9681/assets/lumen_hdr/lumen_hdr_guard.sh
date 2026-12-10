#!/system/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Lumen HDR guard: the root half of the Lumen Store module Lumen HDR (apps/modules/lumen-hdr, org.lumen.module.hdr).
# The module starts it once per boot through the unit's own adbd (adb root, then unroot); it lives in /dev/lhdr
# (tmpfs) and in memory only, so a restart of the projector always comes back with the stock picture. It does what
# the module asks in its private files:
#   want   "<200|340|off> <token>" written by the module; a new token = a new request, done once
#   state  key=value lines written here (only into the file the module made, only when something changed)
# and it puts the stock picture back by itself when the module is gone (uninstalled: its data dir disappears) or its
# data was cleared (no want file): disable, unload, exit. Off and unload restore the stock PQ byte for byte
# (kernel/lumen_hdr_pq.c). The kernel module is loaded only when its sha256, the kernel release and the three vendor
# display drivers equal the proven set the module passed (a row of assets/lumen_hdr/support.rows).
# Arguments: FILES_DIR APP_DIR MODULE_SHA256 KERNEL_RELEASE KDRV_XC_SHA,UTPA2K_SHA,MIK_SHA
# LHG_ROOT and LHG_TICK exist only for the host test (test/guard_test.sh: a fake root and a short tick).
R=${LHG_ROOT:-}
TICK=${LHG_TICK:-1}
F=$1
A=$2
KSHA=$3
KREL=$4
DRV=$5
D=$R/dev/lhdr
KO=$D/lumen_hdr.ko
P=$R/sys/module/lumen_hdr/parameters
S=$R/sys/kernel/lumen_hdr
[ -n "$F" ] && [ -n "$A" ] && [ -n "$KSHA" ] && [ -n "$KREL" ] && [ -n "$DRV" ] || exit 2
echo $$ > $D/guard.pid
# leave adbd's process group: the app restarts adbd as non-root right after starting this guard, and init ends every
# process of a restarted service's group
echo $$ > $R/sys/fs/cgroup/cgroup.procs 2>/dev/null
stop=0
trap 'stop=1' TERM INT
trap '' HUP

log() { echo "lumen_hdr_guard: $*" >> $R/dev/kmsg 2>/dev/null; }
sha() { sha256sum "$1" 2>/dev/null | cut -d' ' -f1; }

# the module of the app, unchanged, on the kernel and vendor display drivers it was proven on
proven() {
    [ "$(sha $KO)" = "$KSHA" ] || { why=module_changed; return 1; }
    [ "$(cat $R/proc/sys/kernel/modules_disabled 2>/dev/null)" = 0 ] || { why=modules_disabled; return 1; }
    [ "$(uname -r)" = "$KREL" ] || { why=other_kernel; return 1; }
    m=$R/vendor/lib/modules
    [ "$(sha $m/kdrv_xc.ko),$(sha $m/utpa2k.ko),$(sha $m/mik.ko)" = "$DRV" ] || { why=other_driver; return 1; }
    return 0
}

# insmod with the two kdrv_xc addresses it needs (kallsyms readable only while kptr_restrict is 1: back at once) and
# the newest curve (stream MaxCLL / mastering peak caps the scene peak, knee 200 %, knee floor 25 %, end slope 85 %)
load() {
    [ -d $P ] && return 0
    proven || return 1
    kr=$(cat $R/proc/sys/kernel/kptr_restrict)
    echo 1 > $R/proc/sys/kernel/kptr_restrict
    ks=$(grep -E ' (_enTmoCustomizeType|_VR_client)[[:space:]]+\[kdrv_xc\]$' $R/proc/kallsyms)
    echo "$kr" > $R/proc/sys/kernel/kptr_restrict
    t=
    v=
    while read -r a ty name mod; do
        case $name in
            _enTmoCustomizeType) t=$a ;;
            _VR_client) v=$a ;;
        esac
    done <<EOF
$ks
EOF
    [ -n "$t" ] && [ -n "$v" ] && [ "$t" != 0000000000000000 ] && [ "$v" != 0000000000000000 ] ||
        { why=no_kallsyms; return 1; }
    insmod $KO enable=0 mode=3 hdr10_type=1 panel_dnits=2000 target_dnits=2000 tmo_type_addr=0x$t \
        vr_client_addr=0x$v meta_mode=1 knee_pct=200 knee_min_pct=25 end_slope_pct=85 2>/dev/null
    [ -d $P ] || { why=load_refused; return 1; }
    log "loaded"
    return 0
}

# the screen peak the curve maps to, in tenths of a nit: 200 (brighter mids) or 340.5 (the panel value of HDR.ini)
apply() {
    case $1 in 200) n=2000 ;; *) n=3405 ;; esac
    { echo 1 > $P/meta_mode && echo 200 > $P/knee_pct && echo 25 > $P/knee_min_pct && echo 85 > $P/end_slope_pct &&
        echo 1 > $P/hdr10_type && echo $n > $P/panel_dnits && echo $n > $P/target_dnits && echo 3 > $P/mode &&
        echo 1 > $P/enable; } 2>/dev/null || { why=parameters_refused; return 1; }
    log "on, panel $n"
    return 0
}

off() {
    if [ -d $P ]; then
        echo 0 > $P/enable 2>/dev/null
        sleep $TICK
        rmmod lumen_hdr 2>/dev/null || { why=unload_refused; log "unload refused"; return 1; }
        log "off, stock picture"
    fi
    return 0
}

last=
report() {
    l=0 e= n= h= q=
    if [ -d $P ]; then
        l=1
        read -r e < $P/enable
        read -r n < $P/panel_dnits
        if [ -r $S/stats ]; then
            while read -r line; do
                set -- $line
                while [ $# -gt 1 ]; do
                    case $1 in hdr_type) h=$2 ;; pq_active) q=$2 ;; esac
                    shift
                done
            done < $S/stats
        fi
    fi
    cur="guard=1
want=$lv
token=$tk
loaded=$l
enable=$e
panel=$n
hdr=$h
pq=$q
err=$why
end=1"
    [ "$cur" = "$last" ] && return 0
    [ -f "$F/state" ] && [ ! -L "$F/state" ] || return 0
    echo "$cur" > "$F/state" 2>/dev/null && last=$cur
}

log "started"
applied=
lv=off
tk=
why=
while [ $stop = 0 ]; do
    if [ ! -d "$A" ]; then
        off
        log "app removed"
        rm -rf $D
        exit 0
    fi
    line=
    [ -f "$F/want" ] && read -r line < "$F/want"
    set -- $line
    lv=${1:-off}
    tk=${2:-}
    case $lv in 200|340) ;; *) lv=off ;; esac
    if [ "$lv $tk" != "$applied" ]; then
        why=
        if [ $lv = off ]; then
            off
        elif load; then
            apply $lv || off
        fi
        applied="$lv $tk"
        last=
    fi
    report
    sleep $TICK
done
log "replaced"
rm -f $D/guard.pid
exit 0
