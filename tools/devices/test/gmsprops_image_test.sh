#!/bin/bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# gmsprops_image_test.sh: the Google sign-in helper in every image (tools/build/gmsprops.py, devices/_image/gmsprops,
# sources lineage/gmsprops). The layout per userspace, the checks of the staged builds (pin, ELF class, machine, kind),
# the tree and tar writers, the image check (sha256, mode, owner, label, the other userspace's library), the recipe rule
# of tools/build/build.py check, and for EVERY model with an image: its recipe's own step and image check, run on a
# base tree (or tar) of its userspace, find the library, the helper, the rc and the data file with the staged bytes,
# and refuse each one missing or changed. With the real builds in build/gmsprops (lineage/gmsprops/build.sh) also their
# pins.
#   bash tools/devices/test/gmsprops_image_test.sh
set -u
G=$(cd "$(dirname "$0")/../../.." && pwd)
W=$(mktemp -d "${TMPDIR:-/tmp}/gmsprops_test.XXXXXX") || exit 2
: "${W:?}"
trap 'rm -rf "$W"' EXIT
python3 -B - "$G" "$W" <<'PY'
import hashlib, io, os, re, shutil, struct, subprocess, sys, tarfile
from pathlib import Path
G, W = sys.argv[1], sys.argv[2]
sys.path[:0] = [os.path.join(G, "tools", "build"), os.path.join(G, "tools", "devices"),
                os.path.join(G, "build-logic", "image"), os.path.join(G, "devices", "_image", "checks")]
import gmsprops, engine, build, layered, props
bad = 0


def ok(cond, what):
    global bad
    print(("ok   " if cond else "FAIL ") + what)
    bad += 0 if cond else 1


def refused(fn, what):
    try:
        fn()
    except (gmsprops.GmspropsError, engine.BuildError):
        ok(True, what)
        return
    ok(False, what + " (accepted)")


def elf(cls, machine, interp, tail=b""):
    """A minimal little-endian ELF of type ET_DYN with one program header: PT_INTERP (a PIE) or PT_LOAD (a library)."""
    if cls == 1:
        head = b"\x7fELF" + bytes([1, 1, 1]) + bytes(9) + struct.pack("<HHIIIIIHHHHHH", 3, machine, 1, 0, 52, 0, 0, 52, 32, 1, 0, 0, 0)
        ph = struct.pack("<IIIIIIII", 3 if interp else 1, 0, 0, 0, 0, 0, 0, 0)
    else:
        head = b"\x7fELF" + bytes([2, 1, 1]) + bytes(9) + struct.pack("<HHIQQQIHHHHHH", 3, machine, 1, 0, 64, 0, 0, 64, 56, 1, 0, 0, 0)
        ph = struct.pack("<IIQQQQQQ", 3 if interp else 1, 0, 0, 0, 0, 0, 0, 0)
    return head + ph + tail


def stage(d, rc=None, conf=None):
    """A staging folder: fake builds of both userspaces with their pin files, the real rc and data file."""
    os.makedirs(d)
    pins = {"arm": [], "arm64": []}
    for arch, cls, mach in (("arm", 1, 40), ("arm64", 2, 183)):
        os.makedirs(os.path.join(d, "gmsprops", arch))
        for name, interp in ((gmsprops.LIB, False), (gmsprops.BIN, True)):
            b = elf(cls, mach, interp, (arch + name).encode())
            open(os.path.join(d, "gmsprops", arch, name), "wb").write(b)
            pins[arch].append("%s  %s" % (hashlib.sha256(b).hexdigest(), name))
        open(os.path.join(d, gmsprops.PIN % arch), "w").write("\n".join(pins[arch]) + "\n")
    shutil.copy(rc or os.path.join(G, gmsprops.DATA, gmsprops.RC), os.path.join(d, gmsprops.RC))
    shutil.copy(conf or os.path.join(G, gmsprops.DATA, gmsprops.CONF), os.path.join(d, gmsprops.CONF))
    return d


def base_tree(d, abi):
    """The folders of a Lumen base below system/ (lib64 only on a 64-bit userspace)."""
    sysd = os.path.join(d, "system")
    for sub in ["lib", "bin", "etc/init", "etc/lumen"] + (["lib64"] if abi == "arm64" else []):
        os.makedirs(os.path.join(sysd, sub))
    return sysd


owners = {}


def fake_chown(p, uid, gid):   # the owners install() sets, kept for the check (a normal user cannot chown)
    owners[os.path.realpath(p)] = (uid, gid)


gmsprops.os.chown = fake_chown


def meta_of(sysd):
    def meta(rel):
        m = gmsprops.tree_meta(os.path.join(sysd, rel))
        if m is None:
            return None
        uid, gid = owners.get(os.path.realpath(os.path.join(sysd, rel)), (m[2], m[3]))
        return (m[0], m[1], uid, gid) + m[4:]
    return meta


# ---- the layout of each userspace: what Android's build gives these paths
L32, L64 = gmsprops.layout("arm32"), gmsprops.layout("arm64")
ok([e.path for e in L32] == ["lib/liblumen_gmsprops.so", "bin/lumen_gmsprops", "etc/init/lumen_gmsprops.rc",
                             "etc/lumen/gms_props.conf"] and [e.arch for e in L32] == ["arm", "arm", None, None],
   "arm32: the arm library and helper, the rc and the data file")
