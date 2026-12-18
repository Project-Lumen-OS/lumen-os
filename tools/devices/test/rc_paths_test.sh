#!/bin/bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# rc_paths_test.sh: the init-path rule of every image (tools/build/build.py check, rc_path_problems). An init file a
# plan puts into the image may name a /system/etc path (a bind-mount source, a script it runs) only when a step of the
# same plan makes it: the 1.0.10 betas of 2026-12-10 on the arm64 base had no /system/etc/empty_dir (the older base had
# brought it along), the compat rc's bind over /vendor/app and /vendor/priv-app failed, system_server died at every
# start on the vendor apps and the OTA gate rolled the slot back (reboot,lumen-ota-rollback at ~45 s).
#   1. every variant plan of every descriptor: no problem (the tree is green; imageCheck runs the same rule);
#   2. replay: every plan that makes /system/etc/empty_dir, with that mkdir row taken out, names /system/etc/empty_dir
#      (the shape of the shipped betas: red there, so the rule would have stopped them);
#   3. a command under a property condition is left to the image's props, an unconditional one is not.
#   4. the install for good carries the Google services add-on reader (build.py gapps_reader_missing): every plan
#      that places lumen_dsu_install.sh places the reader's four files; replay: without the shared placement
#      fragments the rule names all four missing files.
#   bash tools/devices/test/rc_paths_test.sh
set -u
G=$(cd "$(dirname "$0")/../../.." && pwd)
W=$(mktemp -d "${TMPDIR:-/tmp}/rc_paths_test.XXXXXX") || exit 2
trap 'rm -rf "$W"' EXIT
python3 -B - "$G" "$W" <<'EOF'
import os, sys
G, W = sys.argv[1], sys.argv[2]
sys.path[:0] = [os.path.join(G, "tools", "build")]
import build, recipe
bad = []


def ok(name, cond, detail=""):
    print(("ok   " if cond else "FAIL ") + name + ("" if cond else "  | " + str(detail)[-400:]))
    if not cond:
        bad.append(name)


EMPTY = "/system/etc/empty_dir"
devices = build.registry(G).load(G)
plans = replayed = greplayed = 0
reader_fragments = {"gapps_addon_init.tsv", "gapps_addon_script.tsv", "gapps_addon_config.tsv"}
for c in sorted(devices):
    if not recipe.layered.exists(os.path.join(G, "devices", c, "build.conf")):
        continue
    d = build.descriptor(G, c)
    names = {os.path.basename(f): f for f in build.stage_files(G, d)}
    samples = d.raw.get("samples", "").split()
    for vname, args in build.variants(d):
        for s in samples[-1:]:
            try:
                v, steps = build.plan_variant(d, s, args, G)
            except recipe.RecipeError:
                continue
            plans += 1
            got = build.rc_path_problems(G, names, v, steps)
            ok("%s %s %s: no init path left to the base" % (c, vname, s), got == [], got)
            flat = build.plan_steps(G, names, v, steps)
            sysv = v.expand("{sys}")
            if EMPTY in build.plan_made(sysv, flat):
                cut = []
                for n, op, a in flat:
                    if op == "mkdir":
                        a = [a[0]] + [x for x in a[1:] if x.rstrip("/") != sysv + "/etc/empty_dir"]
                        if len(a) == 1:
                            continue
                    cut.append((n, op, a))
                got = build.rc_path_problems(G, names, v, cut)
                replayed += 1
                ok("%s %s %s: without the empty_dir row the rule names it" % (c, vname, s),
                   any(EMPTY + "," in p for p in got), got)
            lack = build.gapps_reader_missing(flat)
            ok("%s %s %s: the install for good carries the Google add-on reader" % (c, vname, s), lack == [], lack)
            if reader_fragments <= names.keys() and build.has_report_helper(flat, build.INSTALL_FOR_GOOD):
                cut = {k: f for k, f in names.items() if k not in reader_fragments}  # these includes stay unexpanded
                got = build.gapps_reader_missing(build.plan_steps(G, cut, v, steps))
                greplayed += 1
                ok("%s %s %s: without the add-on include the rule names its files" % (c, vname, s),
                   got == sorted(build.GAPPS_READER), got)
ok("plans checked (%d) and replayed (%d)" % (plans, replayed), plans >= 20 and replayed >= 10, (plans, replayed))
ok("install-for-good plans replayed without the add-on include (%d)" % greplayed, greplayed >= 10, greplayed)

# 4: the rule on its own rows: the reader's files at their paths, by place or install, only with the install for good
S = "/out/root/system"
dsu = [(1, "place", ["lumen_dsu_install.sh", S + "/etc/lumen/lumen_dsu_install.sh", "0755"])]
reader = [(2, "place", ["lumen_gapps_addon.rc", S + "/etc/init/lumen_gapps_addon.rc", "0644"]),
          (3, "place", ["lumen_gapps_addon.sh", S + "/etc/lumen/lumen_gapps_addon.sh", "0755"]),
          (4, "install", ["0644", "gapps_allow.txt", S + "/etc/lumen/gapps_allow.txt"]),
          (5, "place", ["lumen-gapps-addon-sysconfig.xml", S + "/etc/lumen/gapps/sysconfig/lumen-gapps-addon.xml"])]
m = build.gapps_reader_missing
ok("gapps: the install with the reader", m(dsu + reader) == [], m(dsu + reader))
ok("gapps: no install, no rule", m(reader) == [] and m([]) == [], m(reader))
ok("gapps: the install alone names the four files", m(dsu) == sorted(build.GAPPS_READER), m(dsu))
ok("gapps: a reader file at another path is missing",
   m(dsu + [(2, "place", ["lumen_gapps_addon.rc", S + "/etc/lumen/lumen_gapps_addon.rc"])] + reader[1:])
   == ["lumen_gapps_addon.rc"])

# 3: the property condition, on a scratch rc staged under a name of its own
rc = os.path.join(W, "cond.rc")
with open(rc, "w") as f:
    f.write("on post-fs-data && property:ro.x.y=1\n    mount none /system/etc/a_gated_dir /vendor/app bind\n"
            "on post-fs-data\n    mount none /system/etc/an_unmade_dir /vendor/priv-app bind\n"
            "service s /system/bin/sh /system/etc/made/run.sh\n")


class V:
    flags = set()

    def expand(self, x):
        return x.replace("{sys}", "/out/root/system")


steps = [(1, "mkdir", ["0755", "/out/root/system/etc/made"]),
         (2, "place", ["cond.rc", "/out/root/system/etc/init/cond.rc", "0644", "0", "0", "L"]),
         (3, "place", ["run.sh", "/out/root/system/etc/made/run.sh", "0755", "0", "0", "L"])]
got = build.rc_path_problems("/", {"cond.rc": rc[1:]}, V(), steps)
ok("unconditional unmade path named, gated one and made script not",
   len(got) == 1 and "/system/etc/an_unmade_dir," in got[0], got)
print("rc_paths: %s" % ("FAILED %d" % len(bad) if bad else "OK"))
sys.exit(1 if bad else 0)
EOF
