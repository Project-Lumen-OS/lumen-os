#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""The wake reason helper of the shared HDMI-CEC wake in every image (devices/g0130/image/lumen_power_cec.rc, whose oneshot service
z9x_power_wake runs devices/g0130/image/lumen_power_wake.sh; apps/LumenProjector/core cec/CecPolicy asks it at every sleep and
wake and uses it only when WakeRules.wakeHelperInImage finds both files):
  1. an image that ships the init file ships the script at the very path its z9x_power_wake service runs;
  2. a recipe that adds them takes the devices/g0130/image bytes (build.conf overlays) and pins the service line (a line step);
  3. every image whose projector app runs CecPolicy ships it: the Z9X and RS 20 (LumenProjector) from the Z9X 1.0.9
     base, the Z9X HB (LumenProjector) by its steps (its kernel has /sys/mtk_pm/wakeup_reason/name); a recipe never adds
     it to an image whose app has no CecPolicy (the LumenProjector line: X50, TITAN, RS30, MIRA, AURA; the Play 6, whose
     stock has no mtk_pm driver: CecFrameworkWake). The X50 family keeps the copy of its Z9X base unread.
HB beta30 shipped without it: every remote wake after an armed sleep was taken for an HDMI-CEC wake and slept again
after 2 minutes. Red on the tree when any point breaks, and red on a scratch copy for every mutant.
  python3 tools/devices/test/wake_helper_test.py [--no-mutants]
