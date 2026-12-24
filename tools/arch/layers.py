#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""layers.py: the dependency and naming rules of the source tree (the projector app has a guard of its own,
tools/arch/one_projector.py).

  python3 -B tools/arch/layers.py check [--root DIR]   GREEN, or one line per new violation and per stale KNOWN row
  python3 -B tools/arch/layers.py known [--root DIR]   today's violations as KNOWN rows (to shrink the list by hand)

Rules, on every tracked file but those of image-plan/, whose tables are about models by name; the vendor layer is
vendors/<vendor>/, the model data devices/:
  L1 a generic place (apps/, modules/, platform/, build-logic/, release/, tools/) names no vendor: no file there has
     'xgimi' or 'gmpf' (any case; XGIMI's packages are com.xgimi.*) in its path or its text
  L2 no file or folder outside devices/ and vendors/ carries a model in its name: a model code (g0082, h0063), a stock
     codename (devices/ALIASES.tsv, the family= of a device.conf) or a model prefix (z9x, play6, x50, Hb, hb)
  L3 devices/ holds data only: no .py .sh .java .kt file (generated sources go to the build folder)
  L4 a model folder devices/<code> is named by the code of its device.conf (codename=<code>), and a stock codename
     appears in a model's .conf files only as the family= value
  L5 one copy per file: no two app or overlay folders (the folder of a res/) hold a byte-identical resource file
  L6 apps/ holds only folders built for two or more image models (an app folder apps/<x>, apps/overlays/<x>,
     apps/LumenProjector/<x>; the shared modules apps/core/* are not app folders): by app_dirs.tsv, a recipe's base,
     top and module lines (tools/apps/app) of every image model (devices.py list --images); a Lumen
     Store app (tools/devices/cast_models.py STORE_APPS: no image carries it, the Store installs it on every model,
     built on each model's key) counts as built for every image model

KNOWN_LAYERS.tsv (next to this file) holds today's exceptions, one RULE<TAB>PATH row each. The list only shrinks: a
violation without a row is red, and so is a row that no longer violates (delete it, or
rewrite it for a file that moved). This file, the list, the guard's test and the table of the suites name
what they guard and are not read by L1.
"""
import collections
import hashlib
import os
import re
import subprocess
import sys

HERE = os.path.dirname(os.path.abspath(__file__))


def _layered(root):
    """the tree's own descriptor reader (tools/devices/layered.py: a descriptor file or its folder's TOML table)"""
    sys.path.insert(0, os.path.join(root, "tools", "devices"))
    import layered  # noqa: E402
    return layered
KNOWN = "tools/arch/KNOWN_LAYERS.tsv"
SELF = ("tools/arch/layers.py", KNOWN, "tools/arch/test/layers_test.py", "tools/suites.tsv")
IMAGES = "image-plan/"
GENERIC = ("apps/", "modules/", "platform/", "build-logic/", "release/", "tools/")
VENDOR = re.compile(r"xgimi|gmpf", re.I)
CODE = re.compile(r"(?<![A-Za-z0-9])[gGhH]0\d{3}(?![0-9])")
PREFIX_CS = re.compile(r"Hb(?=[A-Z0-9_])|(?<![A-Za-z])(?:hb|HB)(?![a-z])")
PREFIX_CI = re.compile(r"z9x|play6|x50(?!9)", re.I)  # x50, not the x509 of a certificate file name
CODE_FILES = re.compile(r"\.(py|sh|java|kt)$")
RULES = ("L1", "L2", "L3", "L4", "L5", "L6")


def tracked(root):
    """Tracked files that exist (git ls-files) when root is the top of a checkout, else every file under root (a
    scratch copy of the tracked files; caches left out)."""
    top = subprocess.run(["git", "rev-parse", "--show-toplevel"], cwd=root, capture_output=True, text=True)
    if top.returncode == 0 and os.path.realpath(top.stdout.strip()) == os.path.realpath(root):
        r = subprocess.run(["git", "ls-files", "-z"], cwd=root, capture_output=True, text=True, check=True)
        return sorted(f for f in r.stdout.split("\0") if f and os.path.isfile(os.path.join(root, f)))
    out = []
    for top, dirs, names in os.walk(root):
        dirs[:] = sorted(d for d in dirs if d not in (".git", "__pycache__"))
        for n in names:
            if n != ".DS_Store":
                out.append(os.path.relpath(os.path.join(top, n), root).replace(os.sep, "/"))
    return sorted(out)


def text(root, f):
    try:
        with open(os.path.join(root, f), "rb") as fh:
            b = fh.read()
    except OSError:
        return ""
    if b"\0" in b[:8192]:
        return ""                       # a binary file: its path only
    return b.decode("utf-8", "replace")


def codenames(root):
    """The stock codenames: the old names of devices/ALIASES.tsv that are not model codes, every family= value."""
    out = set()
    p = os.path.join(root, "devices", "ALIASES.tsv")
    if os.path.isfile(p):
        for ln in open(p, encoding="utf-8"):
            c = ln.rstrip("\n").split("\t")
            if not ln.startswith("#") and len(c) >= 2 and c[0] and not CODE.fullmatch(c[0]):
                out.add(c[0])
    for d in sorted(os.listdir(os.path.join(root, "devices"))) if os.path.isdir(os.path.join(root, "devices")) else []:
        conf = os.path.join(root, "devices", d, "device.conf")
        if _layered(root).exists(conf):
            for ln in _layered(root).open_text(conf):
                if ln.startswith("family="):
                    out.add(ln.split("=", 1)[1].strip())
    return sorted(x for x in out if x)


def model_name(part, names):
    return bool(CODE.search(part) or PREFIX_CI.search(part) or PREFIX_CS.search(part)
                or any(n in part.lower() for n in names))


def l1(root, files):
    out = set()
    for f in files:
        if f.startswith(GENERIC) and f not in SELF and (VENDOR.search(f) or VENDOR.search(text(root, f))):
            out.add(f)
    return out


def l2(root, files):
    names = codenames(root)
    out = set()
    for f in files:
        if f.startswith(("devices/", "vendors/")):
            continue
        parts = f.split("/")
        for i, p in enumerate(parts):
            if model_name(p, names):
                out.add("/".join(parts[:i + 1]) + ("/" if i < len(parts) - 1 else ""))
    return out


def l3(root, files):
    return {f for f in files if f.startswith("devices/") and CODE_FILES.search(f)}


def l4(root, files):
    out = set()
    names = codenames(root)
    folders = sorted({f.split("/")[1] for f in files if f.startswith("devices/") and f.count("/") >= 2})
    for d in folders:
        if d.startswith("_"):
            continue
        conf = os.path.join(root, "devices", d, "device.conf")
        if not _layered(root).exists(conf):
            out.add("devices/%s/" % d)
            continue
        code = [ln.split("=", 1)[1].strip() for ln in _layered(root).open_text(conf) if ln.startswith("codename=")]
        if code != [d]:
            out.add("devices/%s/" % d)
    for f in files:
        if f.startswith("devices/") and not f.split("/")[1].startswith("_") and f.endswith((".conf", ".toml")):
            for ln in text(root, f).splitlines():
                if re.match(r"family\s*=", ln):
                    continue
                if any(n in ln for n in names):
                    out.add(f)
                    break
    return out


def l5(root, files):
    sha = collections.defaultdict(list)
    for f in files:
        if not f.startswith(("apps/", "devices/", "vendors/")) or "/res/" not in f:
            continue
        owner = f.split("/res/", 1)[0]
        with open(os.path.join(root, f), "rb") as fh:
            sha[hashlib.sha256(fh.read()).hexdigest()].append((owner, f))
    out = set()
    for group in sha.values():
        if len({o for o, _ in group}) > 1:
            out |= {f for _, f in group}
    return out


def unit(path):
    """The app folder a gsi-relative folder belongs to (None: not under apps/, or a shared module)."""
    p = path.strip("/").split("/")
    if len(p) < 2 or p[0] != "apps" or p[1] == "core":
        return None
    if p[1] in ("overlays", "LumenProjector"):
        return "/".join(p[:3]) if len(p) >= 3 else None
    return "/".join(p[:2])


def l6(root, files):
    sys.path.insert(0, os.path.join(root, "tools", "devices"))
    sys.path.insert(0, os.path.join(root, "tools", "apps"))
    import lumen_apps            # noqa: E402 (the tree's own reader)
    import layered               # noqa: E402
    out = subprocess.run([sys.executable, "-B", os.path.join(root, "tools/devices/devices.py"), "--root", root, "list",
                          "--images"], capture_output=True, text=True).stdout
    models = [ln.split()[0] for ln in out.splitlines() if ln.strip()]
    import cast_models           # noqa: E402 (the Store apps: no image carries them)
    used = collections.defaultdict(set)
    every = lumen_apps.every_recipe(root)
    own = lumen_apps.folders(every)
    table = os.path.join(root, "apps", "app_dirs.tsv")      # the folder of an app that is not named like it
    for ln in open(table, encoding="utf-8") if os.path.isfile(table) else ():
        if ln.strip() and not ln.startswith("#"):
            name, folder = ln.split("\t")[:2]
            own.setdefault(name, []).append(folder.strip())
    for c in models:
        apps = layered.effective(os.path.join(root, "devices", c, "build.conf")).get("apps", "").split()
        for app in apps + [a for a in cast_models.STORE_APPS if a not in apps]:
            dirs = [r[1] for r in lumen_apps.recipe_of(every, c, app) or [] if r[0] in ("base", "module", "top")]
            dirs += own.get(app, [])                 # the app's own folder
            for d in dirs:
                u = unit(d)
                if u:
                    used[u].add(c)
    units = {unit(os.path.dirname(f)) for f in files if f.startswith("apps/") and f.count("/") >= 2}
    return {u + "/" for u in units if u and len(used.get(u, ())) < 2}


def violations(root):
    files = [f for f in tracked(root) if not f.startswith(IMAGES)]
    return {(rule, p) for rule, fn in zip(RULES, (l1, l2, l3, l4, l5, l6)) for p in fn(root, files)}


def read_known(root):
    rows, bad = set(), []
    p = os.path.join(root, KNOWN)
    if os.path.isfile(p):
        for n, ln in enumerate(open(p, encoding="utf-8"), 1):
            if not ln.strip() or ln.startswith("#"):
                continue
            c = ln.rstrip("\n").split("\t")
            if len(c) < 2 or c[0] not in RULES or (c[0], c[1]) in rows:
                bad.append("%s:%d: not RULE<TAB>PATH once (%r)" % (KNOWN, n, ln.rstrip("\n")))
                continue
            rows.add((c[0], c[1]))
    return rows, bad


def main(argv):
    """check (default) or known; --root DIR (default: the tree of this file)."""
    root = os.path.abspath(argv[argv.index("--root") + 1]) if "--root" in argv else os.path.dirname(os.path.dirname(HERE))
    cmd = argv[1] if len(argv) > 1 and not argv[1].startswith("--") else "check"
    files = [f for f in tracked(root) if not f.startswith(IMAGES)]
    now = {(rule, p) for rule, fn in zip(RULES, (l1, l2, l3, l4, l5, l6)) for p in fn(root, files)}
    if cmd == "known":
        for r, p in sorted(now):
            print("%s\t%s" % (r, p))
        return 0
    if cmd != "check":
        print(__doc__)
        return 2
    known, errors = read_known(root)
    for r, p in sorted(now - known):
        errors.append("%s new: %s (fix it; a KNOWN row is only for what the tree had when the rule came)" % (r, p))
    for r, p in sorted(known - now):
        errors.append("%s stale KNOWN row: %s no longer violates (delete the row: the list only shrinks)" % (r, p))
    if errors:
        print("\n".join(errors))
        print("layers: RED (%d)" % len(errors))
        return 1
    counts = collections.Counter(r for r, _ in known)
    print("layers: check GREEN (%d files; KNOWN %s)" % (len(files), " ".join("%s=%d" % (r, counts[r]) for r in RULES)))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