ok([e.path for e in L64] == ["lib/liblumen_gmsprops.so", "lib64/liblumen_gmsprops.so", "bin/lumen_gmsprops",
                             "etc/init/lumen_gmsprops.rc", "etc/lumen/gms_props.conf"]
   and [e.arch for e in L64] == ["arm", "arm64", "arm64", None, None],
   "arm64: the arm library for the 32-bit zygote, the arm64 library and helper, the rc and the data file")
ok(all((e.mode, e.uid, e.gid, e.label) == ((0o644, 0, 0, gmsprops.SYSTEM_LIB) if e.kind == "lib" else
                                           (0o755, 0, 2000, gmsprops.SYSTEM_FILE) if e.kind == "bin" else
                                           (0o644, 0, 0, gmsprops.SYSTEM_FILE)) for e in L32 + L64),
   "owner, mode, label: libraries 0644 root:root system_lib_file, helper 0755 root:shell, rc and data 0644 system_file")
refused(lambda: gmsprops.layout("x86"), "an unknown abi is refused")

# ---- the staged builds: pins, ELF class, machine and kind
IN = stage(os.path.join(W, "in"))
ok(len(gmsprops.staged(IN, "arm64")) == 5 and len(gmsprops.staged(IN, "arm32")) == 4, "staged(): every source checked")
exp = gmsprops.expected(IN, "arm64")
ok(exp["system/lib64/liblumen_gmsprops.so"][4] == gmsprops.sha256(os.path.join(IN, "gmsprops/arm64/liblumen_gmsprops.so"))
   and exp["system/bin/lumen_gmsprops"][:3] == (0o755, 0, 2000), "expected(): the image checks' view below system/")


def tampered(what, fn, abi="arm64", why=""):
    d = os.path.join(W, "t_" + re.sub(r"\W", "_", what))
    stage(d)
    fn(d)
    try:
        gmsprops.staged(d, abi)
    except gmsprops.GmspropsError as e:
        ok(re.search(why, str(e)) is not None, "staged: %s is refused (%s)" % (what, why or "any reason"))
        return
    ok(False, "staged: %s is refused (accepted)" % what)


tampered("a library that is not its pin", lambda d: open(os.path.join(d, "gmsprops/arm/" + gmsprops.LIB), "ab").write(b"x"),
         why="not the pinned build")
tampered("the arm64 library in the arm folder", lambda d: shutil.copy(os.path.join(d, "gmsprops/arm64/" + gmsprops.LIB),
                                                                      os.path.join(d, "gmsprops/arm/" + gmsprops.LIB)),
         why="not the pinned build")


def swap_pinned(d, arch, name, data):
    p = os.path.join(d, "gmsprops", arch, name)
    old = gmsprops.sha256(p)
    open(p, "wb").write(data)
    pf = os.path.join(d, gmsprops.PIN % arch)
    text = open(pf).read()            # read before the write truncates it
    assert old in text
    open(pf, "w").write(text.replace(old, hashlib.sha256(data).hexdigest()))


tampered("a pinned 64-bit file in the 32-bit build", lambda d: swap_pinned(d, "arm", gmsprops.LIB, elf(2, 183, False)), "arm32",
         "ELF class 2 machine 183 lib, want the arm lib")
tampered("a pinned x86 file in the arm build", lambda d: swap_pinned(d, "arm", gmsprops.LIB, elf(1, 3, False)), "arm32",
         "ELF class 1 machine 3 lib, want the arm lib")
tampered("a pinned library in the helper's place", lambda d: swap_pinned(d, "arm64", gmsprops.BIN, elf(2, 183, False)),
         why="ELF class 2 machine 183 lib, want the arm64 bin")
tampered("a pinned helper in the library's place", lambda d: swap_pinned(d, "arm64", gmsprops.LIB, elf(2, 183, True)),
         why="ELF class 2 machine 183 bin, want the arm64 lib")
tampered("a pinned non-ELF file", lambda d: swap_pinned(d, "arm64", gmsprops.LIB, b"#!/bin/sh\n" * 10), why="not a little-endian ELF")
tampered("a missing build", lambda d: os.remove(os.path.join(d, "gmsprops/arm64/" + gmsprops.BIN)), why="is missing")
def first_pin_only(d):
    pf = os.path.join(d, gmsprops.PIN % "arm")
    first = open(pf).read().split("\n")[0]
    assert first.endswith(gmsprops.LIB)
    open(pf, "w").write(first + "\n")


tampered("a pin file without the helper", first_pin_only, "arm32", "pins liblumen_gmsprops.so, want")
tampered("an rc without the check-in start", lambda d: open(os.path.join(d, gmsprops.RC), "w").write(
    open(os.path.join(G, gmsprops.DATA, gmsprops.RC)).read().replace(gmsprops.RC_LINES[1], "")), why="lacks the line")
