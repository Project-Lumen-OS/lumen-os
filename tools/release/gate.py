#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""gate.py: the one release gate of every model ("One gate"). The same rule for
each model of the registry: what its image is built from is recorded, and any change of it is named per model.

  gate.py [--root GSI] check  [--model C ...] [--apk]   compare with the records, exit 1 on any change or no record
  gate.py [--root GSI] record [--model C ...] [--apk]   write the records (devices/_baseline/gate/<codename>.tsv)
  gate.py [--root GSI] show   --model C                 the record lines the tree gives now
  gate.py [--root GSI] pins   [--model C ...] [--full] [--record]
                                                        the pin rebuild check of each model in pins.tsv (Mac)
  gate.py [--root GSI] pending [--model C ...]          the release guard: exit 1 while a model's pin folder has
                                                        pending rows (pin inputs landed after its pin record)

What a record holds (one file per model, the same lines for every model):
  tools   sha256 of the shared build inputs (the APK step: apps/build_apk.sh and build-logic ApkBuilder.kt, apps/sdk,
          tools/devices, tools/build)
  image   sha256 of the image inputs: every file the image descriptor names (devices/<c>/build.conf effective, through
          tools/devices/layered.py: props, overlays, tools, steps, base pin) and what tools/build/build.py files stages
  app     APP, the sha256 of its assembled tree (tools/devices/assemble_app.py --list: every source, resource and data
          file of the APK) and, with --apk, the sha256 of the APK apps/build_apk.sh builds from it (on the build host)
  input   PATH, the sha256 of an image input the tree does not track (boot animation, stock analysis tables): a checkout
          with another copy is named by path
  pin     APP, the sha256 of a prebuilt APK the image ships (devices/_baseline/gate/pins.tsv names the model's pin
          folder, the record of its pin check and its input spec)
  patch   FIX, RULE, RESULT: a fix of tools/base_patch the image carries (patch_lines): each patches.tsv row (every
          image signs its base APKs through it), the services.jar fix of the model's base (build.conf framework=) and
          'tool', the code that builds and swaps them. A check names the fix whose rule or pinned result moved.
