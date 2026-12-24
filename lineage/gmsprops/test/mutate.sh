#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Mutants of the helper's rules (parser, processes, init rules, check-in rules and service, init script, image
# data file): each one must make test/run.sh fail. They run $JOBS at a time (default 8), each in its own copy; the
# few that need the simulation's process part (it looks at every process on the host) run alone at the end.
# Run on a builder:
#   sh lineage/gmsprops/test/mutate.sh
set -u
D=$(cd "$(dirname "$0")/.." && pwd)
R=$(cd "$D/../.." && pwd)
W=$(mktemp -d "${TMPDIR:-/tmp}/gmsprops-mut.XXXXXX")
trap 'rm -rf "$W"' EXIT
JOBS=${JOBS:-8}
mkdir -p "$W/res"
fresh() {
    mkdir -p "$1/lineage/gmsprops" "$1/devices/_image"
    cp -R "$D/src" "$D/test" "$1/lineage/gmsprops/"; cp -R "$R/devices/_image/gmsprops" "$1/devices/_image/"
}
# replace OLD by NEW once in FILE; exit 3 when OLD is not there exactly once (a stale mutant)
edit() {
    python3 -c '
import sys
p, old, new = sys.argv[1:4]
s = open(p).read()
if s.count(old) != 1: sys.exit(1)
open(p, "w").write(s.replace(old, new))' "$@" || { echo "BAD MUTANT (pattern not found once): $2"; exit 3; }
}
# NAME DIR PROCS: run.sh on the mutated copy; killed when it fails
judge() {
    if GP_SIM_PROCS=$3 sh "$2/lineage/gmsprops/test/run.sh" > "$W/res/$1.log" 2>&1; then
        touch "$W/res/$1.survived"; echo "SURVIVED $1"
    else
        touch "$W/res/$1.killed"
    fi
    rm -rf "$2"
}
running=0
# NAME TARGET OLD NEW (TARGET relative to the copy); in the background unless ALONE=1
start() {
    d=$W/m/$1
    fresh "$d"
    edit "$d/$2" "$3" "$4"
    if [ "${ALONE:-0}" = 1 ]; then
        judge "$1" "$d" 1
        return
    fi
    judge "$1" "$d" 0 &
    running=$((running + 1))
    if [ "$running" -ge "$JOBS" ]; then wait; running=0; fi
}
mut() { start "$1" "lineage/gmsprops/src/$2" "$3" "$4"; }
mutrc() { start "$1" "devices/_image/gmsprops/lumen_gmsprops.rc" "$2" "$3"; }
mutconf() { start "$1" "devices/_image/gmsprops/gms_props.conf" "$2" "$3"; }
C=gmsprops_conf.c
K=gmsprops_checkin.c
I=gmsprops_init.c

fresh "$W/base"
sh "$W/base/lineage/gmsprops/test/run.sh" > "$W/base.log" 2>&1 ||
    { cat "$W/base.log"; echo "the unmutated copy fails: no mutant run"; exit 3; }