tampered("an rc without the apply line", lambda d: open(os.path.join(d, gmsprops.RC), "w").write(
    open(os.path.join(G, gmsprops.DATA, gmsprops.RC)).read().replace(gmsprops.RC_LINES[0], "")), why="lacks the line")
tampered("an rc without the trigger on the shared signal", lambda d: open(os.path.join(d, gmsprops.RC), "w").write(
    open(os.path.join(G, gmsprops.DATA, gmsprops.RC)).read().replace(gmsprops.TRIGGER + "\n", "")),
    why="does not apply the helper on sys.lumen.gapps")
tampered("an rc whose shared signal only restarts", lambda d: open(os.path.join(d, gmsprops.RC), "w").write(
    open(os.path.join(G, gmsprops.DATA, gmsprops.RC)).read().replace(gmsprops.TRIGGER + "\n" + gmsprops.RC_LINES[0],
                                                                      gmsprops.TRIGGER + "\n" + gmsprops.RC_LINES[0].replace(" apply", " restart"))),
    why="does not apply the helper on sys.lumen.gapps")
tampered("an rc that applies only on mounted:6", lambda d: open(os.path.join(d, gmsprops.RC), "w").write(
    open(os.path.join(G, gmsprops.DATA, gmsprops.RC)).read().replace(gmsprops.TRIGGER, "on property:sys.lumen.gapps=mounted:6")),
    why="does not apply the helper on sys.lumen.gapps")
tampered("an rc with the shared trigger twice", lambda d: open(os.path.join(d, gmsprops.RC), "w").write(
    open(os.path.join(G, gmsprops.DATA, gmsprops.RC)).read() + "\n" + gmsprops.TRIGGER + "\n" + gmsprops.RC_LINES[0] + "\n"),
    why="does not apply the helper on sys.lumen.gapps")
tampered("a missing data file", lambda d: os.remove(os.path.join(d, gmsprops.CONF)), why="missing or empty")
tampered("an empty data file", lambda d: open(os.path.join(d, gmsprops.CONF), "w").close(), why="missing or empty")

# ---- the tree writer and the image check (owners through install's chown, labels where the host has xattrs)
for abi in ("arm32", "arm64"):
    sysd = base_tree(os.path.join(W, "tree_" + abi), abi)
    gmsprops.install(IN, abi, sysd)
    ok(gmsprops.check_tree(IN, abi, sysd, meta_of(sysd)) == [], "%s: install writes exactly the layout the check wants" % abi)
    refused(lambda: gmsprops.install(IN, abi, sysd), "%s: install never overwrites a file" % abi)
    other = "arm32" if abi == "arm64" else "arm64"
    ok(any("userspace" in x for x in gmsprops.check_tree(IN, other, sysd, meta_of(sysd))),
       "%s: the check of the other userspace refuses it (a %s userspace)" % (abi, abi))
    refused(lambda: gmsprops.install(IN, other, base_tree(os.path.join(W, "x_" + abi), abi)),
            "%s: install of the other userspace's layout is refused" % abi)
    for e in gmsprops.layout(abi):
        p = os.path.join(sysd, e.path)
        keep = open(p, "rb").read()
        os.chmod(p, 0o644)
        os.remove(p)
        ok(any(e.path in x for x in gmsprops.check_tree(IN, abi, sysd, meta_of(sysd))), "%s: a missing %s is refused" % (abi, e.path))
        open(p, "wb").write(keep + b"\n")
        os.chmod(p, e.mode)
        ok(any(e.path in x for x in gmsprops.check_tree(IN, abi, sysd, meta_of(sysd))), "%s: a changed %s is refused" % (abi, e.path))
        open(p, "wb").write(keep)
        os.chmod(p, 0o777)
        ok(any(e.path in x for x in gmsprops.check_tree(IN, abi, sysd, meta_of(sysd))), "%s: another mode of %s is refused" % (abi, e.path))
        os.chmod(p, e.mode)
        owners[os.path.realpath(p)] = (0, 1000)
        ok(any(e.path in x for x in gmsprops.check_tree(IN, abi, sysd, meta_of(sysd))), "%s: another owner of %s is refused" % (abi, e.path))
        owners[os.path.realpath(p)] = (e.uid, e.gid)
    ok(gmsprops.check_tree(IN, abi, sysd, meta_of(sysd)) == [], "%s: the restored tree is green again" % abi)
    p = os.path.join(sysd, gmsprops.layout(abi)[0].path)
    keep = open(p, "rb").read()
    os.remove(p)
    open(p + ".real", "wb").write(keep)
    os.symlink(os.path.basename(p) + ".real", p)
    ok(any("not a regular file" in x for x in gmsprops.check_tree(IN, abi, sysd, meta_of(sysd))),
       "%s: a symlink in the library's place is refused (not a regular file)" % abi)
    os.remove(p)
    os.rename(p + ".real", p)
    os.chmod(p, 0o644)