"""
import os
import re
import shutil
import subprocess
import sys
import tempfile

RC, SH = "lumen_power_cec.rc", "lumen_power_wake.sh"
SRC = "devices/g0130/image/"   # the one copy of both files in the tree (the HB recipe stages it)
RC_PATH = "etc/init/" + RC
# the Z9X 1.0.9 system image every Z9X / X50 family / TITAN / RS 20 image starts from carries both files (tar listing of
# build/lumen_v1-1.0.9/system_tv_lumen_v1_public_nogms_signed.tar: system/etc/init/lumen_power_cec.rc,
# system/etc/xgimi/lumen_power_wake.sh, tools/lumen_v1.sh installs every z9x_power*.rc and .sh of its overlay/v1 copy there)
Z9X_BASE_MARK = "z9x-1.0.9"
Z9X_BASE_FILES = {RC_PATH, "etc/xgimi/" + SH}
POLICY = "src/org/lumen/projector/cec/CecPolicy.java"


def runs_policy(root, codename, steps):
    """Does the projector app this plan installs run cec/CecPolicy (its assembled recipe has the file)?"""
    sys.path.insert(0, os.path.join(root, "tools", "devices"))
    sys.modules.pop("assemble_app", None)
    import assemble_app
    apps = {os.path.basename(x)[:-4] for _, op, a in steps if op in ("install", "place", "tar_add")
            for x in a if x.endswith("Projector.apk")}
    for app in sorted(apps):
        r = assemble_app.find_recipe(root, codename, app)
        if r and POLICY in assemble_app.assemble(root, r, codename=codename)[0]:
            return True
    return False


def rel(dest):
    """'etc/...' of a tree path ({sys}/etc/...) or a tar member (system/etc/...), else None."""
    m = re.search(r"(?:^|/)system/(etc/.+)$", dest)
    return m.group(1) if m else None


def script_of(rc_text):
    for line in rc_text.splitlines():
        w = line.split()
        if len(w) == 4 and w[:3] == ["service", "z9x_power_wake", "/system/bin/sh"]:
            return w[3]
    return None


def included(root, staged, steps):
    """STEPS with the rows of each `include` of a staged step file in its place (vendors/xgimi/image/arm64_layer.tsv),
    {sys} read as system so rel() sees their image paths."""
    import recipe
    for n, op, a in steps:
        f = staged.get(a[0]) if op == "include" and a else None
        if not f:
            yield n, op, a
            continue
        for m, _when, iop, iargs in recipe.read_steps(os.path.join(root, f)):
            yield m, iop, [x.replace("{sys}", "system") for x in iargs]


def check(root):
    """[(device, problem)] and {device: how it ships the helper} for the tree at ROOT."""
    sys.path.insert(0, os.path.join(root, "tools", "build"))
    for m in ("build", "recipe"):
        sys.modules.pop(m, None)
    import build
    from recipe import RecipeError
    rc_text = open(os.path.join(root, SRC, RC)).read()
    script = script_of(rc_text)
    bad, how = [], {}
    if not script or not script.startswith("/system/etc/"):
        return [(SRC, "%s has no 'service z9x_power_wake /system/bin/sh /system/etc/...' line" % RC)], how
    want = {RC_PATH, rel(script)}
    devs = sorted(c for c in os.listdir(os.path.join(root, "devices"))
                  if not c.startswith(("_", ".")) and build.recipe.layered.exists(os.path.join(root, "devices", c, "build.conf")))
    for c in devs:
        try:
            d = build.descriptor(root, c)
        except RecipeError as e:
            bad.append((c, str(e)))
            continue
        pin = os.path.join(root, d.raw.get("base_pin", ""))
        from_base = os.path.isfile(pin) and Z9X_BASE_MARK in open(pin).read()
        staged = {os.path.basename(f): f for f in build.stage_files(root, d)}
        plans = []
        for name, args in build.variants(d):
            for s in d.raw.get("samples", "").split():
                try:
                    plans.append((name, s, build.plan_variant(d, s, args, root)[1]))
                except RecipeError:
                    continue
        if not plans:
            bad.append((c, "no variant plan resolves"))
            continue
        shipped_all, policy = [], {}
        for name, s, steps in plans:
            have = set(Z9X_BASE_FILES) if from_base else set()
            placed, pinned = set(), False
            for _, op, a in included(root, staged, steps):
                if op in ("install", "place", "tar_add"):
                    src, dst = {"install": (1, 2), "place": (0, 1), "tar_add": (1, 0)}[op]
                    if len(a) > max(src, dst) and a[src] in (RC, SH):
                        r = rel(a[dst])
                        have.add(r)
                        placed.add(a[src])
                        if a[src] == SH and r != rel(script):
                            bad.append((c, "%s %s: %s goes to %s, the rc runs %s" % (name, s, SH, r, script)))
                elif op == "remove" and a:
                    lst = staged.get(a[0])
                    if lst and os.path.isfile(os.path.join(root, lst)):
                        for line in open(os.path.join(root, lst)):
                            p = line.split("\t")[0].strip()
                            if p and not p.startswith("#"):
                                have.discard(rel(p) or "")
                elif op in ("rm", "tar_rm") and a:
                    have.discard(rel(a[0]) or "")
                elif op == "line" and a[:1] == [RC] and len(a) > 1 and a[1].split() == [
                        "service", "z9x_power_wake", "/system/bin/sh", script]:
                    pinned = True
            ships = RC_PATH in have
            if ships and rel(script) not in have:
                bad.append((c, "%s %s: ships %s without its script %s" % (name, s, RC, script)))
            if not ships and rel(script) in have:
                bad.append((c, "%s %s: ships %s without %s" % (name, s, SH, RC)))
            for f in placed:
                if staged.get(f) != SRC + f:
                    bad.append((c, "%s %s: %s is staged from %s, not %s%s" % (name, s, f, staged.get(f), SRC, f)))
            if placed and not pinned:
                bad.append((c, "%s %s: no line step pins '%s' in %s" % (name, s,
                            "service z9x_power_wake /system/bin/sh " + script, RC)))
            # only an image with the projector app needs the helper (HB t1 is the bare first-boot image), and only when
            # that app runs CecPolicy
            if any(op in ("install", "place", "tar_add") and any(x.endswith("Projector.apk") for x in a)
                   for _, op, a in steps):
                key = tuple(sorted(os.path.basename(x) for _, op, a in steps for x in a if x.endswith("Projector.apk")))
                if key not in policy:
                    policy[key] = runs_policy(root, c, steps)
                shipped_all.append((name, s, ships and want <= have, bool(placed), policy[key]))
        if not shipped_all:
            bad.append((c, "no variant plan installs the projector app"))
            continue
        needs = {p[4] for p in shipped_all}
        if len(needs) > 1:
            bad.append((c, "CecPolicy in some variants only"))
        needs = any(needs)
        ships = all(p[2] for p in shipped_all)
        added = any(p[3] for p in shipped_all)
        how[c] = "%-14s helper %s" % ("CecPolicy" if needs else "no CecPolicy",
                                     ("from the base" if from_base else "by steps" if added else "none")
                                     if any(p[2] for p in shipped_all) else "none")
        if needs and not ships:
            bad.append((c, "its projector app runs CecPolicy but %s: CecPolicy cannot tell an HDMI-CEC wake from the "
                           "remote's (variants without it: %s)" % (
                               "the image has no wake reason helper", [p[:2] for p in shipped_all if not p[2]])))
        if not needs and added:
            bad.append((c, "its recipe adds the wake reason helper, but its projector app has no CecPolicy to read it"))
    return bad, how


def scratch(src):
    t = tempfile.mkdtemp(prefix="wakehelper.")
    for d in ("devices", "vendors", "tools"):
        shutil.copytree(os.path.join(src, d), os.path.join(t, d), ignore=shutil.ignore_patterns("__pycache__", "build"))
    for d in ("apps", "platform"):     # read only: the recipes assemble and stage from them
        os.symlink(os.path.join(src, d), os.path.join(t, d))
    return t


def edit(root, path, old, new):
    p = os.path.join(root, path)
    sys.path.insert(0, os.path.join(root, "tools", "devices"))
    import layered
    layered.unfold(p)   # a descriptor of the scratch copy as its own file (the file wins over the TOML table)
    t = open(p).read()
    assert t.count(old) == 1, "mutant anchor not unique in %s: %r" % (path, old)
    open(p, "w").write(t.replace(old, new))


MUTANTS = [
    ("HB without the script (beta30)", "devices/g0130/image/steps.tsv",
     "lumen\tinstall\t0755\tlumen_power_wake.sh\t{sys}/etc/xgimi/lumen_power_wake.sh\n", ""),
    ("HB without both files", "devices/g0130/image/steps.tsv",
     "lumen\tinstall\t0644\tlumen_power_cec.rc\t{sys}/etc/init/lumen_power_cec.rc\n"
     "lumen\tinstall\t0755\tlumen_power_wake.sh\t{sys}/etc/xgimi/lumen_power_wake.sh\n", ""),
    ("HB script at the export path system/etc/", "devices/g0130/image/steps.tsv",
     "{sys}/etc/xgimi/lumen_power_wake.sh\n", "{sys}/etc/lumen_power_wake.sh\n"),
    ("HB rc without its service line pinned", "devices/g0130/image/steps.tsv",
     "lumen\tline\tlumen_power_cec.rc\tservice z9x_power_wake /system/bin/sh /system/etc/xgimi/lumen_power_wake.sh\n", ""),
    ("RS30 recipe adds the helper its LumenProjector never reads", "devices/g0155/image/steps.tsv",
     "*\tplace\tlumen_hdmirx.sh\t{sys}/etc/lumen/lumen_hdmirx.sh\t0755\t0\t0\t{LABEL}\n",
     "*\tplace\tlumen_hdmirx.sh\t{sys}/etc/lumen/lumen_hdmirx.sh\t0755\t0\t0\t{LABEL}\n"
     "*\tneed\tlumen_power_cec.rc\tlumen_power_wake.sh\n"
     "*\tline\tlumen_power_cec.rc\tservice z9x_power_wake /system/bin/sh /system/etc/xgimi/lumen_power_wake.sh\n"
     "*\tplace\tlumen_power_cec.rc\t{sys}/etc/init/lumen_power_cec.rc\t0644\t0\t0\t{LABEL}\n"
     "*\tplace\tlumen_power_wake.sh\t{sys}/etc/xgimi/lumen_power_wake.sh\t0755\t0\t0\t{LABEL}\n"),
    ("HB script only in the release variants", "devices/g0130/image/steps.tsv",
     "lumen\tinstall\t0755\tlumen_power_wake.sh\t{sys}/etc/xgimi/lumen_power_wake.sh\n",
     "pub\tinstall\t0755\tlumen_power_wake.sh\t{sys}/etc/xgimi/lumen_power_wake.sh\n"),
    ("the Z9X arm64 layer (RS 20) without the rc", "vendors/xgimi/image/arm64_layer_z9x.tsv",
     "!image\tplace\tlumen_power_cec.rc\t{sys}/etc/init/lumen_power_cec.rc\t0644\t0\t0\t{LABEL}\n", ""),
    ("the Z9X arm64 layer (RS 20) without its service line pinned", "vendors/xgimi/image/arm64_layer_z9x.tsv",
     "*\tline\tlumen_power_cec.rc\tservice z9x_power_wake /system/bin/sh /system/etc/xgimi/lumen_power_wake.sh\n", ""),
    ("the X50 recipe takes the Z9X arm64 layer (the helper without a CecPolicy)", "devices/g0111/image/steps.tsv",
     "!image\tinclude\tarm64_layer.tsv\n", "!image\tinclude\tarm64_layer.tsv\n!image\tinclude\tarm64_layer_z9x.tsv\n"),
    ("the rc runs the script from another path", "devices/g0130/image/lumen_power_cec.rc",
     "/system/bin/sh /system/etc/xgimi/lumen_power_wake.sh", "/system/bin/sh /system/etc/lumen/lumen_power_wake.sh"),
    ("HB takes a copy instead of the devices/g0130/image file", "devices/g0130/build.conf",
     " devices/g0130/image/lumen_power_wake.sh ", " devices/g0130/image/T2_NOTES.md "),
]


def main(argv):
    root = os.path.dirname(os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__)))))
    bad, how = check(root)
    for c in sorted(how):
        print("  %-15s %s" % (c, how[c]))
    for c, m in bad:
        print("FAIL %s: %s" % (c, m))
    print("wake helper images: %d devices, %d problems" % (len(how), len(bad)))
    if bad:
        return 1
    if "--no-mutants" in argv:
        return 0
    killed = alive = 0
    for name, path, old, new in MUTANTS:
        t = scratch(root)
        try:
            edit(t, path, old, new)
            r = subprocess.run([sys.executable, "-B", "-c",
                                "import sys; sys.path.insert(0, %r); import wake_helper_test as w; b, _ = w.check(%r); "
                                "sys.exit(1 if b else 0)" % (os.path.dirname(os.path.abspath(__file__)), t)],
                               capture_output=True, text=True)
            if r.returncode == 0:
                alive += 1
                print("ALIVE " + name)
            elif r.returncode == 1:
                killed += 1
            else:
                alive += 1
                print("BROKEN " + name + ": " + (r.stderr or r.stdout)[-400:])
        finally:
            shutil.rmtree(t, ignore_errors=True)
    print("wake helper mutants: %d killed, %d alive" % (killed, alive))
    return 0 if alive == 0 else 1


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