# the data file and the property table
mut deny-off $C 'if (gp_name_denied(name)) return -1;' ''
mut deny-boot $C '{"boot", ' '{'
mut deny-sdk $C ', "sdk"}' '}'
mut type-any $C 'strcmp(f.type, "user") || ' ''
mut tags-any $C ' || strcmp(f.tags, "release-keys")' ''
mut unknown-key-ok $C 'if (k < 0) return fail(' 'if (k < 0) continue; if (0) return fail('
mut dup-ok $C 'if (seen[k]) return' 'if (0) return'
mut pick-tie-data $C 'd->serial > t->serial' 'd->serial >= t->serial'
mut pick-bad-data $C 'if (dok && (' 'if ((dok || 1) && ('
mut len-92 $C 'strlen(value) >= GP_VALUE_MAX) return -1;' 'strlen(value) > GP_VALUE_MAX) return -1;'
mut list-short $C 'k == K_PROCESSES ? LIST_MAX :' 'k == K_PROCESSES ? GP_VALUE_MAX :'
mut no-partitions $C 'for (int i = 0; i < NPARTS; i++) {' 'for (int i = 0; i < 0; i++) {'
mut no-fp-needed $C 'if (!seen[K_FINGERPRINT] && (' 'if (0 && ('
mut sdk-20 $C 'atoi(val[K_INITIAL_SDK]) < 21' 'atoi(val[K_INITIAL_SDK]) < 20'
mut serial-0 $C 'atol(val[K_SERIAL]) < 1' 'atol(val[K_SERIAL]) < 0'
mut no-release $C '            gp_add(t, "ro.build.version.release", f.release) ||
' ''
# the processes
mut procs-not-required $C 'if (seen[K_FINGERPRINT] && !seen[K_PROCESSES]) return' 'if (0) return'
mut procs-prefix $C 'if (strlen(GP_PROCS[i]) == n && !memcmp' 'if (!memcmp'
mut procs-twice $C 'if (i < 0 || (mask & (1u << i))) return 0;' 'if (i < 0) return 0;'
mut procs-netflix $C '"com.google.android.gms.persistent"};' '"com.netflix.ninja"};'
mut cmdline-any-arg $C 'if (i == 0) p = proc_index(arg, n);' 'p = proc_index(arg, n); if (p < 0 && 0) {}'
mut extras-everywhere $C 'if (proc != GP_DROIDGUARD) return 0;' 'if (proc < 0) return 0;'
mut extras-off $C 'if (proc != GP_DROIDGUARD) return 0;' 'return 0;'
# the init rules
mut switch-0-ignored $C 'if (sw && !strcmp(sw, "0")) return 0;' ''
mut unset-is-off $C 'if (sw && !strcmp(sw, "0")) return 0;' 'if (!sw || strcmp(sw, "1")) return 0;'
mut no-google-check $C 'return gapps_old && (!strcmp(gapps_old, "ok") || !strcmp(gapps_old, "skip"));' 'return 1;'
mut google-edition-off $C ' || !strcmp(gapps_old, "skip")' ''
mut mounted-empty $C ' && gapps[8] != 0);' ');'
# the one Google services signal of every model (sys.lumen.gapps) and the old name (sys.z9x.gapps)
mut shared-ignored $C '    if (gapps && gapps[0]) return ' '    if (gapps && gapps[0] && 0) return '
mut shared-builtin-off $C '!strcmp(gapps, "builtin") || ' ''
mut shared-empty-decides $C '    if (gapps && gapps[0]) return ' '    if (gapps) return '
mut old-name-decides $C '    if (gapps && gapps[0]) return ' '    if (gapps && gapps[0] && !(gapps_old && gapps_old[0])) return '
mut old-name-ignored $C 'return gapps_old && (' 'return 0 && gapps_old && ('
mut shared-name gmsprops_conf.h '#define GP_GAPPS "sys.lumen.gapps"' '#define GP_GAPPS "sys.lumen.gms"'
mut old-name gmsprops_conf.h '#define GP_GAPPS_OLD "sys.z9x.gapps"' '#define GP_GAPPS_OLD "sys.lumen.gms"'
mut init-reads-old-twice $I '__system_property_get(GP_GAPPS, p->gapps);' '__system_property_get(GP_GAPPS_OLD, p->gapps);'
mut init-no-old $I '    __system_property_get(GP_GAPPS_OLD, p->gapps_old);
' ''
mut plan-all $C ' && (t->procs & (1u << i)) ?' ' ?'
mut plan-ignores-on $C 'out[i] = on && t &&' 'out[i] = t &&'
mut plan-inert $C 't && t->count > 0 &&' 't &&'
# when a check-in is due
mut ci-off-ignored $K 'if (!c->on) return GP_CI_NO;' ''
mut ci-2-allowed $K 'int allowed = c->status && !strcmp(c->status, "1");' 'int allowed = c->status && (!strcmp(c->status, "1") || !strcmp(c->status, "2"));'
mut ci-1-prefix $K 'int allowed = c->status && !strcmp(c->status, "1");' 'int allowed = c->status && !strncmp(c->status, "1", 1);'
mut ci-expiry-strict $K 'c->now_ms >= c->expiry_ms' 'c->now_ms > c->expiry_ms'
mut ci-expiry-every-round $K 'return c->expiry_ms == c->expired_done ? GP_CI_NO : GP_CI_EXPIRED;' 'return GP_CI_EXPIRED;'
mut ci-expiry-once-per-boot $K 'if (allowed && c->expiry_ms > 0 &&' 'if (allowed && !c->boot_done && c->expiry_ms > 0 &&'
mut ci-no-expiry-is-expired $K 'c->expiry_ms > 0 && c->now_ms' 'c->now_ms'
mut ci-expiry-off $K 'if (allowed && c->expiry_ms > 0 && c->now_ms >= c->expiry_ms)' 'if (0)'
mut ci-boot-ignored $K 'if (c->boot_done) return GP_CI_NO;' ''
mut ci-identity-ignored $K 'if (!c->last || !c->identity || strcmp(c->last, c->identity)) return GP_CI_IDENTITY;' ''
mut ci-identity-prefix $K 'strcmp(c->last, c->identity)' 'strncmp(c->last, c->identity, 1)'
mut ci-status-ignored $K 'return allowed ? GP_CI_NO : GP_CI_STATUS;' 'return GP_CI_NO;'
mut next-no-grace $K 'return expiry_ms + GP_EXPIRY_GRACE_MS;' 'return expiry_ms;'
mut next-any-status $K 'if (status && !strcmp(status, "1") && expiry_ms > now_ms)' 'if (expiry_ms > now_ms)'
mut next-past-expiry $K '&& expiry_ms > now_ms) return' '&& expiry_ms >= now_ms) return'
mut id-no-procs $K 't->serial, t->procs, fp' 't->serial, 0u, fp'
mut id-no-serial $K 't->serial, t->procs, fp' '0L, t->procs, fp'
mut kv-prefix $K " && text[i + k] == '='" ''
mut kv-no-cr $K "if (end > i && text[end - 1] == '\\r') end--;" ''
mut kv-long $K 'if (v >= outlen) return -1;' 'if (v > outlen) return -1;'
mut ms-19 $K 'n > 18' 'n > 19'
mut ms-letters $K "if (v[i] < '0' || v[i] > '9') return 0;" ''
mut xml-empty-zero $K 'return v > 0 || !strcmp(digits, "0") ? v : -1;' 'return v;'
mut xml-prefix $K '"<long name=\"%s\" value=\""' '"<long name=\"%s"'
mut xml-unterminated $K "if (j >= len || text[j] != '\"') return -1;" ''
# the check-in service
mut init-once-per-boot-off $I 'boot_done = 1;' ''
mut init-expired-once-off $I 'if (why == GP_CI_EXPIRED) expired_done = expiry;' ''
mut init-no-net-wait $I 'while (why && !net_up()) {' 'while (0) {'
mut init-switch-in-wait $I 'if (!p.wrap[GP_GMS][0]) why = GP_CI_NO;' ''
mut init-no-second-look $I 'why = decide(&p, &v, id, boot_done, expired_done); /* GMS may have checked in by itself */' ''
mut init-on-ignored $I 'struct gp_ci c = {p->wrap[GP_GMS][0] != 0,' 'struct gp_ci c = {1,'
mut init-no-marker $I 'if (done) write_marker(id);' ''
mut init-marker-always $I 'if (done) write_marker(id);' 'write_marker(id);'
mut init-done-always $I 'done = last_checkin() > was;' 'done = 1;'
mut init-xml-name $I '"CheckinService_lastCheckinSuccessTime"' '"CheckinService_lastCheckinTime"'
mut init-reads-original $I '{SQLITE, "-batch", COPY_DIR "/g.db",' '{SQLITE, "-batch", GSERVICES,'
mut init-no-wal $I '        copy_file(GSERVICES "-wal", COPY_DIR "/g.db-wal");
' ''
mut init-copy-left $I '    rmdir(COPY_DIR);' ''
mut init-settle-0 $I '#define SETTLE_S 60 ' '#define SETTLE_S 0 '
mut init-round-60 $I '#define ROUND_S 1800 ' '#define ROUND_S 60 '
mut init-host $I '#define NET_HOST "android.clients.google.com"' '#define NET_HOST "example.com"'
mut init-marker-path $I '#define MARKER "/data/system/lumen/gms_checkin.state"' '#define MARKER "/data/local/tmp/gms_checkin.state"'
mut init-action $I '#define CHECKIN_ACTION "android.server.checkin.CHECKIN"' '#define CHECKIN_ACTION "android.server.checkin.CHECKIN2"'
mut init-pm-clear $I '    long long was = last_checkin();' '    long long was = last_checkin(); char *const argv0[] = {"/system/bin/pm", "clear", "com.google.android.gsf", NULL}; run(argv0, res, sizeof(res), 9);'
mut init-delete-google $I '    unlink(COPY_DIR "/g.db-journal");' '    unlink(COPY_DIR "/g.db-journal");
    unlink(GSERVICES "-journal");'