noparent = base_tree(os.path.join(W, "noparent"), "arm32")
os.rmdir(os.path.join(noparent, "etc/lumen"))
refused(lambda: gmsprops.install(IN, "arm32", noparent), "install needs the base's folders (no etc/lumen: refused)")
sysd = os.path.join(W, "tree_arm32", "system")
open(os.path.join(sysd, "lib64"), "w").close()
ok(gmsprops.abi_of(sysd) == "arm32", "abi_of: a userspace is arm64 only with a lib64 folder")
os.remove(os.path.join(sysd, "lib64"))
os.makedirs(os.path.join(sysd, "lib64"))
shutil.copy(os.path.join(IN, "gmsprops/arm64/" + gmsprops.LIB), os.path.join(sysd, "lib64", gmsprops.LIB))
ok(gmsprops.check_tree(IN, "arm32", sysd, meta_of(sysd)) != [], "a lib64 folder in a 32-bit image is refused")
# labels: a labelled tree must carry the layout's labels (synthetic metadata: the Mac has no xattrs)
lab = {e.path: (True, e.mode, e.uid, e.gid, e.label, sha) for e, sha in gmsprops.staged(IN, "arm64")}
ok(gmsprops.problems(IN, "arm64", lab.get, True) == [], "labels: the layout's labels pass")
lab["lib64/" + gmsprops.LIB] = lab["lib64/" + gmsprops.LIB][:4] + (gmsprops.SYSTEM_FILE,) + lab["lib64/" + gmsprops.LIB][5:]
ok(gmsprops.problems(IN, "arm64", lab.get, True) != [], "labels: a library labelled system_file is refused")
ok(gmsprops.problems(IN, "arm64", lab.get, False) == [], "labels: an unlabelled tree (labelled when packed) is not")


# ---- the tar writer (the Z9X) through the engine op and tools/patch_tar.py, then the tar check
def base_tar(path, abi):
    with tarfile.open(path, "w", format=tarfile.PAX_FORMAT) as t:
        for n in ["system", "system/lib", "system/bin", "system/etc", "system/etc/init", "system/etc/lumen"] + \
                 (["system/lib64"] if abi == "arm64" else []):
            i = tarfile.TarInfo(n); i.type = tarfile.DIRTYPE; i.mode = 0o755
            i.pax_headers = {"SCHILY.xattr.security.selinux": gmsprops.SYSTEM_FILE + "\x00"}
            t.addfile(i)
    return path


class D: raw = {"root": "user", "pack": "erofs"}
class V: d = D(); vals = {"t": W}


def tar_run(abi, indir=IN):
    e = engine.Engine(V(), indir)
    e.op_tar_gmsprops(abi)
    out = os.path.join(W, "out_%s.tar" % abi)
    rc = subprocess.run([sys.executable, os.path.join(G, "tools/patch_tar.py"), base_tar(os.path.join(W, "base_%s.tar" % abi), abi),
                         out] + e.tar_args, capture_output=True).returncode
    return rc, out, e


for abi in ("arm32", "arm64"):
    rc, out, e = tar_run(abi)
    ok(rc == 0 and gmsprops.check_tar(IN, abi, out) == [], "%s: tar_gmsprops + patch_tar.py write the layout, owners and labels" % abi)
    ok(sorted(e.tar_paths) == sorted("system/" + x.path for x in gmsprops.layout(abi)), "%s: every entry is a changed member" % abi)
    ok(gmsprops.check_tar(IN, "arm64" if abi == "arm32" else "arm32", out) != [], "%s: the tar check of the other userspace refuses it" % abi)
rc, out, e = tar_run("arm64")
for e_ in gmsprops.layout("arm64"):
    for what, fix in (("missing", lambda ti: None), ("relabelled", lambda ti: ti.pax_headers.update(
            {"SCHILY.xattr.security.selinux": "u:object_r:vendor_file:s0\x00"}) or ti),
                      ("re-owned", lambda ti: setattr(ti, "gid", 0) or setattr(ti, "uid", 1000) or ti),
                      ("changed", "data")):
        bent = os.path.join(W, "bent.tar")
        with tarfile.open(out) as s, tarfile.open(bent, "w", format=tarfile.PAX_FORMAT) as d:
            for m in s:
                data = s.extractfile(m).read() if m.isreg() else None
                if m.name == "system/" + e_.path:
                    if fix == "data":
                        data += b"x"
                        m.size = len(data)
                    else:
                        m = fix(m)
                        if m is None:
                            continue
                d.addfile(m, io.BytesIO(data) if data is not None else None)
        ok(any(e_.path in x for x in gmsprops.check_tar(IN, "arm64", bent)), "tar: a %s %s is refused" % (what, e_.path))
bad_in = stage(os.path.join(W, "in_bad"))
open(os.path.join(bad_in, "gmsprops/arm64/" + gmsprops.LIB), "ab").write(b"x")
refused(lambda: engine.Engine(V(), bad_in).op_tar_gmsprops("arm64"), "tar_gmsprops: a build that is not its pin stops the build")
refused(lambda: engine.Engine(V(), IN).op_tar_gmsprops("x86"), "tar_gmsprops: an unknown abi stops the build")


# ---- the tree op: checks the staging folder, then hands tree.py exactly IN, ABI, SYSDIR (root on the build host)
class TE(engine.Engine):
    def tree(self, *args, out=None):
        self.called = args


