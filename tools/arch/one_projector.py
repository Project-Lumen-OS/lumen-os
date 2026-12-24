#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""one_projector.py: the inventory and the guard of the one projector app.

Layers of the projector code, every one a folder:
  core     apps/LumenProjector/core                      what every projector shows and does, vendor-neutral
  host     apps/LumenProjector/host/<type>               the menu host of one host type that is not the core's window
                                                         host (activity: the MT9681 family), with the product code
                                                         not yet folded into the core; held to rules 1 and 3 as the core
  vendor   vendors/<vendor>/hal/<part>                   one vendor's code: shared parts of the vendor (a folder
                                                         named in VENDOR_SHARED) and one folder per HAL family (the
                                                         vendor layer of the design notes, out of the app since cleanup 4a)
  legacy   none left: apps/common/projector, the last one, is part of the core since cleanup step 3e (the list
                                                         only shrinks)

  one_projector.py [--root GSI] inventory [--json FILE]   the numbers: classes per layer, copies across code paths
  one_projector.py [--root GSI] check                     the guard, exit 1 on any rule below

Rules of check (each one names the file to fix):
  1. no copies: a Java class name in two projector code paths is red, except one class per HAL family folder (the
     adapter pattern: the same API, one implementation per family, chosen by the model's data; the families of every
     vendor answer the core's seams, e.g. Family and HalController) and the rows of
     apps/LumenProjector/KNOWN_COPIES.tsv. A class in a vendor's shared part is that vendor's alone. A row whose copies
     are gone is red too (delete it: the list only shrinks).
  2. an adapter is HAL only: a file under vendors/<v>/hal/<family>/ has no UI (android.view, android.widget, layouts),
     reads no model identity (model codes, ro.boot.*modelname, Build.MODEL) and names no menu engine class, in its
     code (a comment that cites a model's stock is no check); the exceptions are the rows of apps/LumenProjector/KNOWN_NON_HAL.tsv (file, reason), which only shrink.
  3. the core names no vendor: a core or host file that imports a vendor package or names the vendor's HAL or props is red
     unless apps/LumenProjector/KNOWN_VENDOR_LEAKS.tsv lists it with at most that many hits (the count only falls).
  4. no new projector app: an apps/* folder with a projector recipe that is not the one app or a legacy folder is red.
  5. selection by data: a recipe that takes a vendor layer takes only the layers of its model's descriptor (vendor=,
     hal_family=, tools/devices/layered.py) and the vendor's shared parts.
Exit 0 green, 1 red, 2 usage.
"""
import argparse
import difflib
import fnmatch
import glob
import json
import os
import re
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
ONE = "apps/LumenProjector"
CORE = ONE + "/core"
HOST = ONE + "/host"
VENDOR = "vendors"        # vendors/<vendor>/hal/<part>: the label of a part is its folder
VENDOR_HAL = "hal"
LEGACY = ()
# vendor parts every HAL family of that vendor may take (not a family)
VENDOR_SHARED = {"xgimi": ("gmpf", "hidl")}
KNOWN_COPIES = ONE + "/KNOWN_COPIES.tsv"
KNOWN_NON_HAL = ONE + "/KNOWN_NON_HAL.tsv"
KNOWN_LEAKS = ONE + "/KNOWN_VENDOR_LEAKS.tsv"
# what makes a core file vendor-bound: the HAL packages, names and props of every vendor (XGIMI: gmpf, GmTv; JMGO: the
# shark HAL vendor.hardware.jmgohwmanager)
VENDOR_WORDS = re.compile(r"\bimport\s+org\.lumen\.projector\.hal\.|\bimport\s+org\.lumen\.hal\.gmpf\.|\bGmpf\w*|"
                          r"\bHalCodes\b|\bHidl\w+|[Xx][Gg][Ii][Mm][Ii]|\bGmTv\w*|[Jj][Mm][Gg][Oo]|\bShark\w*")
NON_HAL = [(re.compile(r"\bimport\s+android\.(view|widget)\."), "UI (android.view / android.widget)"),
           (re.compile(r"\bLayoutInflater\b|R\.layout\."), "a layout"),
           (re.compile(r"\bG0\d{3}\b|\bH0\d{3}\b|modelname|Build\.MODEL"), "a model identity check"),
           (re.compile(r"\bMenuController\b|\bMenuSpec\b"), "the menu engine")]
SKIP = re.compile(r"(^|/)(test|build)/")
# a Java comment (kept: string and char literals, where a model check would sit)
COMMENT = re.compile(r'"(?:\\.|[^"\\\n])*"' r"|'(?:\\.|[^'\\\n])*'" r"|/\*.*?\*/|//[^\n]*", re.S)


def rel(root, p):
    return os.path.relpath(p, root)


def java_files(root, folder):
    out = []
    for p in glob.glob(os.path.join(root, folder, "**", "*.java"), recursive=True):
        r = rel(root, p)
        if not SKIP.search(r[len(folder):]):
            out.append(r)
    return sorted(out)


def code_only(text):
    """The text without its comments (literals stay)."""
    return COMMENT.sub(lambda m: m.group(0) if m.group(0)[0] in "\"'" else " ", text)


def hosts(root):
    """[folder] of every host type under apps/LumenProjector/host."""
    return [rel(root, h) for h in sorted(glob.glob(os.path.join(root, HOST, "*"))) if os.path.isdir(h)]


def code_paths(root):
    """[(label, folder)]: core, every host, every vendor part, every legacy folder."""
    out = [("core", CORE)] + [("host/" + os.path.basename(h), h) for h in hosts(root)]
    for v in sorted(glob.glob(os.path.join(root, VENDOR, "*", VENDOR_HAL, "*"))):
        if os.path.isdir(v):
            out.append((rel(root, v), rel(root, v)))
    out += [(os.path.basename(f), f) for f in LEGACY]
    return [(lab, f) for lab, f in out if os.path.isdir(os.path.join(root, f))]


def family_of(label):
    """(vendor, part) of a vendor label (vendors/<vendor>/hal/<part>), else None."""
    w = label.split("/")
    if len(w) == 4 and w[0] == VENDOR and w[2] == VENDOR_HAL:
        return w[1], w[3]
    return None


def read(root, r):
    with open(os.path.join(root, r), encoding="utf-8", errors="replace") as f:
        return f.read()


def tsv(root, name, cols):
    p = os.path.join(root, name)
    rows = []
    if os.path.isfile(p):
        for ln in open(p, encoding="utf-8"):
            if ln.strip() and not ln.startswith("#"):
                c = ln.rstrip("\n").split("\t")
                rows.append(c + [""] * (cols - len(c)))
    return rows


def classes(root):
    """{class name: [(label, path)]} over every projector code path."""
    by = {}
    for lab, folder in code_paths(root):
        for r in java_files(root, folder):
            by.setdefault(os.path.basename(r)[:-5], []).append((lab, r))
    return by


def is_adapter_set(places):
    """True when the places are one class per HAL family folder (no core, no shared vendor part, no legacy); the
    families may be of several vendors (each one answers the core's seams)."""
    fams = [family_of(lab) for lab, _ in places]
    if any(f is None for f in fams) or len(set(fams)) != len(fams):
        return False
    return not any(p in VENDOR_SHARED.get(v, ()) for v, p in fams)


def similarity(a, b):
    return difflib.SequenceMatcher(None, a.splitlines(), b.splitlines(), autojunk=False).ratio()


def inventory(root, json_out=None):
    by = classes(root)
    per = {}
    for lab, folder in code_paths(root):
        fs = java_files(root, folder)
        per[lab] = {"folder": folder, "files": len(fs), "lines": sum(read(root, r).count("\n") for r in fs)}
    product = [r for f in [CORE] + hosts(root) for r in java_files(root, f)]
    leaks = [r for r in product if VENDOR_WORDS.search(read(root, r))]
    copies = []
    for name, places in sorted(by.items()):
        if len(places) < 2:
            continue
        texts = [read(root, r) for _, r in places]
        best = max(similarity(texts[i], texts[j]) for i in range(len(texts)) for j in range(i + 1, len(texts)))
        kind = ("adapter" if is_adapter_set(places) else "identical" if best == 1.0 else
                "near" if best >= 0.9 else "fork")
        copies.append({"class": name, "kind": kind, "similarity": round(best, 2),
                       "places": [lab for lab, _ in places], "lines": [t.count("\n") for t in texts]})
    kinds = {}
    for c in copies:
        k = kinds.setdefault(c["kind"], [0, 0])
        k[0] += 1
        k[1] += sum(c["lines"]) - max(c["lines"])
    data = {"layers": per, "core_vendor_leaks": len(leaks), "core_files": len(product),
            "copies": copies, "copy_kinds": kinds}
    for lab, v in per.items():
        print("one_projector: %-28s %4d files %6d lines  (%s)" % (lab, v["files"], v["lines"], v["folder"]))
    print("one_projector: core and host files that name the vendor: %d of %d" % (len(leaks), data["core_files"]))
    for k, (n, ln) in sorted(kinds.items()):
        print("one_projector: class names in two or more code paths, %-9s %3d classes, %5d lines beyond the first"
              % (k + ":", n, ln))
    for c in copies:
        print("  %-10s %-28s %.2f  %s" % (c["kind"], c["class"], c["similarity"], " ".join(c["places"])))
    if json_out:
        with open(json_out, "w") as f:
            json.dump(data, f, indent=1)
    return data


def descriptor(root, codename):
    sys.path.insert(0, os.path.join(root, "tools", "devices"))
    import layered  # noqa: E402
    p = os.path.join(root, "devices", codename, "device.conf")
    return layered.effective(p) if layered.exists(p) else {}


def recipe_layers(root):
    """[(recipe, [folders under vendors/<vendor>/hal it bases])] of every app recipe."""
    out = []
    for p in sorted(glob.glob(os.path.join(root, "devices", "**", "app", "*.layers"), recursive=True)
                    + glob.glob(os.path.join(root, "vendors", "**", "app", "*.layers"), recursive=True)):
        vs = []
        for ln in open(p, encoding="utf-8"):
            w = ln.split()
            if len(w) >= 2 and w[0] in ("base", "top") and family_of(w[1].rstrip("/")):
                vs.append(w[1])
        out.append((rel(root, p), vs))
    return out


def check(root):
    red = []
    by = classes(root)
    known = {r[0]: r for r in tsv(root, KNOWN_COPIES, 3)}
    for name, places in sorted(by.items()):
        if len(places) < 2 or is_adapter_set(places):
            continue
        labs = " ".join(sorted(lab for lab, _ in places))
        if name not in known:
            red.append("rule 1: %s is in %s: one copy (core, or one per HAL family), or a KNOWN_COPIES.tsv row"
                       % (name, labs))
        elif known[name][1] != labs:
            red.append("rule 1: %s is in %s, KNOWN_COPIES.tsv says %s: fix the row (it may only lose places)"
                       % (name, labs, known[name][1]))
    for name in sorted(known):
        if len(by.get(name, [])) < 2 or is_adapter_set(by[name]):
            red.append("rule 1: KNOWN_COPIES.tsv row %s has no copy any more: delete the row" % name)
    allowed = {r[0] for r in tsv(root, KNOWN_NON_HAL, 2)}
    seen = set()
    for lab, folder in code_paths(root):
        fam = family_of(lab)
        if not fam or fam[1] in VENDOR_SHARED.get(fam[0], ()):
            continue
        for r in java_files(root, folder):
            text = code_only(read(root, r))
            why = [w for rx, w in NON_HAL if rx.search(text)]
            if why and r not in allowed:
                red.append("rule 2: %s is an adapter file with %s (move it to the core, or a KNOWN_NON_HAL.tsv row)"
                           % (r, ", ".join(why)))
            if why:
                seen.add(r)
        if glob.glob(os.path.join(root, folder, "res", "layout*")):
            red.append("rule 2: %s has layouts: an adapter has no UI" % folder)
    for r in sorted(allowed - seen):
        red.append("rule 2: KNOWN_NON_HAL.tsv row %s is HAL only now (or gone): delete the row" % r)
    leaks = {r[0]: int(r[1] or 0) for r in tsv(root, KNOWN_LEAKS, 2)}
    found = {}
    for r in [r for f in [CORE] + hosts(root) for r in java_files(root, f)]:
        n = len(VENDOR_WORDS.findall(read(root, r)))
        if n:
            found[r] = n
            if r not in leaks:
                red.append("rule 3: %s names the vendor %d times: the core is vendor-neutral (move the vendor part "
                           "behind an adapter)" % (r, n))
            elif n > leaks[r]:
                red.append("rule 3: %s names the vendor %d times, KNOWN_VENDOR_LEAKS.tsv allows %d: the count only "
                           "falls" % (r, n, leaks[r]))
    for r in sorted(leaks):
        if found.get(r, 0) < leaks[r]:
            red.append("rule 3: KNOWN_VENDOR_LEAKS.tsv row %s allows %d, the file has %d: lower the row (or delete it)"
                       % (r, leaks[r], found.get(r, 0)))
    ok_apps = {ONE} | {f for f in LEGACY if f.count("/") == 1}
    for p in glob.glob(os.path.join(root, "apps", "*", "src", "org", "lumen", "projector")) + \
            glob.glob(os.path.join(root, "apps", "*", "src", "org", "lumen", "*", "projector")):
        app = "/".join(rel(root, p).split("/")[:2])
        if app not in ok_apps:
            red.append("rule 4: %s is a new projector app: the one projector app is %s (a model is data, a vendor "
                       "is a folder under %s/<vendor>/%s)" % (app, ONE, VENDOR, VENDOR_HAL))
    for recipe, vs in recipe_layers(root):
        if not vs:
            continue
        parts = recipe.split("/")
        model = parts[1] if parts[0] == "devices" else None
        members = [model] if model else family_members(root, os.path.dirname(os.path.dirname(recipe)))
        for m in members:
            d = descriptor(root, m)
            v, fam = d.get("vendor", ""), d.get("hal_family", "")
            want = {"%s/%s/%s/%s" % (VENDOR, v, VENDOR_HAL, x) for x in VENDOR_SHARED.get(v, ()) + (fam,)}
            for layer in vs:
                if layer not in want:
                    red.append("rule 5: %s takes %s, model %s is vendor=%s hal_family=%s" % (recipe, layer, m, v, fam))
    red += core_layer(root)
    for line in red:
        print("one_projector: RED " + line)
    print("one_projector: check %s (%d classes in %d code paths)" % ("RED" if red else "GREEN", len(by),
                                                                      len(code_paths(root))))
    return 1 if red else 0


def core_layer(root):
    """Rule 6: the core is a base of every recipe (the family and model layers go above it) and a recipe names the
    core's optional parts by feature (apps/LumenProjector/core.features), it never drops a core file."""
    red, core = [], None
    for p in sorted(glob.glob(os.path.join(root, "devices", "**", "app", "*.layers"), recursive=True)
                    + glob.glob(os.path.join(root, "vendors", "**", "app", "*.layers"), recursive=True)):
        for n, ln in enumerate(open(p, encoding="utf-8"), 1):
            w = ln.split("#", 1)[0].split()
            if w[:2] == ["top", CORE]:
                red.append("rule 6: %s:%d takes the core as its top: the core is a base of every recipe" % (rel(root, p), n))
            elif len(w) == 2 and w[0] == "drop":
                if core is None:
                    core = [rel(root, f)[len(CORE) + 1:] for f in glob.glob(os.path.join(root, CORE, "**"), recursive=True)
                            if os.path.isfile(f)]
                pat = w[1]
                hit = [f for f in core if (f.startswith(pat) if pat.endswith("/") else fnmatch.fnmatchcase(f, pat))]
                if hit:
                    red.append("rule 6: %s:%d drops %s of the core: name the core's optional parts with a feature line "
                               "(%s.features)" % (rel(root, p), n, hit[0], CORE))
    return red


def family_members(root, family):
    sys.path.insert(0, os.path.join(root, "tools", "devices"))
    import layered  # noqa: E402
    return layered.members(root, family)


def main(argv):
    ap = argparse.ArgumentParser(add_help=True)
    ap.add_argument("--root", default=os.path.dirname(os.path.dirname(HERE)))
    ap.add_argument("cmd", choices=("inventory", "check"))
    ap.add_argument("--json")
    a = ap.parse_args(argv)
    root = os.path.abspath(a.root)
    if a.cmd == "inventory":
        inventory(root, a.json)
        return 0
    return check(root)


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
