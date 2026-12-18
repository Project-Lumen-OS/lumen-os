#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""live_only_test.py: the image recipes that carry the flags ota (the OTA client) and install (the install for good from
Lumen OS Live), read from the registry, no model list here.

- A Lumen OS Live only model (its descriptor turns both flags off, flags_off, and derives liveonly for every plan;
  exactly those models derive it): in every plan of it, of every kind (t1 included), liveonly is on, nothing installs
  the updater, the OTA gate, bootctl, OTA certificates or the installer, the base's otacerts.zip is removed, the
  product build.prop block (props.py write on the staged inputs) has no ro.lumen.ota.* and no ro.lumen.dsu_install,
  and its one image check (verify.tsv, verify.py's own rows and flags, given flags=) turns red on an image that carries
  otacerts.zip, an ro.lumen.ota.* property (product or system build.prop), ro.lumen.dsu_install, the updater, bootctl,
  the OTA gate or script or rc, or the installer, its script or rc, and stays green on one that carries none;
  --ota-test is refused. A model of the same recipe with ota and install has no liveonly and no such removal.
- A model whose image puts its own code on the model lists of the shared image scripts (derive addcodes, var.ADD_CODE):
  each sub_file row of its plans replaces exactly one line of the staged script (the engine refuses any other count,
  so a moved anchor stops the build) and the result names the code; a model of the same recipe without addcodes has
  no such row, so its scripts are the source bytes.

  python3 -B tools/devices/test/live_only_test.py"""
import importlib.util
import os
import re
import shutil
import subprocess
import sys
import tempfile

G = os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", ".."))
sys.path.insert(0, os.path.join(G, "tools", "build"))
sys.path.insert(0, os.path.join(G, "tools", "devices"))
import layered  # noqa: E402
import build  # noqa: E402
import recipe  # noqa: E402
import engine  # noqa: E402

n = bad = 0


def ok(what, cond):
    global n, bad
    n += 1
    if not cond:
        bad += 1
        print("FAIL " + what)


def load(name, rel):
    spec = importlib.util.spec_from_file_location(name, os.path.join(G, rel))
    m = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(m)
    return m


VERIFY = load("verify_live", "build-logic/image/verify.py")
# what a Live only image never installs (a path of the image tree, as the plan's content steps name it)
NEVER = ("/app/LumenUpdater", "/priv-app/LumenDsuInstall", "/bin/bootctl", "/etc/security/otacerts.zip",
         "/etc/lumen/lumen_ota.sh", "/etc/lumen/ota_gate.conf", "/etc/init/lumen_ota.rc", "/etc/init/update_verifier.rc",
         "/etc/init/lumen_dsu_install.rc", "/etc/lumen/lumen_dsu_install.sh")
CONTENT = {"install", "place", "mkdir", "apk_roles", "prebuilt", "append", "copy_dir", "tar_add"}
FLAG_OPS = {"flag", "flag_line", "flag_prop", "flag_all", "flag_file", "let", "let_re", "cut"}
CHECK_OPS = {"absent", "prop_none", "prop_prefix_none"}


def descriptors():
    out = {}
    for c in sorted(os.listdir(os.path.join(G, "devices"))):
        if layered.exists(os.path.join(G, "devices", c, "build.conf")):
            try:
                out[c] = build.descriptor(G, c)
            except (SystemExit, Exception):
                continue
    return out


def plans(d):
    for name, args in build.variants(d):
        for s in d.raw.get("samples", "").split():
            try:
                v, steps = build.plan_variant(d, s, args, G)
            except recipe.RecipeError:
                continue
            yield "%s %s" % (name, s), v, steps


def staged(c):
    r = subprocess.run([sys.executable, "-B", os.path.join(G, "tools/build/build.py"), "files", c, "--no-built"],
                       cwd=G, capture_output=True, text=True)
    files = [l.strip() for l in r.stdout.splitlines() if l.strip() and not l.startswith(("build:", "#"))]
    t = tempfile.mkdtemp(prefix="live.")
    for f in files:
        p, dst = os.path.join(G, f), os.path.join(t, os.path.basename(f))
        if os.path.isfile(p) and not os.path.exists(dst):
            shutil.copy(p, dst)
    return t


def props_block(stage, steps, home):
    pw = [a for _, op, a in steps if op == "run" and a[:2] == ["props.py", "write"]]
    if not pw:
        return None
    a = [x.replace("~/", home + "/") for x in pw[0][2:]]
    indir = os.path.dirname(a[0])
    out = os.path.join(stage, "props_out.txt")
    a = [x.replace(indir, stage) for x in a]
    a = [("out=" + out) if x.startswith("out=") else x for x in a]
    r = subprocess.run([sys.executable, "-B", os.path.join(G, "build-logic/image/props.py"), "write"] + a,
                       cwd=stage, capture_output=True, text=True)
    return open(out, encoding="utf-8").read() if r.returncode == 0 else "FAILED " + r.stdout + r.stderr


def verify_bad(stage, steps, plant):
    """verify.py's flags and its absent / prop-none rows on a made-up image tree with PLANT's files: its errors"""
    vr = [a for _, op, a in steps if op in ("run", "run_root") and a[:1] == ["verify.py"]]
    w = tempfile.mkdtemp(prefix="livev.")
    try:
        for rel, text in plant.items():
            os.makedirs(os.path.dirname(os.path.join(w, "new", rel)), exist_ok=True)
            open(os.path.join(w, "new", rel), "w", encoding="utf-8").write(text)
        os.makedirs(os.path.join(w, "base"), exist_ok=True)
        os.makedirs(os.path.join(w, "new"), exist_ok=True)
        words = []
        for x in vr[0][2:]:
            if x.startswith(">"):
                continue
            k, _, val = x.partition("=")
            words.append("%s=%s" % (k, {"base": os.path.join(w, "base"), "new": os.path.join(w, "new"),
                                        "in": stage}.get(k, val)))
        ver = VERIFY.Verify(os.path.join(stage, "verify.tsv"), words)
        for _, wh, op, rargs in ver.rows:
            o = op.replace("-", "_")
            if ver.when(wh) and (o in FLAG_OPS or o in CHECK_OPS):
                getattr(ver, "op_" + o)(*[ver.x(x) for x in rargs])
        return ver.bad
    finally:
        shutil.rmtree(w)


class Sub:
    """the engine's own sub_file on a scratch folder"""
    def __init__(self, d):
        self.d = d

    def p(self, name):
        return os.path.join(self.d, name)

    def die(self, msg):
        raise engine.BuildError(msg)


home = os.path.expanduser("~")
descs = descriptors()
live = {c: d for c, d in descs.items() if {"ota", "install"} <= set(d.raw.get("flags_off", "").split())}
adds = {c: d for c, d in descs.items() if any(w.startswith("addcodes:") for w in d.raw.get("derive", "").split())}
ok("the registry has a Lumen OS Live only model of the flags ota and install", bool(live))
recipes_with_adds = {d.raw.get("steps") for d in adds.values()}
recipes_live = {d.raw.get("steps") for d in live.values()}

# liveonly is the model's, not the plan kind's: exactly the descriptors without ota and install derive it, for every plan
for c, d in sorted(descs.items()):
    derive = d.raw.get("derive", "").split()
    if c in live:
        ok("%s: drops ota and install and derives liveonly:* (every plan)" % c, "liveonly:*" in derive
           and not [w for w in derive if w.split(":")[0] in ("ota", "install")])
    elif d.raw.get("steps") in recipes_live:
        ok("%s: has the flags ota and install, so no liveonly" % c, not [w for w in derive if w.startswith("liveonly:")])
        for name, v, steps in plans(d):
            ok("%s %s: no liveonly flag, the base otacerts.zip stays as the plan had it" % (c, name),
               "liveonly" not in v.flags and not [a for _, op, a in steps
                                                  if op == "rm" and a[0].endswith("/etc/security/otacerts.zip")])

for c, d in sorted(live.items()):
    stage = staged(c)
    try:
        seen = checked = 0
        for name, v, steps in plans(d):
            seen += 1
            flags = set(v.flags)
            ok("%s %s: liveonly is on" % (c, name), "liveonly" in flags)
            content = [" ".join(a) for _, op, a in steps if op in CONTENT]
            hit = sorted({x for x in NEVER for a in content if x in a})
            ok("%s %s: no updater, OTA gate, bootctl, OTA certificates or installer installed %s" % (c, name, hit), not hit)
            ok("%s %s: the base otacerts.zip is removed" % (c, name),
               any(op == "rm" and a[0].endswith("/etc/security/otacerts.zip") for _, op, a in steps))
            block = props_block(stage, steps, home)
            if block is not None:
                ok("%s %s: props.py write ran (%s)" % (c, name, block[:200]), not block.startswith("FAILED"))
                keys = [l.split("=", 1)[0].lstrip("+") for l in block.splitlines() if "=" in l and not l.startswith("#")]
                ok("%s %s: no ro.lumen.ota.* or ro.lumen.dsu_install in the product block %s" % (c, name, keys),
                   not [k for k in keys if k.startswith("ro.lumen.ota.") or k == "ro.lumen.dsu_install"])
            vr = [a for _, op, a in steps if op in ("run", "run_root") and a[:1] == ["verify.py"]]
            ok("%s %s: one image check, given the recipe's flags" % (c, name),
               len(vr) == 1 and any(x.startswith("flags=") and "liveonly" in x for x in vr[0]))
            if len(vr) != 1:
                continue
            checked += 1
            clean = verify_bad(stage, steps, {})
            ok("%s %s: the image check is green on an image without them %s" % (c, name, clean), not clean)
            for what, plant in (
                    ("otacerts.zip", {"system/etc/security/otacerts.zip": "x"}),
                    ("ro.lumen.ota.last_copy in the product build.prop",
                     {"system/product/etc/build.prop": "ro.lumen.ota.last_copy=x\n"}),
                    ("ro.lumen.ota.gate in the system build.prop", {"system/build.prop": "ro.lumen.ota.gate=1\n"}),
                    ("ro.lumen.dsu_install", {"system/product/etc/build.prop": "ro.lumen.dsu_install=1\n"}),
                    ("the installer", {"system/priv-app/LumenDsuInstall/LumenDsuInstall.apk": "x"}),
                    ("the installer script", {"system/etc/lumen/lumen_dsu_install.sh": "x"}),
                    ("the installer rc", {"system/etc/init/lumen_dsu_install.rc": "x"}),
                    ("the updater", {"system/app/LumenUpdater/LumenUpdater.apk": "x"}),
                    ("bootctl", {"system/bin/bootctl": "x"}),
                    ("the OTA gate", {"system/etc/lumen/ota_gate.conf": "x"}),
                    ("the OTA script", {"system/etc/lumen/lumen_ota.sh": "x"}),
                    ("the OTA rc", {"system/etc/init/lumen_ota.rc": "x"})):
                ok("%s %s: the image check is red on an image with %s" % (c, name, what), bool(verify_bad(stage, steps, plant)))
        ok("%s: plans checked (%d of %d with the image check)" % (c, checked, seen), seen > 0 and checked == seen)
        print("%s: %d plans, each with the Live only rows and the image check" % (c, seen))
        last = d.raw.get("samples", "").split()[-1]
        try:
            build.plan_variant(d, last, ["--release", "--ota-test"], G)
            refused = False
        except recipe.RecipeError:
            refused = True
        ok("%s: --ota-test is refused" % c, refused)
    finally:
        shutil.rmtree(stage)

for c, d in sorted(adds.items()):
    code = d.raw.get("var.ADD_CODE", "")
    ok("%s: var.ADD_CODE is one of its models (%r)" % (c, code), code in (d.raw.get("model", "").split()))
    stage = staged(c)
    try:
        for name, v, steps in plans(d):
            subs = [a for _, op, a in steps if op == "sub_file"]
            if "lumen" not in v.flags:
                ok("%s %s: no script edit outside the Lumen images" % (c, name), not subs)
                continue
            ok("%s %s: two script edits (the NUI fifo stub, the HDMI receiver reader)" % (c, name), len(subs) == 2)
            for a in subs:
                src = os.path.basename(a[1])
                scratch = tempfile.mkdtemp(prefix="livesub.")
                try:
                    shutil.copy(os.path.join(stage, src), os.path.join(scratch, src))
                    orig = open(os.path.join(scratch, src), encoding="utf-8").read()
                    engine.Engine.op_sub_file(Sub(scratch), os.path.join(scratch, src), src, *a[2:])
                    new = open(os.path.join(scratch, src), encoding="utf-8").read()
                    changed = [(x, y) for x, y in zip(orig.split("\n"), new.split("\n")) if x != y]
                    ok("%s %s: %s: exactly one line changed, naming %s" % (c, name, src, code),
                       len(changed) == 1 and re.search(r"(^|[\s\"|])%s([\s\"|]|$)" % re.escape(code), changed[0][1]) is not None)
                    shutil.copy(os.path.join(stage, src), os.path.join(scratch, src))
                    moved = orig.replace(a[2].lstrip("^").replace("\\|", "|"), "#moved ", 1)
                    open(os.path.join(scratch, src), "w", encoding="utf-8").write(moved)
                    try:
                        engine.Engine.op_sub_file(Sub(scratch), os.path.join(scratch, src), src, *a[2:])
                        stopped = False
                    except engine.BuildError:
                        stopped = True
                    ok("%s %s: %s: a moved anchor stops the build" % (c, name, src), stopped)
                finally:
                    shutil.rmtree(scratch)
    finally:
        shutil.rmtree(stage)

for c, d in sorted(descs.items()):
    if c in adds or d.raw.get("steps") not in recipes_with_adds:
        continue
    for name, v, steps in plans(d):
        ok("%s %s: no script edit (a model without addcodes ships the scripts as they are)" % (c, name),
           not [a for _, op, a in steps if op == "sub_file"])

if bad:
    print("live_only_test: %d of %d FAILED" % (bad, n))
    sys.exit(1)
print("live_only_test: %d checks passed" % n)