te = TE(V(), IN)
te.op_gmsprops("arm32", "/x/system")
ok(te.called == ("gmsprops", IN, "arm32", "/x/system"), "gmsprops op: tree.py gmsprops IN ABI SYSDIR")
te = TE(V(), bad_in)
refused(lambda: te.op_gmsprops("arm64", "/x/system"), "gmsprops op: a build that is not its pin stops the build")
ok(not hasattr(te, "called"), "gmsprops op: nothing is written before the inputs check")
tree_src = open(os.path.join(G, "tools/build/tree.py")).read()
ok('op == "gmsprops"' in tree_src and "gmsprops.install(" in tree_src, "tree.py: the gmsprops op writes through gmsprops.install")

# ---- the recipe rule of build.py check
CHK = lambda target, abi="arm64": (9, "run_root", ["gmsprops.py", "check", "/in", abi] + target)
FS = lambda target: (8, "run_root", ["first_start.py", "check", "/in/first_start_prop.txt"] + target)
OP = (5, "gmsprops", ["arm64", "/t/root/system"])
ok(build.gmsprops_rule([OP, FS(["/t/mn/system"]), CHK(["/t/mn/system"])], "arm64") is None, "rule: the step and its image check pass")
ok(build.gmsprops_rule([(5, "tar_gmsprops", ["arm64"]), FS(["--tar", "/t/x.tar"]), CHK(["--tar", "/t/x.tar"])], "arm64") is None,
   "rule: the tar step and its tar check pass")
for what, steps, abi in (("no step", [FS(["/t/mn/system"]), CHK(["/t/mn/system"])], "arm64"),
                         ("a step of another abi", [OP, FS(["/t/mn/system"]), CHK(["/t/mn/system"], "arm32")], "arm32"),
                         ("a check of another abi", [OP, FS(["/t/mn/system"]), CHK(["/t/mn/system"], "arm32")], "arm64"),
                         ("no image check", [OP, FS(["/t/mn/system"])], "arm64"),
                         ("the check before the step", [CHK(["/t/mn/system"]), OP, FS(["/t/mn/system"])], "arm64"),
                         ("the check on another target than the image's last first-start check",
                          [OP, FS(["/t/mn/system"]), CHK(["/t/root/system"])], "arm64"),
                         ("two steps", [OP, OP, FS(["/t/mn/system"]), CHK(["/t/mn/system"])], "arm64")):
    ok(build.gmsprops_rule(steps, abi) is not None, "rule: %s is refused" % what)

# ---- the one way out: build.conf gmsprops_off=<a written reason>, never next to a variant that places the helper
for reason, places, want, what in (("", True, False, "no opt-out, the helper placed"),
                                   ("", False, False, "no opt-out (the missing step is the step rule's error)"),
                                   ("not needed", False, True, "an opt-out without a written reason"),
                                   ("no Google services on this line yet", False, False, "an opt-out with a written reason"),
                                   ("no Google services on this line yet", True, True,
                                    "an opt-out while a variant places the helper")):
    ok((build.gmsprops_off_problem(reason, places) is not None) == want,
       "opt-out: %s is %s" % (what, "refused" if want else "accepted"))

# ---- every model with an image: its recipe's step and image check, run on a base of its userspace
models = {}
for c in sorted(os.listdir(os.path.join(G, "devices"))):
    dc = os.path.join(G, "devices", c, "device.conf")
    if layered.exists(dc) and layered.effective(dc).get("image") != "none":
        models[c] = layered.effective(dc)["abi"]
ok(len(models) >= 26, "%d models with an image" % len(models))
ok(not [c for c in models if build.descriptor(G, c).raw.get(build.GMSPROPS_OFF)],
   "no model opts out of the helper (gmsprops_off): every image carries it")
families = {}
for c, abi in sorted(models.items()):
    d = build.descriptor(G, c)
    families.setdefault(d.raw["steps"], set()).add(c)
    samples = d.raw.get("samples", "").split()
    plans = []
    for name, args in build.variants(d):
        try:
            plans.append(build.plan_variant(d, samples[-1], args, G)[1])
        except build.RecipeError:
            pass
    ok(plans and any(build.gmsprops_rule(s, abi) is None for s in plans),
       "%s (%s, %s): a variant of %s places the helper and checks its image" % (c, abi, samples[-1], d.raw["steps"]))
    steps = next((s for s in plans if build.gmsprops_rule(s, abi) is None), [])
    op = [(o, a) for _, o, a in steps if o in build.GMSPROPS_OPS]
    chk = [a for _, o, a in steps if o in ("run", "run_root") and a[:2] == ["gmsprops.py", "check"]]
    if not op or not chk:
        continue
    work = os.path.join(W, "m_" + c)
    if op[0][0] == "tar_gmsprops":
        e = engine.Engine(V(), IN)
        e.op_tar_gmsprops(*op[0][1])
        out = os.path.join(work + ".tar")
        rc = subprocess.run([sys.executable, os.path.join(G, "tools/patch_tar.py"), base_tar(work + ".base.tar", abi), out]
                            + e.tar_args, capture_output=True).returncode
        res = [gmsprops.check_tar(IN, a[3], out) for a in chk]
        ok(rc == 0 and res and all(r == [] for r in res), "%s: the recipe's tar step and its check find every file" % c)
        continue
    sysd = base_tree(work, abi)
    gmsprops.install(IN, op[0][1][0], sysd)
    ok(all(gmsprops.check_tree(IN, a[3], sysd, meta_of(sysd)) == [] for a in chk),
       "%s: the recipe's step and its image check find the library, the helper, the rc and the data file" % c)
    for e in gmsprops.layout(abi):
        p = os.path.join(sysd, e.path)
        keep = open(p, "rb").read()
        open(p, "wb").write(keep[:-1] + b"?")
        refused_all = all(any(e.path in x for x in gmsprops.check_tree(IN, a[3], sysd, meta_of(sysd))) for a in chk)
        open(p, "wb").write(keep)
        ok(refused_all, "%s: the recipe's check refuses a changed %s" % (c, e.path))