The pin check (pins; part of every record unless --no-pins): every pinned APK of a model with pins rebuilds byte for
byte from its sources, or, with a row in the pin folder's next.tsv, HEAD builds the accepted next-release sha256 and
the pin rebuilds from its pin commit; any change of an input the model's pin_inputs.tsv names since the recorded green
run is judged by its rule rows (rebuild, or red when no rebuild can prove it). Log: build/gate/pins_<model>.log.
A shared change shows as a changed app line in every model it reaches, never as one model's special case: the
re-record after a proven refactor is one 'gate.py record' for every model, its diff the list of what changed where.
Exit 0 green, 1 red, 2 usage.
"""
import argparse
import datetime
import glob
import hashlib
import os
import re
import subprocess
import sys
import tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
REC = "devices/_baseline/gate"
TOOLS = ("apps/build_apk.sh", "build-logic/src/main/kotlin/org/lumen/gradle/ApkBuilder.kt", "apps/sdk", "tools/devices",
         "tools/build", "apps/check_hal_callers.py")
SKIP_DIRS = {"__pycache__", "test", ".DS_Store"}
BP = "tools/base_patch"   # fixes in the code of base APKs and of services.jar (patch_lines)
BP_TABLES = ("patches.tsv", "framework.tsv")
ALIASES = "apps/app_aliases.tsv"   # old APK name -> name now (tools/kt/kt rename apply writes it)


def sha_file(p):
    h = hashlib.sha256()
    with open(p, "rb") as f:
        for b in iter(lambda: f.read(1 << 20), b""):
            h.update(b)
    return h.hexdigest()


def files_under(root, rel):
    p = os.path.join(root, rel)
    if os.path.isfile(p):
        return [rel]
    out = []
    for d, ds, fs in os.walk(p):
        ds[:] = sorted(x for x in ds if x not in SKIP_DIRS)
        out += [os.path.relpath(os.path.join(d, f), root) for f in fs if not f.endswith(".pyc") and f != ".DS_Store"]
    return sorted(out)


def digest(root, paths):
    h = hashlib.sha256()
    for r in sorted(set(paths)):
        p = os.path.join(root, r)
        h.update(("%s  %s\n" % (sha_file(p) if os.path.isfile(p) else "missing", r)).encode())
    return h.hexdigest()


def devices(root):
    sys.path.insert(0, os.path.join(root, "tools", "devices"))
    import devices as d  # noqa: E402
    import layered  # noqa: E402
    import assemble_app  # noqa: E402
    return d, layered, assemble_app


def models(root):
    out = subprocess.run([sys.executable, "-B", os.path.join(root, "tools/devices/devices.py"), "--root", root, "list",
                          "--images"], capture_output=True, text=True).stdout
    return [ln.split()[0] for ln in out.splitlines() if ln.strip()]


def image_inputs(root, c):
    _, layered, _ = devices(root)
    conf = os.path.join(root, "devices", c, "build.conf")
    paths = set(os.path.relpath(os.path.join(root, f), root) for f in layered_files(root, conf))
    for k, v in layered.effective(conf).items():
        for w in v.replace(",", " ").split():
            w = w.split("=", 1)[-1]
            if "/" in w and not w.startswith(("/", "~", "{")) and os.path.isfile(os.path.join(root, w)):
                paths.add(w)
    # --no-built: the built= inputs are build outputs with their own sha pin in the descriptor (the Wi-Fi capex)
    out = subprocess.run([sys.executable, "-B", os.path.join(root, "tools/build/build.py"), "files", "--no-built", c],
                         cwd=root, capture_output=True, text=True).stdout
    paths |= {ln.strip() for ln in out.splitlines() if ln.strip() and os.path.isfile(os.path.join(root, ln.strip()))}
    return sorted(paths)


def layered_files(root, conf):
    out = subprocess.run([sys.executable, "-B", os.path.join(root, "tools/devices/layered.py"), "--sources", conf],
                         cwd=root, capture_output=True, text=True).stdout
    return [ln.strip() for ln in out.splitlines() if ln.strip()]


def apps_of(root, c):
    _, layered, asm = devices(root)
    conf = os.path.join(root, "devices", c, "build.conf")
    names = layered.effective(conf).get("apps", "").split()
    return [(n, asm.find_recipe(root, c, n)) for n in names]


def tree(root, c, app, recipe, work):
    os.makedirs(work, exist_ok=True)
    out = os.path.join(work, c + "." + app)
    lst = out + ".list"
    r = subprocess.run([sys.executable, "-B", os.path.join(root, "tools/devices/assemble_app.py"), "--root", root,
                        "--device", c, "--app", app, "--out", out, "--list", lst, "--quiet"], cwd=root,
                       capture_output=True, text=True)
    if r.returncode != 0:
        return None, out, (r.stdout + r.stderr).strip().splitlines()[-1:]
    return hashlib.sha256(open(lst, "rb").read()).hexdigest(), out, None


def apk(root, tree_dir, work, name):
    out = os.path.join(work, name + ".apk")
    env = dict(os.environ, BUILD_DIR=os.path.join(work, "b_" + name))
    r = subprocess.run(["sh", os.path.join(root, "apps/build_apk.sh"), tree_dir, out], cwd=root, env=env,
                       capture_output=True, text=True)
    return sha_file(out) if r.returncode == 0 and os.path.isfile(out) else "BUILD_FAIL"


def read_pins(root, c):
    p = os.path.join(root, REC, "pins.tsv")
    return [w for w in (ln.rstrip("\n").split("\t") for ln in open(p, encoding="utf-8") if not ln.startswith("#"))
            if len(w) >= 3 and w[0] == c] if os.path.isfile(p) else []


def pins(root, c):
    """[("pin", APP, sha256)] from the PINS.sha256 of the model's pin folder (pins.tsv), and problems: a pinned APK
    present in the checkout whose bytes differ from its row (the pins are ignored files, a checkout may lack them)."""
    rows, out, errs = [], {}, []
    p = os.path.join(root, REC, "pins.tsv")
    if os.path.isfile(p):
        for ln in open(p, encoding="utf-8"):
            w = ln.rstrip("\n").split("\t")
            if len(w) >= 3 and not ln.startswith("#") and w[0] == c:
                rows.append(w)
    for folder in (w[1] for w in rows):
        lst = os.path.join(root, folder, "PINS.sha256")
        for ln in (open(lst, encoding="utf-8") if os.path.isfile(lst) else []):
            w = ln.split()
            if len(w) == 2 and not ln.startswith("#") and w[1].endswith(".apk"):
                out[w[1][:-4]] = w[0]
        for name, want in out.items():
            a = os.path.join(root, folder, name + ".apk")
            if os.path.isfile(a) and sha_file(a) != want:
                errs.append("%s pin %s: %s is %s, PINS.sha256 says %s" % (c, name, os.path.relpath(a, root),
                                                                          sha_file(a)[:12], want[:12]))
    return [("pin", n, out[n]) for n in sorted(out)], errs


def base_patch(root):
    """tools/base_patch of root: base_patch.py (the fixes of base APKs, patches.tsv) and services.py (the services.jar
    fix of each Lumen base, framework.tsv)"""
    import importlib.util
    d = os.path.join(root, BP)
    if d not in sys.path:
        sys.path.insert(0, d)
    import base_patch as bp  # noqa: E402
    spec = importlib.util.spec_from_file_location("base_patch_services", os.path.join(d, "services.py"))
    sv = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(sv)
    return bp, sv


def text_sha(rows, files_digest):
    return hashlib.sha256(("".join("\t".join(r) + "\n" for r in rows) + files_digest).encode()).hexdigest()


def patch_lines(root, c):
    """[("patch", FIX, RULE, RESULT)] of what the model's image takes from tools/base_patch, and errors.
    A base APK fix (patches.tsv row; every image signs its base APKs through base_patch.patched_apk): RULE = its row and
    its source folder <id>/, RESULT = its pinned classes.dex. The services.jar fix of the model's base (build.conf
    framework=): RULE = the base's framework.tsv rows, services_hdmi/, the services* tools and the LineageOS patches it is
    written from, RESULT = the patched pins of its files. 'tool': the other files that build and swap every fix.
    Errors: a built result in this checkout (build/base_patch/...) whose bytes differ from its pin."""
    bp, sv = base_patch(root)
    _, layered, _ = devices(root)
    lineage = os.path.relpath(sv.PATCH_DIR, bp.G)
    tracked = set(subprocess.run(["git", "ls-files", "--", BP, lineage], cwd=root, capture_output=True,
                                 text=True).stdout.split("\n"))

    def src(*rels):   # tracked sources only (an untracked checkout: every file), no notes
        return [f for r in rels for f in files_under(root, r) if (f in tracked or not tracked - {""}) and
                not f.endswith(".md")]
    top = [f for f in src(BP) if os.path.dirname(f) == BP]
    svc = [f for f in top if os.path.basename(f).startswith("services")]
    tables = [os.path.join(BP, t) for t in BP_TABLES]
    out = [("patch", "tool", digest(root, [f for f in top if f not in svc + tables]), "-")]
    errs = []
    for r in bp.rows():
        row = [r[k] for k in ("path", "id", "cls", "base", "out")]
        p = bp.dex_file(r)
        fix = r["id"] if p == os.path.join(bp.DEX_DIR, r["id"], bp.DEX) else "%s@%s" % (r["id"], r["base"][:16])
        out.append(("patch", fix, text_sha([row], digest(root, src(os.path.join(BP, r["id"])))), r["out"]))
        if os.path.isfile(p) and sha_file(p) != r["out"]:
            errs.append("%s base_patch %s: %s is %s, patches.tsv pins %s" % (c, r["id"], os.path.relpath(p, root),
                                                                           sha_file(p)[:12], r["out"][:12]))
    base = layered.effective(os.path.join(root, "devices", c, "build.conf")).get("framework")
    if base:
        rows = [r for r in bp.table(BP_TABLES[1]) if r[1:2] == [base]]
        files = [r for r in rows if r[0] == "file"]
        rule = text_sha(rows, digest(root, svc + src(os.path.join(BP, sv.FIX), lineage)))
        out.append(("patch", "%s:%s" % (sv.FIX, base), rule, text_sha([(r[2], r[4]) for r in files], "")))
        for r in files:
            p = os.path.join(sv.OUT_DIR, base, r[2])
            if os.path.isfile(p) and sha_file(p) != r[4]:
                errs.append("%s base_patch %s:%s: %s is %s, framework.tsv pins %s" % (
                    c, sv.FIX, base, os.path.relpath(p, root), sha_file(p)[:12], r[4][:12]))
    return out, errs


def lines_now(root, c, with_apk, work):
    _, layered, _ = devices(root)
    tracked = set(subprocess.run(["git", "ls-files", "--"] + list(TOOLS), cwd=root, capture_output=True,
                                 text=True).stdout.split("\n"))
    # tracked files only: a build host generates files there (apps/sdk system modules of its JDK)
    tools = [f for t in TOOLS for f in files_under(root, t) if f in tracked or not tracked - {""}]
    # tools/base_patch (framework.tsv) is in the patch lines, per fix and per base, not in the image line of every model
    img = [f for f in image_inputs(root, c) if not f.startswith(BP + "/")]
    tracked_img = set(subprocess.run(["git", "ls-files", "--"] + img, cwd=root, capture_output=True,
                                     text=True).stdout.split("\n"))
    out = [("tools", digest(root, tools)), ("image", digest(root, [f for f in img if f in tracked_img]))]
    # inputs the tree does not track (the boot animation, pins, stock analysis tables): one line each, so a check names
    # the file a checkout has differently
    out += [("input", f, sha_file(os.path.join(root, f))) for f in img if f not in tracked_img]
    errs = []
    for app, recipe in apps_of(root, c):
        if not recipe:
            d = os.path.join(root, devices(root)[2].app_dir(root, app))
            src = [f for f in files_under(root, os.path.relpath(d, root))] if os.path.isdir(d) else []
            out.append(("app", app, digest(root, src) if src else "none", "-"))
            continue
        t, tdir, err = tree(root, c, app, recipe, work)
        if err:
            errs.append("%s %s: %s" % (c, app, err[0] if err else "assembly failed"))
            out.append(("app", app, "ASM_FAIL", "-"))
            continue
        out.append(("app", app, t, apk(root, tdir, work, c + "." + app) if with_apk else "-"))
    pl, perr = pins(root, c)
    bl, berr = patch_lines(root, c)
    return out + pl + bl, errs + perr + berr


def read_record(root, c):
    p = os.path.join(root, REC, c + ".tsv")
    if not os.path.isfile(p):
        return None
    return [tuple(ln.rstrip("\n").split("\t")) for ln in open(p, encoding="utf-8") if ln.strip() and
            not ln.startswith("#")]


def key(line):
    return line[:2] if line[0] in ("app", "pin", "input", "patch") else line[:1]


def compare(rec, now, with_apk):
    r = {key(x): x for x in rec}
    n = {key(x): x for x in now}
    diffs = []
    for k in sorted(set(r) | set(n)):
        a, b = r.get(k), n.get(k)
        if a is None or b is None:
            diffs.append("%s %s" % ("new" if a is None else "gone", "base_patch " + k[1] if k[0] == "patch" else
                                    " ".join(k)))
            continue
        if k[0] == "patch":
            if a[2:] != b[2:]:
                diffs.append(patch_diff(k[1], a, b))
            continue
        if k[0] == "app":
            if a[2] != b[2]:
                diffs.append("app %s: tree %s -> %s" % (k[1], a[2][:12], b[2][:12]))
            elif with_apk and a[3] != "-" and a[3] != b[3]:
                diffs.append("app %s: same tree, APK %s -> %s (a build input outside the tree)" % (k[1], a[3][:12],
                                                                                                b[3][:12]))
        elif a[-1] != b[-1]:
            diffs.append("%s: %s -> %s" % (" ".join(k), a[-1][:12], b[-1][:12]))
    return diffs


def patch_diff(fix, a, b):
    """what moved in a base_patch fix: its pinned result, or its rule with the same result"""
    prove = "(prove it: tools/base_patch/test/run.sh, mutate.py, then gate.py record)"
    if fix == "tool":
        return "the base_patch tool (base_patch.py, DexSwap, JarLink, tools.tsv): %s -> %s, every fix it builds %s" % (
            a[2][:12], b[2][:12], prove)
    if a[3] != b[3]:
        return "base_patch %s: result %s -> %s, rule %s -> %s %s" % (fix, a[3][:12], b[3][:12], a[2][:12], b[2][:12],
                                                                    prove)
    return "base_patch %s: rule %s -> %s, same result pin %s" % (fix, a[2][:12], b[2][:12], prove)


def head(root):
    return subprocess.run(["git", "rev-parse", "--short", "HEAD"], cwd=root, capture_output=True,
                          text=True).stdout.strip()


# ------------------------------------------------------------------ pins: the pin rebuild check of a model with pins
# pins.tsv row: model, pin folder, record (sha256 of every input of the last green run), input spec (the model's
# pin_inputs.tsv: what is hashed and how a change is judged). Every pinned APK must rebuild byte for byte from its
# sources, or (pin folder next.tsv: app, pin commit, accepted sha256) HEAD builds the accepted next-release sha256 AND
# the pin rebuilds from its pin commit. Nothing expected is written in the code: pins (PINS.sha256), versions (aapt2
# dump badging of each pin) and the inputs are read at run time; builds run in a scratch dir (BUILD_DIR set).

def pin_spec(root, path):
    s = {"apps": [], "tree": [], "file": [], "drop": [], "rule": [], "tmdb": [], "gone": [], "native": [],
         "check": []}
    for ln in open(os.path.join(root, path), encoding="utf-8"):
        if ln.startswith("#") or not ln.strip():
            continue
        w = ln.rstrip("\n").split("\t")
        s[w[0]].append(w[1:] if len(w) > 2 else w[1])
    return s


def pin_inputs(root, spec):
    import re
    out = set()
    dirs = sorted(d.rstrip("/") for g in spec["apps"] for d in glob.glob(os.path.join(root, g) + "/")
                  if os.path.isdir(d))
    dirs = [os.path.relpath(d, root) for d in dirs]
    p = os.path.join(root, "apps/app_dirs.tsv")
    for ln in (open(p, encoding="utf-8") if os.path.isfile(p) else []):
        w = ln.rstrip("\n").split("\t")
        if not ln.startswith("#") and len(w) > 1 and w[1].startswith("apps/"):
            dirs.append(w[1].rstrip("/"))
    for a in dirs:
        if os.path.isfile(os.path.join(root, a, "AndroidManifest.xml")):
            out.add(a + "/AndroidManifest.xml")
        for s in ("src", "res", "assets", "lib", "stub", "jni"):
            if os.path.isdir(os.path.join(root, a, s)):
                out |= set(walk_files(root, a + "/" + s))
    for t in spec["tree"]:
        out |= set(walk_files(root, t))
    out |= set(spec["file"])
    rx = [re.compile(r) for r in spec["drop"]]
    return sorted((f for f in out if not any(r.search(f) for r in rx)), key=lambda f: f.encode())


def walk_files(root, rel):   # find REL -type f (a file: itself, a missing path: nothing), no symlinked dirs
    p = os.path.join(root, rel)
    if os.path.isfile(p) and not os.path.isdir(p):
        return [rel]
    out = []
    for d, ds, fs in os.walk(p):
        out += [os.path.relpath(os.path.join(d, f), root) for f in fs if os.path.isfile(os.path.join(d, f))
                and not os.path.islink(os.path.join(d, f))]
    return out


def pin_hash(root, files):
    rows = {}
    for f in files:
        p = os.path.join(root, f)
        rows[f] = sha_file(p) if os.path.isfile(p) else "missing"
    return rows


def pin_rows_text(rows):
    return "".join("%s  %s\n" % (rows[f], f) for f in sorted(rows, key=lambda f: f.encode()))


def as_apk(root, p):   # a path of a renamed folder (apps/app_dirs.tsv) as the same path under apps/<APK name>
    t = os.path.join(root, "apps/app_dirs.tsv")
    rows = [ln.rstrip("\n").split("\t") for ln in (open(t, encoding="utf-8") if os.path.isfile(t) else [])
            if not ln.startswith("#")]
    for pre in ("apps/overlays/", "apps/"):
        if p.startswith(pre) and "/" in p[len(pre):]:
            d, rest = p[len(pre):].split("/", 1)
            n = next((w[0] for w in rows if len(w) > 1 and w[1] == pre + d), None)
            if n:
                return "apps/%s/%s" % (n, rest)
            if pre == "apps/overlays/":
                continue
            break
    return p


def judge_path(root, spec, p):
    """(what, app) of a changed pin input P: the WHAT of the first rule row of the input spec whose GLOB matches P (a
    renamed app folder read as apps/<APK name>; no row: image) and the folder under apps/ P is in ('' outside apps/)"""
    import fnmatch
    q = as_apk(root, p)
    what = next((r[1] for r in spec["rule"] if fnmatch.fnmatchcase(q, r[0])), "image")
    return what, q[len("apps/"):].split("/", 1)[0] if q.startswith("apps/") else ""


# The pin folder's pending.tsv: pin inputs that landed on main after the recorded green run, one row per landing and
# app (APP or * for every pinned app, the landed commit, main's commit before the landing, what changed). The land job
# writes the rows (tools/kt/kt pins-pending mark, tools/ci/land.sh), so a branch no longer carries a Mac-made pin
# record; the next 'gate.py record' on the Mac records them all (each moved next.tsv row proven against the build of
# the oldest row's commit) and empties the file; until then 'pins' is red and 'pending' refuses a release
#. A pin file names commits, never a branch: next.tsv is published, and a branch name is a word of
# the private work.
PENDING = "pending.tsv"
COMMIT = re.compile(r"[0-9a-f]{7,40}")


def landed_of(rows):
    """the landings of pending ROWS for a next.tsv reason, in their order: the landed commit (12 characters), or for
    a row an older mark wrote with a branch name, the landing after its base commit (never the name)"""
    out = []
    for w in rows:
        c = w[1] if len(w) > 1 else ""
        r = c[:12] if COMMIT.fullmatch(c) else "the landing after %s" % (w[2][:9] if len(w) > 2 else "an older main")
        if r not in out:
            out.append(r)
    return out


def pending_rows(root, folder):
    p = os.path.join(root, folder, PENDING)
    return [w for w in (ln.rstrip("\n").split("\t") for ln in (open(p, encoding="utf-8") if os.path.isfile(p) else []))
            if w[0].strip() and not w[0].startswith("#")]


def zip_diff(a, b):
    """the zip entries whose bytes differ between the APKs A and B, or that only one of them has (B's order first)"""
    import zipfile
    with zipfile.ZipFile(a) as za, zipfile.ZipFile(b) as zb:
        x = {i.filename: (i.CRC, i.file_size) for i in za.infolist()}
        y = {i.filename: (i.CRC, i.file_size) for i in zb.infolist()}
    return [n for n in y if x.get(n) != y[n]] + [n for n in x if n not in y]


def alias_rows(tree):
    """[(old APK name, name now)] of apps/app_aliases.tsv in TREE (kt rename apply fills it; no row before that)"""
    p = os.path.join(tree, ALIASES)
    rows = []
    for ln in (open(p, encoding="utf-8") if os.path.isfile(p) else []):
        w = ln.rstrip("\n").split("\t")
        if not ln.startswith("#") and len(w) > 1:
            rows.append((w[0], w[1]))
    return rows


class PinRun:
    def __init__(self, root, c, folder, record, spec_path, full, do_record, rerecord=False):
        self.root, self.c, self.folder, self.record, self.rerecord = root, c, folder, record, rerecord
        self.spec = pin_spec(root, spec_path)
        self.full, self.do_record, self.red = full, do_record, 0
        os.makedirs(os.path.join(root, "build/gate"), exist_ok=True)
        self.log = open(os.path.join(root, "build/gate", "pins_%s.log" % c), "w")

    def say(self, s):
        print(s)
        self.log.write(s + "\n")
        self.log.flush()

    def bad(self, s):
        self.red = 1
        self.say("RED: " + s)

    def sh(self, cmd, cwd=None, env=None):
        return subprocess.run(cmd, shell=isinstance(cmd, str), cwd=cwd or self.root, env=env, capture_output=True,
                              text=True)

    def pinned(self):
        return sorted((f[:-4] for f in os.listdir(os.path.join(self.root, self.folder)) if f.endswith(".apk")),
                      key=lambda n: n.encode())

    def pin_of(self, n):
        p = os.path.join(self.root, self.folder, "PINS.sha256")
        got = ""
        for ln in (open(p, encoding="utf-8") if os.path.isfile(p) else []):
            w = ln.split()
            if not ln.startswith("#") and len(w) == 2 and w[1] == n + ".apk":
                got = w[0]
        return got

    def next_of(self, n, col):
        p = os.path.join(self.root, self.folder, "next.tsv")
        got = ""
        for ln in (open(p, encoding="utf-8") if os.path.isfile(p) else []):
            w = ln.rstrip("\n").split("\t")
            if not ln.startswith("#") and w[0] == n and len(w) > col - 1:
                got = w[col - 1]
        return got

    def judge(self, changed, apks):
        rebuild, every = [], False
        for st, p in changed:
            what, first = judge_path(self.root, self.spec, p)
            if what == "shared":
                self.say("  %s %s  (shared build input: every pinned APK is rebuilt)" % (st, p))
                every = True
            elif what == "pin-apk":
                n = os.path.basename(p)[:-4]
                if st == "D":
                    self.say("  %s %s" % (st, p))
                    self.bad("pinned APK %s.apk removed" % n)
                else:
                    self.say("  %s %s  (rebuild %s, for the report)" % (st, p, n))
                    rebuild.append(n)
                    self.bad("pin changed since the recorded green run: %s (the owner confirms the new pin, then "
                             "re-record)" % p)
            elif what == "pin-list":
                self.say("  %s %s  (pin list: every pinned APK is rebuilt, for the report)" % (st, p))
                every = True
                self.bad("pin list changed since the recorded green run: %s (the owner confirms it, then re-record)"
                         % p)
            elif what == "build":
                self.say("  %s %s  (build input of the assembled apps: every pinned APK is rebuilt)" % (st, p))
                every = True
            elif what == "jni":
                if first in apks:
                    self.say("  %s %s" % (st, p))
                    self.bad("native source of %s changed, no rebuild can prove it (build_apk.sh never compiles "
                             "jni/): %s" % (first, p))
                else:
                    self.say("  %s %s  (not a pinned APK, not in the image)" % (st, p))
            elif what == "app":
                if first in apks:
                    self.say("  %s %s  (rebuild %s)" % (st, p, first))
                    rebuild.append(first)
                else:
                    self.say("  %s %s  (not a pinned APK, not in the image)" % (st, p))
            else:
                self.say("  %s %s" % (st, p))
                self.bad("image input changed, no rebuild can prove it: %s" % p)
        return list(dict.fromkeys(rebuild)), every

    def src_of(self, tree, n, out):
        """the source dir build_apk.sh builds for app n of tree: its recipe assembled into out (with the tree's own
        assemble_app.py: an old pin commit has its own), or apps/<name> itself when it has no recipe there"""
        code = ('import sys, os; sys.path.insert(0, "tools/devices")\nimport assemble_app as a\n'
                'c = sys.argv[2] if os.path.isdir("devices/" + sys.argv[2]) else sys.argv[3]\n'
                'r = a.find_recipe(".", c, sys.argv[1])\n'
                'fam = r and ("/devices/_family/" in "/" + os.path.relpath(r, ".") or '
                'os.path.relpath(r, ".").startswith("vendors/"))\n'
                'print(("--device %s --app %s" % (c, sys.argv[1])) if fam else r) if r and '
                'a.parse(".", r, c if fam else None)["identical"] != "allow" else print("")')
        if not os.path.isfile(os.path.join(tree, "tools/devices/assemble_app.py")):
            return None
        for name in self.names_at(tree, n):
            r = self.sh([sys.executable, "-B", "-c", code, name, self.c, self.old_dir()], cwd=tree)
            if r.returncode:
                return None
            r = r.stdout.strip()
            if r:
                break
        if not r:
            d = self.app_dir(tree, n)
            return os.path.join(tree, d) if d else None
        a = self.sh([sys.executable, "-B", "tools/devices/assemble_app.py"] + r.split() + ["--out", out, "--quiet"],
                    cwd=tree)
        open(out + ".log", "w").write(a.stdout + a.stderr)
        return out if a.returncode == 0 else None

    def old_names(self, n):   # the APK's names before the rename by function (apps/app_aliases.tsv, kt rename apply)
        return [o for o, now in alias_rows(self.root) if now == n]

    def names_at(self, tree, n):
        """the names app N has in TREE, in the order its recipe (src_of) and folder (app_dir) are looked up: first each
        old name whose rename TREE does not have yet (its apps/app_aliases.tsv lacks that row: a tree from before the
        rename, or from between two renames), then N. A list in the tree is not enough: main 47fb2c4e8 had the rename
        by function's rows but knew the projector app only as LumenProjector (made the five one LumenProjector),
        and the new word was already the folder of the core there (apps/LumenProjector: no manifest, nothing built)"""
        have = set(alias_rows(tree))
        return [o for o in self.old_names(n) if (o, n) not in have] + [n]

    def app_dir(self, tree, n):
        """the folder of app N in TREE (assemble_app.py --app-dir) under its names there (names_at); '' when it has a
        folder under none of them"""
        for name in self.names_at(tree, n):
            d = self.sh([sys.executable, "-B", os.path.join(self.root, "tools/devices/assemble_app.py"), "--root", tree,
                         "--app-dir", name]).stdout.strip()
            if d and os.path.isdir(os.path.join(tree, d)):
                return d
        return ""

    def old_dir(self):   # the model's folder name before the model-code rename (devices/ALIASES.tsv)
        p = os.path.join(self.root, "devices/ALIASES.tsv")
        for ln in (open(p, encoding="utf-8") if os.path.isfile(p) else []):
            w = ln.rstrip("\n").split("\t")
            if not ln.startswith("#") and len(w) > 1 and w[1] == self.c:
                return w[0]
        return self.c

    def build(self, tree, src, out, vc, vn, key, bdir):
        # under umask 022: a pin commit's own APK step (before build-logic ApkBuilder fixEntry) stored classes.dex with
        # the mode the umask left, and the Mac's 022 built every accepted pin; a build host's 002 gave 0664 and other
        # bytes, so an old commit rebuilds its pin on a host only under the Mac's umask (HEAD's step fixes the mode)
        env = dict(os.environ, BUILD_DIR=bdir, VERSION_CODE=vc, VERSION_NAME=vn, TMDB_KEY_FILE=key)
        old = os.umask(0o022)
        try:
            r = self.sh(["sh", "apps/build_apk.sh", src, out], cwd=tree, env=env)
        finally:
            os.umask(old)
        open(out + ".log", "w").write(r.stdout + r.stderr)
        return r.returncode == 0 and os.path.isfile(out)

    def at_commit(self, n, cm, vc, vn, key, main=False):
        """the sha256 of app N built at commit CM, '' when it does not build. A native app (input spec 'native') takes
        the pin's own lib/ (rebuilding the pin), or with MAIN the libs main's build at CM took (put_libs)"""
        d = os.path.join(self.w, "at_" + cm)
        if not os.path.isdir(d):
            # a commit's app recipe reads more of its tree than the model's folder (devices/_image, devices/_menu,
            # platform, tools), and its APK step lives in its build-logic since the Kotlin port (apps/build_apk.sh runs
            # ./gradlew :build-logic:apkBuilder of that tree): every model folder, the shared data and the Gradle build
            dv = [f for f in ("devices", "vendors", "platform", "support", "tools", "build-logic", "gradle", "gradlew",
                              "settings.gradle.kts", "build.gradle.kts", "gradle.properties")
                  if self.sh(["git", "cat-file", "-e", "%s:%s" % (cm, f)]).returncode == 0]
            os.makedirs(d)
            if self.sh("git archive %s apps %s | tar -x -C '%s'" % (cm, " ".join(dv), d)).returncode:
                return ""
        if n in self.spec["native"]:
            # the app's folder at CM under its names there (names_at): a lookup by the name now gave no folder before
            # the rename, the libs went nowhere and main's AirPlay built without lib/ (drain after an earlier change)
            ad = self.app_dir(d, n)
            if not ad:
                self.bad("%s: no folder of the app in the tree of %s under its names (%s): its native libs have nowhere "
                         "to go" % (n, cm[:9], ", ".join(self.names_at(d, n))))
                return ""
            if not self.put_libs(d, ad, n, cm, main):
                return ""
        src = self.src_of(d, n, os.path.join(self.w, "at_tree_" + n))
        out = os.path.join(self.w, n + ".at.apk")
        if not src or not self.build(d, src, out, vc, vn, key, os.path.join(self.w, "at_" + n)):
            return ""
        return sha_file(out)

    def put_libs(self, d, ad, n, cm, main):
        """the native libs of app N into its folder AD of the tree D of commit CM: the pin's own lib/ (rebuilding the
        pin), or with MAIN the libs the pin record of CM names (main's build at CM took them: the library moves on main
        between releases, so the pin's lib/ is not main's), each by its sha256 from the pin, the checkout or a sibling
        worktree. False when they cannot be put there (red with MAIN)"""
        import shutil
        import zipfile
        shutil.rmtree(os.path.join(d, ad, "lib"), ignore_errors=True)
        pin = os.path.join(self.root, self.folder, n + ".apk")
        if not main:
            return not os.path.isfile(pin) or \
                self.sh(["unzip", "-q", "-o", pin, "lib/*"], cwd=os.path.join(d, ad)).returncode == 0
        rows = {}
        for ln in self.sh(["git", "show", "%s:%s" % (cm, self.record)]).stdout.splitlines():
            if "  " in ln and not ln.startswith("#") and ln.split("  ", 1)[1].startswith(ad + "/lib/"):
                rows[ln.split("  ", 1)[1]] = ln.split("  ", 1)[0]
        if not rows:
            self.bad("%s: the pin record of %s (%s) names no native library under %s/lib/: main's build there is not "
                     "known" % (n, cm[:9], self.record, ad))
            return False
        have = {}
        if os.path.isfile(pin):
            with zipfile.ZipFile(pin) as z:
                for e in z.infolist():
                    if e.filename.startswith("lib/"):
                        b = z.read(e)
                        have[hashlib.sha256(b).hexdigest()] = (b, (e.external_attr >> 16) & 0o777 or 0o644)
        trees = [self.root] + [ln[len("worktree "):] for ln in self.sh(["git", "worktree", "list", "--porcelain"]
                                                                         ).stdout.splitlines()
                               if ln.startswith("worktree ")]
        for p, s in sorted(rows.items()):
            b = have.get(s)
            for t in trees if b is None else []:
                f = os.path.join(t, p)
                if os.path.isfile(f) and sha_file(f) == s:
                    b = (open(f, "rb").read(), os.stat(f).st_mode & 0o777)
                    break
            if b is None:
                self.bad("%s: %s %s (the native library main %s built with) is neither in the pin nor at its path in "
                         "the checkout or a sibling worktree: put it there" % (n, p, s, cm[:9]))
                return False
            # the file mode too: the APK step stores it in the zip entry (a checkout's library is 0755)
            os.makedirs(os.path.dirname(os.path.join(d, p)), exist_ok=True)
            open(os.path.join(d, p), "wb").write(b[0])
            os.chmod(os.path.join(d, p), b[1])
        return True

    def oldest(self, cms):
        """the full sha of the commit of CMS that every other one descends from (main moves by fast-forward), or ''"""
        for c in dict.fromkeys(cms):
            if all(self.sh(["git", "merge-base", "--is-ancestor", c, d]).returncode == 0 for d in cms):
                return self.sh(["git", "rev-parse", "--verify", "-q", c + "^{commit}"]).stdout.strip()
        return ""

    def move(self, n, vc, vn, key, pinkey, out, base):
        """a pending app whose HEAD build moved: its next.tsv row takes the new build when main's commit BASE (before
        the oldest pending landing, where the record was green) builds exactly the accepted one (the row's, else the
        pin) and the pin still rebuilds from the row's pin commit (a new row: BASE); the reason names the landed
        commits (landed_of: never a branch) and the zip entries that differ from the BASE build. BASE builds with
        main's libs there (a native app), the pin with its own"""
        got, have, want = sha_file(out), sha_file(os.path.join(self.root, self.folder, n + ".apk")), self.pin_of(n)
        nxt, ncm = self.next_of(n, 3), self.next_of(n, 2)
        at = self.at_commit(n, base, vc, vn, key, main=True)
        old = os.path.join(self.w, n + ".base.apk")
        if at:
            os.replace(os.path.join(self.w, n + ".at.apk"), old)
        if at != (nxt or have):
            self.bad("%s %s/%s: rebuilt %s; main %s (before the pending landings) builds %s, not the accepted %s: the "
                     "build moved before the pending rows (re-record by hand with a per-APK proof)" % (
                         n, vn, vc, got, base[:9], at or "nothing (%s/%s.at.apk.log)" % (self.w, n), nxt or have))
            return
        pc = ncm or base
        pin = at if pc == base and key == pinkey and n not in self.spec["native"] else \
            self.at_commit(n, pc, vc, vn, pinkey)
        if not pin or pin != have or (want and pin != want):
            self.bad("%s %s/%s: the pin does not rebuild from %s (%s, pinned %s)" % (n, vn, vc, pc[:9], pin or "nothing",
                                                                                    have))
            return
        ents = zip_diff(old, out)
        landed = landed_of([w for w in self.pend if w[:1] and w[0] in (n, "*")])
        why = "landed %s (pending rows, landed on main after %s), recorded by gate.py record on main %s %s: the build " \
              "moves from %s to %s, zip entries that differ from the %s build: %s" % (
                  ", ".join(landed), base[:9], head(self.root), datetime.date.today().isoformat(), (nxt or have)[:8],
                  got[:8], base[:9], ", ".join(ents[:12]) + (" and %d more" % (len(ents) - 12) if len(ents) > 12 else ""))
        self.moves[n] = (pc, got, why)
        self.say("  %s %s/%s: HEAD builds %s, main %s builds the accepted %s: the next.tsv row moves (%s)" % (
            n, vn, vc, got, base[:9], (nxt or have)[:12], ", ".join(ents[:6])))

    def take_pending(self, pend):
        """the rows of pending.tsv at the start of a pin run: a check is red while any row waits (the record does not
        hold the bytes that landed); the re-record takes them: (main's commit before the oldest row's landing, where
        the record was green, and the apps they reach, '*' = every app). Resets the moved next.tsv rows."""
        self.moves = {}
        if not pend:
            return "", set()
        if not self.rerecord:
            self.bad("%d pending row(s) in %s/%s (landed %s): pin inputs landed after the recorded green run; the Mac "
                     "records them: tools/kt/kt pins-pending drain" % (len(pend), self.folder, PENDING, ", ".join(
                         landed_of(pend))))
            return "", set()
        scope = {w[0] for w in pend}
        base = self.oldest([w[2] for w in pend if len(w) > 2])
        self.pend = pend
        self.say("pending: %d rows since main %s (%s); an app whose build moved gets its next.tsv row when the %s "
                 "build is the accepted one" % (len(pend), base[:9] or "?", ", ".join(sorted(scope)), base[:9]))
        if not base:
            self.bad("%s/%s: no row commit that every other row's commit descends from" % (self.folder, PENDING))
        return base, scope

    def record_pending(self, pend, now):
        """a green re-record with pending rows: the moved next.tsv rows are written and go into the record NOW
        ({path: sha256}), pending.tsv keeps only its comment lines"""
        nx = os.path.join(self.folder, "next.tsv")
        self.write_next(os.path.join(self.root, nx))
        now[nx] = sha_file(os.path.join(self.root, nx))
        pp = os.path.join(self.root, self.folder, PENDING)
        keep = [ln for ln in open(pp, encoding="utf-8") if ln.startswith("#")]
        open(pp, "w", encoding="utf-8").write("".join(keep))
        self.say("recorded the %d pending rows (%s emptied), next.tsv rows moved: %s" % (
            len(pend), PENDING, ", ".join(sorted(self.moves)) or "none"))

    def write_next(self, path):
        """next.tsv with the moved rows: an existing row keeps its pin commit and gains the new reason, a new row goes
        last"""
        lines = open(path, encoding="utf-8").read().splitlines() if os.path.isfile(path) else []
        done = set()
        for i, ln in enumerate(lines):
            w = ln.split("\t")
            if not ln.startswith("#") and w[0] in self.moves:
                pc, got, why = self.moves[w[0]]
                lines[i] = "\t".join([w[0], pc, got, (w[3] + "; " if len(w) > 3 and w[3] else "") + why])
                done.add(w[0])
        for n in sorted(set(self.moves) - done, key=lambda s: s.encode()):
            lines.append("\t".join((n,) + self.moves[n]))
        open(path, "w", encoding="utf-8").write("".join(ln + "\n" for ln in lines))

    def run(self):
        import datetime as dt
        import fnmatch
        root = self.root
        sdk = os.environ.get("ANDROID_SDK", os.path.expanduser("~/Library/Android/sdk"))
        aapt2 = os.path.join(os.environ.get("BUILD_TOOLS", os.path.join(sdk, "build-tools/36.0.0")), "aapt2")
        if not os.access(aapt2, os.X_OK):
            self.say("gate pins: missing %s" % aapt2)
            return 2
        if os.access("/usr/libexec/java_home", os.X_OK):
            r = self.sh(["/usr/libexec/java_home", "-v", "21"])
            if r.returncode:
                self.say("gate pins: needs JDK 21 (/usr/libexec/java_home -v 21)")
                return 2
            os.environ["JAVA_HOME"] = r.stdout.strip()
        elif not self.sh("'%s/bin/javac' -version 2>&1 | grep -q '^javac 21\\.'" %
                         os.environ.get("JAVA_HOME", "/nonexistent")).returncode == 0:
            self.say("gate pins: needs JAVA_HOME = JDK 21")
            return 2
        self.w = tempfile.mkdtemp(prefix="gate_pins.", dir=os.environ.get("TMPDIR"))
        self.say("gate pins %s: %s full=%d record=%d scratch=%s" % (self.c, dt.datetime.now().strftime(
            "%Y-%m-%d %H:%M:%S"), self.full, self.do_record, self.w))
        files = pin_inputs(root, self.spec)
        now = pin_hash(root, files)
        open(os.path.join(self.w, "inputs.now"), "w").write(pin_rows_text(now))
        self.say("inputs: %d files" % len(now))
        for f in files:
            if now[f] == "missing":
                self.bad("input missing: %s" % f)
        apks = self.pinned()
        rebuild = []
        # pin input changes that landed after the record (pending.tsv): red for the check, recorded by the re-record
        pend = pending_rows(root, self.folder)
        base, scope = self.take_pending(pend)
        rec = os.path.join(root, self.record)
        if os.path.isfile(rec) and not self.rerecord:
            lines = open(rec, encoding="utf-8").read().splitlines()
            ok = {}
            for ln in lines:
                if ln and not ln.startswith("#"):
                    sha, p = ln.split("  ", 1)
                    ok[p] = sha
            changed = []
            for p in sorted(set(ok) | set(now), key=lambda f: f.encode()):
                a, b = ok.get(p), now.get(p)
                if a != b:
                    changed.append(("A" if a is None else "D" if b is None else "M", p))
            self.say("changed since the recorded green run (%s): %d" % (lines[0][2:] if lines else "", len(changed)))
            rebuild, every = self.judge(changed, apks)
            self.full |= every
        elif self.rerecord:   # the records round: the change was proven by the round, every pin must rebuild now
            self.say("re-record (gate.py record): every pinned APK is rebuilt, %s is written on green" % self.record)
            self.full = True
        else:
            self.say("no recorded green run (%s): every pinned APK is rebuilt" % self.record)
            if not self.do_record:
                self.bad("nothing recorded yet: run --full --record (plan step 0, or after approved)")
            self.full = True
        if self.full:
            rebuild = apks
        for n in apks:
            want = self.pin_of(n)
            have = sha_file(os.path.join(root, self.folder, n + ".apk"))
            if want and want != have:
                self.bad("%s/%s.apk is %s, PINS.sha256 says %s" % (self.folder, n, have, want))
        nb = 0
        for n in rebuild:
            pin = os.path.join(self.folder, n + ".apk")
            gone = next((g for g in self.spec["gone"] if fnmatch.fnmatchcase(n, g[0])), None)
            if gone:
                self.bad("%s: %s, delete %s" % (n, gone[1], pin))
                continue
            d = self.sh([sys.executable, "-B", "tools/devices/assemble_app.py", "--app-dir", n]).stdout.strip()
            recipes = self.sh([sys.executable, "-B", "tools/devices/assemble_app.py", "--recipes", self.c]).stdout
            if not os.path.isfile(os.path.join(root, d, "AndroidManifest.xml")) and \
                    not os.path.isfile(os.path.join(root, d, "app.layers")) and \
                    n not in [ln.split("\t")[0] for ln in recipes.splitlines()]:
                self.bad("%s: no source tree %s" % (n, d))
                continue
            badge = self.sh([aapt2, "dump", "badging", pin]).stdout.split("\n")[0]
            import re
            vc = (re.search(r" versionCode='([^']*)'", badge) or [None, ""])[1]
            vn = (re.search(r" versionName='([^']*)'", badge) or [None, ""])[1]
            if not vc or not vn:
                self.bad("%s: cannot read the version of %s" % (n, pin))
                continue
            key = pinkey = ""
            deflt = os.environ.get("TMDB_KEY_FILE") or os.path.expanduser("~/.lumen-keys/tmdb.txt")
            if n in self.spec["tmdb"]:
                if self.sh(["unzip", "-l", pin, "assets/tmdb_key"]).returncode == 0:
                    pinkey = deflt
                    if not os.access(pinkey, os.R_OK):
                        self.bad("%s: the pin carries a TMDB key, but %s is not readable" % (n, pinkey))
                        continue
                key = deflt
                if not os.access(key, os.R_OK):
                    self.bad("%s: the app ships with the TMDB key, but %s is not readable" % (n, key))
                    continue
            src = self.src_of(root, n, os.path.join(self.w, "tree_" + n))
            if not src:
                self.bad("%s: its recipe does not assemble (%s/tree_%s.log)" % (n, self.w, n))
                continue
            out = os.path.join(self.w, n + ".apk")
            if not self.build(root, src, out, vc, vn, key, os.path.join(self.w, n)):
                self.bad("%s: build failed (%s.log)" % (n, out))
                continue
            nb += 1
            got, have, want = sha_file(out), sha_file(os.path.join(root, pin)), self.pin_of(n)
            nxt, ncm = self.next_of(n, 3), self.next_of(n, 2)
            if got == have and (not want or got == want):
                self.say("  %s %s/%s: identical to the pin (%s)%s" % (n, vn, vc, got, ", PINS.sha256 too" if want
                                                                       else ""))
                if nxt:
                    self.bad("%s: HEAD rebuilds the pin again, its %s/next.tsv row is stale (remove it, re-record)"
                             % (n, self.folder))
            elif nxt and got == nxt:
                at = self.at_commit(n, ncm, vc, vn, pinkey)
                if at and at == have and (not want or at == want):
                    self.say("  %s %s/%s: HEAD builds the accepted next-release APK (%s, next.tsv); the pin rebuilds "
                             "from %s (%s)" % (n, vn, vc, got, ncm, at))
                else:
                    self.bad("%s %s/%s: HEAD builds the accepted next-release APK, but %s builds %s, pinned %s" % (
                        n, vn, vc, ncm, at or "nothing (%s/%s.at.apk.log)" % (self.w, n), have))
            elif base and (n in scope or "*" in scope):
                self.move(n, vc, vn, key, pinkey, out, base)
            else:
                ent = lambda a: self.sh("unzip -p '%s' classes.dex 2>/dev/null | shasum -a 256" % a).stdout
                has = lambda a: self.sh(["unzip", "-l", a, "classes.dex"]).returncode == 0
                if has(os.path.join(root, pin)) or has(out):
                    what = ("resources / signature (classes.dex identical)" if ent(os.path.join(root, pin)) ==
                            ent(out) else "code (classes.dex differs)")
                else:
                    what = "resources / signature (no code)"
                self.bad("%s %s/%s: rebuilt %s, pinned %s%s%s: %s" % (n, vn, vc, got, have, ", PINS.sha256 " + want
                                                                      if want else "", ", accepted next-release " +
                                                                      nxt if nxt else "", what))
        self.say("rebuilt: %d of %d planned (%d pinned APKs)" % (nb, len(rebuild), len(apks)))
        for name, cmd in self.spec["check"]:
            r = self.sh(cmd.replace("{work}", self.w))
            o = (r.stdout + r.stderr).strip()
            if r.returncode == 0:
                self.say("  %s: %s" % (name, o.splitlines()[-1] if o else "OK"))
            else:
                self.bad("%s: %s" % (name, o))
        end = pin_hash(root, pin_inputs(root, self.spec))
        if end != now:
            self.bad("pin inputs changed during the run: %s" % " ".join(
                sorted(f for f in set(end) | set(now) if end.get(f) != now.get(f))[:20]))
        if self.red:
            self.say("gate pins %s: RED (nothing edited, reverted or recorded; scratch kept: %s)" % (self.c, self.w))
            return 1
        if self.do_record and pend:
            self.record_pending(pend, now)
        if self.do_record:
            os.makedirs(os.path.dirname(rec), exist_ok=True)
            with open(rec + ".tmp", "w") as f:
                f.write("# gate.py pins --record %s, full=%d, %d inputs\n" % (
                    dt.datetime.now().strftime("%Y-%m-%d %H:%M:%S"), self.full, len(now)))
                f.write(pin_rows_text(now))
            os.replace(rec + ".tmp", rec)
            self.say("recorded: %s" % self.record)
        import shutil
        shutil.rmtree(self.w, ignore_errors=True)
        self.say("gate pins %s: GREEN" % self.c)
        return 0


def run_pins(root, ms, full, do_record, rerecord=False):
    red = 0
    for c in ms:
        for row in read_pins(root, c):
            if len(row) < 4:
                print("gate: RED %s: pins.tsv row needs model, pin folder, record, input spec" % c)
                red = 1
                continue
            red |= 1 if PinRun(root, c, row[1], row[2], row[3], full, do_record, rerecord).run() else 0
    return red


def main(argv):
    ap = argparse.ArgumentParser()
    ap.add_argument("--root", default=os.path.dirname(os.path.dirname(HERE)))
    ap.add_argument("cmd", choices=("check", "record", "show", "pins", "pending"))
    ap.add_argument("--model", action="append")
    ap.add_argument("--apk", action="store_true")
    ap.add_argument("--full", action="store_true", help="pins: rebuild every pin, not only those whose inputs changed")
    ap.add_argument("--record", action="store_true", help="pins: on green, write the input record of pins.tsv")
    ap.add_argument("--no-pins", action="store_true", help="record: leave the pin record of models with pins as it is")
    a = ap.parse_args(argv)
    root = os.path.abspath(a.root)
    sys.path.insert(0, os.path.join(root, "tools", "devices"))
    import layered   # an old registry name (devices/ALIASES.tsv: goat_elegant) means its model code (g0130)
    ms = [layered.resolve(root, c) for c in a.model] if a.model else models(root)
    red = 0
    if a.cmd == "pending":   # the release guard: no build of a model ships while pin inputs wait for their record
        for c in ms:
            for row in read_pins(root, c):
                for w in pending_rows(root, row[1]):
                    print("gate: PENDING %s %s" % (c, " ".join(w[:3])))
                    red = 1
        print("gate: %s" % ("RED: pin inputs landed after the pin record; the Mac records them first: tools/kt/kt "
                            "pins-pending drain (docs/repo/CI.md)" if red else "no pending pin rows"))
        return red
    if a.cmd == "pins":   # the pin rebuild check of every model whose image ships prebuilt APKs (pins.tsv)
        red = run_pins(root, ms, a.full, a.record)
        print("gate: pins %s" % ("RED" if red else "GREEN"))
        return red
    with tempfile.TemporaryDirectory(prefix="gate_") as work:
        from concurrent.futures import ThreadPoolExecutor
        with ThreadPoolExecutor(max_workers=int(os.environ.get("GATE_JOBS", "8"))) as ex:
            done = dict(zip(ms, ex.map(lambda c: lines_now(root, c, a.apk, os.path.join(work, c)), ms)))
        for c in ms:
            now, errs = done[c]
            for e in errs:
                print("gate: RED %s" % e)
                red = 1
            if a.cmd == "show":
                print("\n".join("\t".join(x) for x in now))
                continue
            if a.cmd == "record":
                if errs:
                    print("gate: %s not recorded (an app does not assemble)" % c)
                    continue
                os.makedirs(os.path.join(root, REC), exist_ok=True)
                old = read_record(root, c) or []
                if not a.apk:   # keep the APK column of apps whose tree did not change
                    o = {key(x): x for x in old}
                    now = [x[:3] + (o[key(x)][3],) if x[0] == "app" and key(x) in o and o[key(x)][2] == x[2]
                           else x for x in now]
                with open(os.path.join(root, REC, c + ".tsv"), "w") as f:
                    f.write("# tools/release/gate.py record of %s at %s, %s (docs/architecture/ONE_PROJECTOR.md)\n"
                            % (c, head(root), datetime.date.today().isoformat()))
                    f.write("".join("\t".join(x) + "\n" for x in now))
                print("gate: %s recorded (%d lines)" % (c, len(now)))
                continue
            rec = read_record(root, c)
            if rec is None:
                print("gate: RED %s: no record (%s/%s.tsv): gate.py record --model %s" % (c, REC, c, c))
                red = 1
                continue
            d = compare(rec, now, a.apk)
            for x in d:
                print("gate: RED %s: %s" % (c, x))
            red |= 1 if d else 0
            print("gate: %s %s" % (c, "changed (%d)" % len(d) if d else "GREEN"))
    if a.cmd == "record" and not a.no_pins and not red:   # one round records both: every pin rebuilds, then its inputs
        pr = run_pins(root, ms, True, True, rerecord=True)
        print("gate: pins %s" % ("RED, pin record not written" if pr else "GREEN, recorded"))
        red |= pr
    print("gate: %s (%d models)" % ("RED" if red else "GREEN", len(ms)))
    return red


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
