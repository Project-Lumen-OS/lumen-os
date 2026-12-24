#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Every init service of every Lumen image has a chosen place in the low-memory order (oom_score_adj).

init starts a service at oom_score_adj -1000 unless its rc says otherwise (system/core init/lmkd_service.h:
DEFAULT_OOM_SCORE_ADJUST = MIN_OOM_SCORE_ADJUST; init/service.cpp writes /proc/<pid>/oom_score_adj and registers the pid
with lmkd only for a declared value, before the child execs, so every child inherits it). Nothing kills a -1000
process: neither lmkd nor the kernel OOM killer. A Lumen helper that grows there makes the kernel kill persistent
processes instead (a user report, X50 Ultra Max beta21: the log keeper's awk held ~3 GB, the kernel killed Bluetooth and
the projector app, the system stalled 19 min).

Read: every .rc that the image of a model gets (tools/devices/image_plan.py) and the ones that no image
has today (BASE_GLOBS: the Z9X 1.0.9 and the images for tests). Rules:
  1. the option is spelled oom_score_adjust, once, with an integer in -1000..1000 (init/service_parser.cpp; init
     drops an unknown option such as oom_score_adj with a log line only, so a typo would silently leave -1000);
  2. a service that runs for the whole uptime is in LONG and its rc gives exactly that value (the stock nativeui
     copy keeps the stock rc: no line, init's -1000);
  3. every other service is in SHORT: oneshot (or started by exec_start), it ends by itself; never a restarted one;
  4. every exec / exec_background command is in EXEC; a service or command in no table is red (decide first), and so
     is a table row no file uses;
  5. every model stages the log keeper (lumen_report.rc), so every image runs it at its LONG value.
Red on the tree when a rule breaks, and red on a scratch copy for every mutant.
  python3 tools/devices/test/service_oom_test.py [--no-mutants]
"""
import glob
import os
import re
import shutil
import sys
import tempfile

sys.dont_write_bytecode = True
HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(os.path.dirname(HERE)))
KEEPER_RC = "apps/core/lumen-report/image/lumen_report.rc"
# the image Z9X 1.0.9, which installed projectors may still run
BASE_GLOBS = ("devices/g0082/image/v1/*.rc", "devices/g0082/image/lumen_pwm_early.rc", "vendors/*/image/nui_fifo.rc",
              "vendors/*/image/first_boot.rc", "vendors/*/image/always_on.rc", "devices/g0082/image/lumen_uires/*.rc",
              "release/ota/image/*.rc",
              # of the images for tests, which the build does not make yet
              "apps/core/lumen-netadb/image/*.rc", "devices/*/image/lumen_boottiming.rc", "devices/*/image/lumen_perf.rc",
              "devices/*/image/lumen_recovery.rc", "devices/*/image/lumen_netadb*.rc", "vendors/*/image/diag/*.rc")
MIN_ADJ, MAX_ADJ = -1000, 1000
STOCK = "stock"

# name -> (oom_score_adj, why). Lumen's own services declare the value; STOCK = the vendor's rc copied as it is.
LONG = {
    "lumen_logkeep": (800, "the persistent log keeper (logcat, dmesg, awk children): the first thing to go under "
                           "memory pressure, before Home (600), a visible app or a persistent process (-700 / -800); "
                           "init restarts it and it resumes from its last kept line"),
    "lumen_nui_fifo": (-1000, "the NUI fifo reader: without it the vendor's gmpf_main blocks in open() (eye protection, "
                       "native UI steps); a tiny shell"),
    "lumen_nui_hold": (-1000, "the second fifo holder while lumen_nui_fifo restarts (gmpf_main does not ignore SIGPIPE)"),
    "lumen_gmsprops_checkin": (-1000, "the check-in of the Google sign-in helper: asleep for most of the uptime, every buffer has a fixed "
                               "size and it asks for no memory; init does not start it again, so a kill would leave a "
                               "sign-in that Google has refused as it is until the next boot"),
    "live_netadb_boot": (800, "Lumen OS Live with open adb (apps/core/lumen-netadb, KD11CN beta 2): after its boot step "
                              "it writes the status logs every few minutes for the whole uptime; a log helper, the first "
                              "to go under memory pressure like the log keeper (oneshot: a kill ends the status logs only)"),
    "live_netadb_logcat": (800, "Lumen OS Live with open adb: logcat of every buffer into 4 rotating files of 8 MiB for the "
                                "whole uptime; a log helper like the log keeper, init restarts it"),
    "nativeui": (-1000, STOCK + ": the X50 eye-protection drawer, the stock nativeui.rc service as it is (no line, "
                        "init's default); oneshot, so a kill would lose the eye-follow mask for the whole boot"),
}
# name -> why it ends by itself (bounded): the default -1000 cannot hold memory for hours
SHORT = {
    "lumen_report": "a problem report on request: collect, answer, remove the files after the ack (60 s at most)",
    "lumen_hdmirx": "one HDMI receiver readout per request, a bounded wait",
    "lumen_edid": "one EDID bridge step per request (stock copy, bind or unbind of a few small files)",
    "lumen_kmod": "one kernel module request of Lumen Core (a few insmod / rmmod, a 1 s settle), then it exits",
    "lumen_nodes": "one node request of Lumen Core (a few node writes or properties), then it exits",
    "lumen_core_watch": "the Lumen Core watchdog after each boot: ends within its 10 minute window (a rollback or a "
                        "confirmation)",
    "lumen_dsu_check": "Lumen OS Live install step on request",
    "lumen_dsu_install": "Lumen OS Live install step on request",
    "lumen_dsu_reboot": "Lumen OS Live install step on request",
    "x50-logsize-main": "one logcat -G call",
    "x50-logsize-system": "one logcat -G call",
    "x50-logsize-crash": "one logcat -G call",
    "lumen_ota_info": "OTA gate step, one call",
    "lumen_ota_decide": "OTA gate step, one call",
    "lumen_ota_health": "OTA gate step, one call",
    "lumen_ota_mark": "OTA gate step, one call",
    "lumen_ota_watch": "only while an update is pending: ends at boot_completed or its deadline (840 s at most)",
    "lumen_ota_finish": "the updater's last install step on request: copies the last-copy partitions into the other "
                      "half (two tries each, every read or write bounded by a timeout), answers, exits",
    "lumen_ota_next": "Lumen OS Live's reinstall request on request: writes one small file in /metadata, answers, exits",
    "update_verifier": "exec_start at zygote-start: the boot waits for it",
    "lumen_rescue_ok": "marks the boot good once",
    "lumen_bootinfo": "copies three boot values once",
    "lumen_uires_pick": "picks the display mode once per start",
    "lumen_uires_check": "ends once the mode is checked (or the display stayed off for its bound)",
    "lumen_uires_watch": "ends at boot_completed or after its hang bound",
    "lumen_diag": "the base boot logger: ends 15 min after the start once healthy, 60 min at most",
    "lumen_earlylog": "diag images: 400 rounds (about an hour), then it exits",
    "lumen_escape": "ends at boot_completed or after 15 min (reboot into fastbootd)",
    "lumen_gapps": "Play 6 one-time step",
    "lumen_recovery": "Play 6 one-time step",
    "p6_timing_watch": "Play 6 diag: ends 45 s after boot_completed (870 s of uptime at most)",
    "p6_timing_pfd": "Play 6 diag: one mark",
    "p6_timing_zyg": "Play 6 diag: one mark",
    "p6_timing_eb": "Play 6 diag: one mark",
    "p6_timing_boot": "Play 6 diag: one mark",
    "p6_timing_done": "Play 6 diag: one mark",
}
# services init runs with exec_start (SVC_EXEC | SVC_ONESHOT): short without an oneshot line
EXEC_START = {"update_verifier"}
# exec / exec_background command lines (after "--"): one-shot by nature, each must end by itself
EXEC = {
    "/system/bin/sh /system/etc/xgimi/lumen_poweroff.sh": "exec at a real power-off: init waits for it",
    "/vendor/bin/modprobe -d /vendor/lib/modules pwm-mt5896.ko": "exec: loads one kernel module, init waits",
    "/system/bin/sh /system/etc/lumen/lumen_uires.sh fs": "exec at 'on fs': binds the panel ini, init waits",
    "/system/bin/sh /system/etc/lumen/lumen_ota.sh count": "exec at post-fs-data: counts the boot try, init waits",
    "/system/bin/sh /system/etc/lumen/lumen_carry.sh load": "exec at post-fs-data: puts the carried XGIMI picture store "
        "in place once (well under 1 MiB) before the vendor opens it, init waits",
    "/system/bin/sh /system/etc/lumen/lumen_carry.sh choice": "exec at post-fs-data: reads the statistics choice once "
        "(one 64-byte block of misc, zeroed after a hit, and one small /metadata file), sets one persist prop; no wait "
        "or loop, init waits",
    "/system/bin/sh /system/etc/lumen/lumen_carry.sh apply": "exec_background at boot completed: writes the carried "
        "Android settings once (settings put), then ends",
    "/system/bin/sh /system/etc/lumen/live_netadb.sh load": "exec at post-fs-data of Lumen OS Live with open adb: moves "
        "the last boot's logs aside and puts the carried Wi-Fi networks in place once, init waits",
    "/system/bin/sh /system/etc/lumen/lumen_migrate.sh": "exec at post-fs-data: moves the state saved under the old "
        "names once per build (lumen_legacy_names.tsv), init waits",
    "/system/bin/sh /system/etc/lumen/lumen_wbtable.sh": "exec at post-fs-data: copies the unit's laser tables once, "
                                                         "init waits",
    "/system/bin/sh /system/etc/lumen/lumen_ota_v1.sh count": "exec at post-fs-data: counts the boot try, init waits",
    "/system/bin/sh /system/etc/lumen/lumen_rescue.sh count": "exec at post-fs-data: counts the boot try, init waits",
    "/system/bin/sh /system/etc/lumen/lumen_blobs.sh": "exec at post-fs-data: binds the unit's own files, init waits",
    "/system/bin/sh /system/etc/lumen/lumen_gapps_addon.sh": "exec at post-fs-data: binds the Google apps, init waits",
    "/system/bin/lumen_gmsprops apply": "exec_background when Google services are found or not: sets the wrap property of the "
        "listed Google processes and stops the ones that run without it, one pass over /proc, then ends",
    "/system/bin/lumen_gmsprops restart": "exec_background when its switch changes: the same pass, then ends",
    "/system/bin/device_config put hdmi_control enable_numeric_soundbar_volume_ui_on_tv false default":
        "exec_background at boot completed: stores one DeviceConfig default (lumen_device_config.rc), then ends",
}


def rc_files(root):
    """{model: [rc path, ...]} the init files of this tree that the image of each model gets, and the init files that no
    image has today under 'no image of today'."""
    sys.path.insert(0, os.path.join(root, "tools", "devices"))
    import image_plan
    out = {c: sorted({f for f in image_plan.plan(c, root).files().values() if f.endswith(".rc")}) for c in image_plan.models(root)}
    base = set()
    for g in BASE_GLOBS:
        base |= {os.path.relpath(p, root) for p in glob.glob(os.path.join(root, g))}
    out["no image of today"] = sorted(base)
    return out


def parse(text):
    """Service blocks [(name, line, [option rows])] and exec command lines [(line, command)] of one rc."""
    rows, buf = [], ""
    for n, raw in enumerate(text.split("\n"), 1):
        line = buf + raw.strip()
        if line.endswith("\\"):
            buf = line[:-1] + " "
            continue
        buf = ""
        if line and not line.startswith("#"):
            rows.append((n, line.split()))
    services, execs, cur = [], [], None
    for n, w in rows:
        if w[0] in ("service", "on", "import"):
            cur = None
            if w[0] == "service" and len(w) >= 3:
                cur = (w[1], n, [])
                services.append(cur)
            continue
        if cur is not None:
            cur[2].append(w)
        elif w[0] in ("exec", "exec_background") and "--" in w:
            execs.append((n, " ".join(w[w.index("--") + 1:])))
    return services, execs


def check(root, files):
    """Errors and the per-model table of long-running services, for the tree at root and the staged lists files."""
    errs, seen, seen_exec, table = [], set(), set(), {}
    every = sorted({f for fs in files.values() for f in fs})
    parsed = {}
    for f in every:
        p = os.path.join(root, f)
        if not os.path.isfile(p):
            errs.append("%s: staged but missing" % f)
            continue
        parsed[f] = parse(open(p, encoding="utf-8", errors="replace").read())
    for f, (services, execs) in sorted(parsed.items()):
        for name, n, opts in services:
            seen.add(name)
            where = "%s:%d service %s" % (f, n, name)
            adj = [o for o in opts if o[0] == "oom_score_adjust"]
            typo = [o[0] for o in opts if o[0].startswith("oom") and o[0] != "oom_score_adjust"]
            if typo:
                errs.append("%s: %s is no init option (oom_score_adjust; init ignores it and keeps -1000)" % (where, typo[0]))
            if len(adj) > 1:
                errs.append("%s: oom_score_adjust given %d times" % (where, len(adj)))
            val = None
            if adj:
                o = adj[-1]
                if len(o) != 2 or not re.fullmatch(r"-?[0-9]+", o[1]) or not MIN_ADJ <= int(o[1]) <= MAX_ADJ:
                    errs.append("%s: oom_score_adjust %s (want one integer in %d..%d)" % (where, " ".join(o[1:]), MIN_ADJ, MAX_ADJ))
                else:
                    val = int(o[1])
            oneshot = any(o[0] == "oneshot" for o in opts)
            if name in LONG:
                want, why = LONG[name]
                if why.startswith(STOCK):
                    if adj:
                        errs.append("%s: the stock rc has no oom_score_adjust (init's %d), keep it so" % (where, want))
                elif val != want:
                    errs.append("%s: runs for the whole uptime, oom_score_adjust must be %d (%s), rc gives %s"
                                % (where, want, why.split(":")[0], "none (init's -1000)" if not adj else adj[-1][1:]))
            elif name in SHORT:
                if not oneshot and name not in EXEC_START:
                    errs.append("%s: listed as a short helper but not oneshot (init restarts it: a daemon, give it "
                                "an oom_score_adjust and a LONG row)" % where)
            else:
                errs.append("%s: in no table: a daemon gets an oom_score_adjust and a LONG row, a helper that ends by "
                            "itself a SHORT row (service_oom_test.py)" % where)
        for n, cmd in execs:
            seen_exec.add(cmd)
            if cmd not in EXEC:
                errs.append("%s:%d exec %r: in no table (EXEC: it must end by itself)" % (f, n, cmd))
    for name in sorted(set(LONG) | set(SHORT)):
        if name not in seen:
            errs.append("table row %s: no image file defines it any more (drop the row)" % name)
    for cmd in sorted(set(EXEC) - seen_exec):
        errs.append("EXEC row %r: no image file runs it any more (drop the row)" % cmd)
    for model, fs in sorted(files.items()):
        longs = sorted({(name, LONG[name][0]) for f in fs if f in parsed for name, _, _ in parsed[f][0] if name in LONG})
        table[model] = longs
        if model != "no image of today" and KEEPER_RC not in fs:
            errs.append("%s: does not stage %s (the log keeper, at %d in every image)" % (model, KEEPER_RC,
                                                                                         LONG["lumen_logkeep"][0]))
    return errs, table


# (name, file, old, new); file "" = the staged list itself (old = model whose list loses the keeper)
MUTANTS = [
    ("keeper line gone", KEEPER_RC, "    oom_score_adjust 800\n", ""),
    ("keeper keyword typo", KEEPER_RC, "    oom_score_adjust 800\n", "    oom_score_adj 800\n"),
    ("keeper back at -1000", KEEPER_RC, "    oom_score_adjust 800\n", "    oom_score_adjust -1000\n"),
    ("keeper out of range", KEEPER_RC, "    oom_score_adjust 800\n", "    oom_score_adjust 1001\n"),
    ("keeper two lines", KEEPER_RC, "    oom_score_adjust 800\n", "    oom_score_adjust 800\n    oom_score_adjust 900\n"),
    ("keeper not a number", KEEPER_RC, "    oom_score_adjust 800\n", "    oom_score_adjust high\n"),
    ("nui reader killable", "vendors/xgimi/image/nui_fifo.rc", "    oom_score_adjust -1000\n\nservice lumen_nui_hold",
     "    oom_score_adjust 0\n\nservice lumen_nui_hold"),
    ("stock nativeui changed", "devices/g0111/image/lumen_nui.rc", "    class main\n    oneshot\n",
     "    class main\n    oneshot\n    oom_score_adjust 0\n"),
    ("short helper restarted", "apps/core/lumen-signal/image/lumen_hdmirx.rc", "    oneshot\n", ""),
    ("new daemon, no decision", KEEPER_RC, "service lumen_logkeep ",
     "service lumen_newd /system/bin/sh /system/etc/lumen/newd.sh\n    user root\n\nservice lumen_logkeep "),
    ("new exec_background", "platform/image/lumen_device_config.rc",
     "exec_background u:r:su:s0 root root -- /system/bin/device_config put",
     "exec_background u:r:su:s0 root root -- /system/bin/device_config watch"),
    ("a model without the keeper", "", "g0111", KEEPER_RC),
]


def mutants(files):
    killed, survived = 0, []
    every = sorted({f for fs in files.values() for f in fs})
    for name, f, old, new in MUTANTS:
        tmp = tempfile.mkdtemp(prefix="svcoom.")
        try:
            for rel in every:
                os.makedirs(os.path.dirname(os.path.join(tmp, rel)), exist_ok=True)
                shutil.copyfile(os.path.join(ROOT, rel), os.path.join(tmp, rel))
            fs = {k: list(v) for k, v in files.items()}
            if f:
                p = os.path.join(tmp, f)
                s = open(p, encoding="utf-8").read()
                if s.count(old) != 1:
                    survived.append("%s (edit found %d times)" % (name, s.count(old)))
                    continue
                open(p, "w", encoding="utf-8").write(s.replace(old, new))
            else:
                fs[old] = [x for x in fs[old] if x != new]
            errs, _ = check(tmp, fs)
            if errs:
                killed += 1
                print("ok   mutant %s: %s" % (name, errs[0][:110]))
            else:
                survived.append(name)
        finally:
            shutil.rmtree(tmp, ignore_errors=True)
    return killed, survived


def main(argv):
    files = rc_files(ROOT)
    errs, table = check(ROOT, files)
    models = [m for m in files if m != "no image of today"]
    for m in sorted(table):
        print("%-16s %s" % (m, ", ".join("%s %d" % x for x in table[m]) or "-"))
    for e in errs:
        print("FAIL " + e)
    n_rc = len({f for fs in files.values() for f in fs})
    print("service_oom: %d models + those without one, %d rc files, %d LONG, %d SHORT, %d EXEC rows: %s"
          % (len(models), n_rc, len(LONG), len(SHORT), len(EXEC), "RED" if errs else "green"))
    if errs:
        return 1
    if "--no-mutants" in argv:
        return 0
    killed, survived = mutants(files)
    for s in survived:
        print("FAIL mutant survived: " + s)
    print("service_oom mutants: %d/%d killed" % (killed, len(MUTANTS)))
    return 1 if survived else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