ok(set(families) == {"devices/g0082/image/steps.tsv", "devices/g0130/image/steps.tsv",
                     "devices/g0058/image/steps.tsv", "devices/g0111/image/steps.tsv",
                     "devices/g0155/image/steps.tsv", "vendors/xgimi/lines/rs20/image/steps.tsv"},
   "the six recipes (Z9X, HB, Play 6, X50 and TITAN, RS30 and MIRA, RS 20) are all checked")

# ---- The image's actual reader, allow-list and prop inputs must agree with the installer's offer.
READER, ALLOW = "/system/etc/lumen/lumen_gapps_addon.sh", "/system/etc/lumen/gapps_allow.txt"
# The PC install's separate add-on is exercised by release/ota/test/installer_play6_gapps.sh.
LEGACY_READER = "/system/etc/xgimi/lumen_gapps.sh"
READERS = {READER: "release/ota/image/lumen_gapps_addon.sh",
           LEGACY_READER: "devices/g0058/image/lumen_gapps.sh"}
MARKER = "ro.lumen.gms"


def marker(v, steps, names, work):
    """Replay the marker from the real, selected prop inputs, without mounting each base."""
    indir = work / "in"
    indir.mkdir(parents=True)
    for name, file in names.items():
        (indir / name).symlink_to(Path(G, file))
    sysd = work / "system"
    product = sysd / "product/etc/build.prop"
    ext = sysd / "system_ext/etc/build.prop"
    for f in (product, ext):
        f.parent.mkdir(parents=True, exist_ok=True)
        f.touch()
    ext.write_text("# GSI always disables adb authentication\nro.adb.secure=0\npersist.sys.usb.config=adb\n")
    sysv = v.expand("{sys}")
    values = {}
    for _, op, a in steps:
        if op in ("run", "run_root") and a[:2] == ["props.py", "apply"]:
            version = a[6]
            bid = "202612180000"
            subs = dict(x.split("=", 1) for x in a[8:])
            for k in ("MORE", "VENDOR"):
                if k in subs:
                    subs[k] = subs[k].replace(v.expand("{in}"), str(indir))
            more, vendor = props.more_edits(subs), props.vendor_rows(subs)
            edits = props.read_edits(indir / os.path.basename(a[2]), version, bid, subs)
            props.add_more(edits, more, version, bid, subs)
            edits["product"] += vendor
            edits["product"] += [("add", MARKER, ln.partition("=")[2]) for ln in
                                  props.read_model("/dev/null" if a[3] == "/dev/null" else indir / os.path.basename(a[3]))
                                  if props.keyof(ln) == MARKER]
            for section in edits:
                for action, key, val in edits[section]:
                    if key == MARKER:
                        values[section] = "" if action == "del" else val
        elif op in ("run", "run_root") and a[:2] == ["props.py", "write"]:
            args = [x.replace(v.expand("{in}"), str(indir)).replace(sysv, str(sysd)) for x in a[2:]]
            out = next((x for x in args if x.startswith("out=")), None)
            block = product
            if out:
                block = work / "props-added.txt"
                args[args.index(out)] = "out=" + str(block)
            subprocess.run([sys.executable, "-B", str(indir / "props.py"), "write", *args],
                           check=True, stdout=subprocess.DEVNULL)
            for ln in block.read_text().splitlines():
                if props.keyof(ln) == MARKER:
                    values["product"] = ln.partition("=")[2]
        elif op == "append" and a[1] == sysv + "/product/etc/build.prop" and a[0] in names:
            for ln in (indir / a[0]).read_text().splitlines():
                if props.keyof(ln) == MARKER:
                    values["product"] = ln.partition("=")[2]
    return values.get("product", values.get("system", ""))


def reader_files(v, steps):
    """Image paths -> staged names (the same file must be staged, placed and read)."""
    sysv = v.expand("{sys}")
    files = {}
    for _, op, a in steps:
        if op not in build.RC_PLACE:
            continue
        s, t = build.RC_PLACE[op]
        dest = a[t]
        if dest.startswith(sysv + "/"):
            dest = "/system" + dest[len(sysv):]
        elif dest.startswith("system/"):
            dest = "/" + dest
        if dest in (*READERS, ALLOW):
            files[dest] = a[s]
    return files