mut init-write-google $I 'int in = open(from, O_RDONLY | O_CLOEXEC), out, ok = 1;' 'int in = open(from, O_RDWR | O_CLOEXEC), out, ok = 1;'
# the init script
mutrc rc-wrap-in-rc '    mkdir /data/system/lumen 0755 system system' '    mkdir /data/system/lumen 0755 system system
    setprop wrap.com.netflix.ninja LD_PRELOAD=liblumen_gmsprops.so'
mutrc rc-switch-no-restart 'lumen_gmsprops restart' 'lumen_gmsprops apply'
mutrc rc-no-shared 'on property:sys.lumen.gapps=*
    exec_background u:r:su:s0 root root -- /system/bin/lumen_gmsprops apply
' ''
mutrc rc-shared-only-mounted 'on property:sys.lumen.gapps=*' 'on property:sys.lumen.gapps=mounted:6'
mutrc rc-third-gapps-trigger 'on property:persist.sys.lumen.gms_compat=*' 'on property:sys.lumen.gapps=*
    exec_background u:r:su:s0 root root -- /system/bin/lumen_gmsprops apply

on property:persist.sys.lumen.gms_compat=*'
mutrc rc-no-folder 'mkdir /data/system/lumen 0755 system system' 'mkdir /data/system/lumen 0777 system system'
mutrc rc-extra-command '    mkdir /data/system/lumen 0755 system system' '    mkdir /data/system/lumen 0755 system system
    setprop persist.sys.lumen.gms_compat 1'