for src in READERS.values():
    text = Path(G, src).read_text()
    ok(re.search(r"^ *setprop %s " % re.escape(gmsprops.SIGNAL), text, re.M) is not None,
       "%s sets the shared signal %s" % (src, gmsprops.SIGNAL))
rows = []
for c in sorted(models):
    d = build.descriptor(G, c)
    names = {os.path.basename(f): f for f in build.stage_files(G, d)}
    observed = set()
    for version in d.list("samples"):
        for variant, args in build.variants(d):
            try:
                v, steps = build.plan_variant(d, version, args, G)
            except build.RecipeError:
                continue
            ident = "%s.%s.%s" % (c, variant, version)
            steps = build.plan_steps(G, names, v, steps)
            placed = reader_files(v, steps)
            for path, src in READERS.items():
                if path in placed:
                    observed.add(path)
                    ok(names.get(placed[path]) == src, "%s: %s is the shared reader" % (ident, path))
            # Image-only phases consume their stage variant, without placing the files again.
            if "image" in v.flags:
                continue
            standard = READER in placed
            if "gapps_addon.tsv" in names:
                ok(standard == ("ota" in v.flags), "%s: the shared add-on layer is OTA-only" % ident)
            allow = names.get(placed.get(ALLOW))
            gms = marker(v, steps, names, Path(W, ident))
            rows.append((ident, gms, "1" if standard else "0", str(Path(G, allow)) if allow else ""))
    staged = {names.get(os.path.basename(src)) for src in READERS.values()} - {None}
    ok(staged == {READERS[p] for p in observed}, "%s: every staged reader is used in an image" % c)
    rc = os.path.join(G, gmsprops.DATA, gmsprops.RC)
    ok(names.get(gmsprops.RC) == os.path.join(gmsprops.DATA, gmsprops.RC) and gmsprops.rc_problems(rc) == [],
       "%s: its rc applies the helper on %s" % (c, gmsprops.SIGNAL))

# Exercise Google.offer(), not a Python copy of its logic or a synthetic allow-list.
java = Path(W, "OfferFromImage.java")
java.write_text(r'''import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.file.Files;
import java.nio.file.Path;
import org.lumen.dsuinstall.Google;
import org.lumen.dsuinstall.GoogleKind;

public class OfferFromImage {
    public static void main(String[] args) throws Exception {
        try (BufferedReader in = new BufferedReader(new InputStreamReader(System.in))) {
            for (String line; (line = in.readLine()) != null;) {
                String[] row = line.split("\t", -1);
                boolean reader = row[2].equals("1");
                String allow = row[3].isEmpty() ? null : Files.readString(Path.of(row[3]));
                Google.Offer offer = Google.offer(row[1], "", allow, reader);
                GoogleKind want = reader ? GoogleKind.ADDON : GoogleKind.NONE;
                System.out.printf("%s\t%s\t%s%n", row[0], offer.kind == want, offer.kind + ": " + offer.why);
            }
        }
    }
}
''')
src = [Path(G, p) for p in ("apps/live-installer/src", "apps/core/lumen-snapshot/src",
                             "apps/core/lumen-download/src", "vendors/xgimi/modules/lumen-fwcopy/src")]
jdk = Path(os.environ["JAVA_HOME"], "bin") if os.environ.get("JAVA_HOME") else Path("")
subprocess.run([str(jdk / "javac"), "-d", W, "-sourcepath", os.pathsep.join(map(str, src)), str(java),
                str(src[0] / "org/lumen/dsuinstall/Google.java")], check=True)
run = subprocess.run([str(jdk / "java"), "-cp", W, "OfferFromImage"], text=True, check=True, capture_output=True,
                     input="".join("\t".join(row) + "\n" for row in rows))
results = [ln.split("\t", 2) for ln in run.stdout.splitlines()]
ok({row[0] for row in rows} == {row[0] for row in results} and len(rows) == len(results),
   "Google.offer checked %d image variants" % len(rows))
for ident, matches, detail in results:
    ok(matches == "true", "%s Google.offer: %s" % (ident, detail))
# The content check for the shared reader must bind the image's bytes to its staged source.
vx = build.recipe.read_steps(os.path.join(G, "devices/g0111/image/verify.tsv"))
ok(any(op == "add" and a[:1] == [READER.lstrip("/")] and a[-1:] == [os.path.basename(READERS[READER])]
       for _, _, op, a in vx), "the shared reader's image check uses the staged bytes")

# ---- one source: no recipe or check names the helper's files by hand, the content checks take expected()
for f in sorted(families):
    rows = [ln for ln in open(os.path.join(G, f)).read().split("\n") if ln and not ln.startswith("#")]
    ok(not any(gmsprops.LIB in ln or "gmsprops_arm" in ln or gmsprops.CONF in ln for ln in rows),
       "%s: no hand row of the helper's files (the step does it)" % f)
engine = open(os.path.join(G, "build-logic/image/verify.py")).read()
ok('self.module("gmsprops")' in engine and ".expected(self.v[\"in\"], g.abi_of(" in engine,
   "build-logic/image/verify.py: add-gmsprops takes the helper's files from gmsprops.expected()")
for f in ("devices/g0130/image/verify.tsv", "devices/g0111/image/verify.tsv", "vendors/xgimi/lines/rs20/image/verify.tsv"):
    src = open(os.path.join(G, f)).read()
    ok(re.search(r"^[^#\t]*\tadd-gmsprops$", src, re.M) is not None and gmsprops.LIB not in src and gmsprops.CONF not in src,
       "%s: the helper's files come from gmsprops.expected() (add-gmsprops)" % f)
vi = open(os.path.join(G, "vendors/xgimi/lines/rs30/image/verify.tsv")).read()
ok(re.search(r'^\*\tok-run\t[^\t]*\tpython3\t-I\t\{tree\}/tools/build/gmsprops\.py\tcheck\t\{out\}/in\t\{d_abi\}\t\{sys\}$', vi, re.M)
   is not None, "vendors/xgimi/lines/rs30/image/verify.tsv checks the helper of the image (gmsprops.py check IN ABI image)")
for c in ("g0130", "g0082"):
    conf = layered.effective(os.path.join(G, "devices", c, "build.conf"))
    ok(gmsprops.LIB not in conf.get("host_inputs", "") and "gmsprops" not in conf.get("overlays", ""),
       "%s: build.conf stages nothing of the helper itself (build.py does for every model)" % c)

# ---- staging: build.py stages the data, the pins and the build folder for every model
for c in sorted(models):
    d = build.descriptor(G, c)
    files = build.stage_files(G, d)
    ok(all(os.path.join(gmsprops.DATA, f) in files for f in (gmsprops.RC, gmsprops.CONF, gmsprops.PIN % "arm",
                                                             gmsprops.PIN % "arm64"))
       and "tools/build/gmsprops.py" in files and gmsprops.BUILT in [b for b, _ in build.built_inputs(G, d)],
       "%s: stages gmsprops.py, the rc, the data file, both pins and %s" % (c, gmsprops.BUILT))

# ---- the real builds, when built (sh lineage/gmsprops/build.sh build/gmsprops on a build host)
real = os.path.join(G, gmsprops.BUILT)
if os.path.isdir(real):
    ok(gmsprops.check_built(real, os.path.join(G, gmsprops.DATA)) == [], "build/gmsprops: both builds are the pins")
    ok(subprocess.run([sys.executable, "-B", os.path.join(G, "tools/build/gmsprops.py"), "built"]).returncode == 0,
       "gmsprops.py built: green")
else:
    print("skip the real builds (not built: sh lineage/gmsprops/build.sh build/gmsprops on a build host)")
# ---- build.py check with an opt-out, on a tree of links where only the RS30 line's recipe and descriptor are copies
cp = os.path.join(W, "optout")


def linked(rel, real):
    """cp/REL: links to every entry of G/REL, copies of the REAL ones, link trees (this function) of the others named"""
    os.makedirs(os.path.join(cp, rel))
    for n in os.listdir(os.path.join(G, rel)):
        r = os.path.join(rel, n)
        if r in real:
            shutil.copytree(os.path.join(G, r), os.path.join(cp, r))
        elif any(x.startswith(r + "/") for x in real):
            linked(r, real)
        elif n != ".git":
            os.symlink(os.path.join(G, r), os.path.join(cp, r))


linked("", {"devices/g0155", "vendors/xgimi/lines/rs30"})
steps_p, conf_p = os.path.join(cp, "devices/g0155/image/steps.tsv"), os.path.join(cp, "vendors/xgimi/lines/rs30/rs30.build.conf")
steps0, conf0 = open(steps_p).read(), open(layered.unfold(conf_p)).read()   # the family descriptor as its own file


def rs30_check(steps, conf):
    open(steps_p, "w").write(steps)
    open(conf_p, "w").write(conf)
    r = subprocess.run([sys.executable, "-B", os.path.join(cp, "tools/build/build.py"), "check", "g0155"],
                       capture_output=True, text=True, cwd=cp)
    return r.returncode, r.stdout + r.stderr


nostep = "".join(ln for ln in steps0.splitlines(True) if "\tgmsprops\t" not in ln and "gmsprops.py\tcheck" not in ln)
reason = "gmsprops_off=no Google services way on this line yet\n"
rc, out = rs30_check(steps0, conf0)
ok(rc == 0, "build.py check g0155 on the copy: green as in the tree")
rc, out = rs30_check(nostep, conf0)
ok(rc != 0 and "no variant places the Google sign-in helper" in out, "build.py check: a line without the step and no reason is refused")
rc, out = rs30_check(nostep, conf0 + reason)
ok(rc == 0, "build.py check: a line without the step and with a written reason passes%s" % ("" if rc == 0 else ": " + out[-300:]))
rc, out = rs30_check(nostep, conf0 + "gmsprops_off=not needed\n")
ok(rc != 0 and "a written reason" in out, "build.py check: a reason of two words is refused")
rc, out = rs30_check(steps0, conf0 + reason)
ok(rc != 0 and "but a variant places it" in out, "build.py check: an opt-out next to the step is refused")
print("gmsprops_image_test: %s" % ("all green" if not bad else "%d failed" % bad))
sys.exit(1 if bad else 0)
PY