mutrc rc-no-boot-start 'on property:sys.boot_completed=1
    start lumen_gmsprops_checkin
' ''
mutrc rc-boot-trigger 'on property:sys.boot_completed=1' 'on boot'
mutrc rc-service-not-oneshot '    oneshot
' ''
mutrc rc-service-enabled '    oneshot
    disabled' '    oneshot'
mutrc rc-service-shell '    user root
    group root inet' '    user shell
    group shell inet'
mutrc rc-service-no-inet '    group root inet' '    group root'
mutrc rc-service-other-mode 'lumen_gmsprops checkin' 'lumen_gmsprops apply'
# the image data file
mutconf conf-test-keys ':user/release-keys' ':user/test-keys'
mutconf conf-no-main-gms 'com.android.vending,com.google.android.gms,com.google.android.gms.persistent' 'com.android.vending,com.google.android.gms.persistent'
mutconf conf-no-persistent ',com.google.android.gms.persistent' ''
mutconf conf-serial-1 'serial=2' 'serial=1'
mutconf conf-no-print 'FINGERPRINT=' '#FINGERPRINT='
wait
# the Google processes a check-in stops first: alone, with the simulation's process part
ALONE=1
# the helper reaching another app's wrap property (a tester's Netflix wrap must stay as it is)
mut procs-vending-netflix $C '"com.android.vending",' '"com.netflix.ninja",'
mut init-wrap-netflix $I 'snprintf(name, sizeof(name), "wrap.%s", GP_PROCS[i]);' 'snprintf(name, sizeof(name), "wrap.%s", i == 1 ? "com.netflix.ninja" : GP_PROCS[i]);'
mut proc-no-stop $I 'if (p->wrap[i][0]) stopped += each_proc(GP_PROCS[i], kill_unwrapped);' ''
mut proc-stop-all $I 'each_proc(GP_PROCS[i], kill_unwrapped)' 'each_proc(GP_PROCS[i], kill_pid)'
mut proc-map-name $I 'strstr(line, "liblumen_gmsprops.so")' 'strstr(line, "liblumen_gmsprops.so.x")'
killed=$(find "$W/res" -name '*.killed' | wc -l | tr -d ' ')
survived=$(find "$W/res" -name '*.survived' | wc -l | tr -d ' ')
for f in "$W"/res/*.survived; do [ -e "$f" ] && sed 's/^/  | /' "${f%.survived}.log" | tail -5; done
echo "mutants: $killed killed, $survived survived"
[ "$survived" = 0 ]
