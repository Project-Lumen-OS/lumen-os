#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""fold_model.py: fold the descriptor files of every model and family folder into one TOML file per folder
(tools/devices/layered.py, "the descriptors of a folder in one TOML file"), and prove the fold.

    python3 fold_model.py ROOT

Folders: devices/<code>/ (device.conf build.conf catalog.conf installer.conf ota.conf cast.conf wallcolor.conf ->
model.toml) and the family folders vendors/<v>/<axis>/<f>/ (<f>.device.conf <f>.build.conf cast.conf wallcolor.conf ->
<f>.toml) and the vendor's own vendors/<v>/<v>.device.conf -> vendors/<v>/<v>.toml. Comments stay as TOML comments in
place; a key=value both kinds of a folder give with the same value is one [facts] key. extends = the folder the
first include= of the folder names (the same chain for every kind: refused otherwise).

The fold is written into ROOT and checked there (to look first, use a copy: git archive HEAD | tar -x -C COPY).
The proof, for every descriptor of the tree before the fold: its own key lines (layered.py --text), its effective
view (layered.text), its include chain (layered.files) and every data file lookup of its folders (layered.find of the
names it had) are the same after the fold. Exit 0 = identical, 1 = a difference (listed), 2 = usage.
"""
import os
import re
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import layered  # noqa: E402

BARE = re.compile(r"^[A-Za-z0-9_-]+$")


def descriptors(root):
    out = []
    for c in sorted(os.listdir(os.path.join(root, "devices"))):
        d = os.path.join("devices", c)
        for k in layered.KINDS:
            if os.path.isfile(os.path.join(root, d, k + ".conf")):
                out.append((d, k, os.path.join(d, k + ".conf")))
    top = os.path.join(root, layered.VENDORS)
    for dp, ds, fs in os.walk(top):
        ds.sort()
        rel = os.path.relpath(dp, root)
        for f in sorted(fs):
            m = re.match(r"^(?:(.+)\.)?(%s)\.conf$" % "|".join(layered.KINDS), f)
            if not m:
                continue
            if layered.conf_name(rel, m.group(2)) != f:
                raise SystemExit("fold: %s/%s does not follow the name rule (%s)" % (rel, f,
                                                                                    layered.conf_name(rel, m.group(2))))
            out.append((rel, m.group(2), os.path.join(rel, f)))
    return out


def q(s):
    if "'" not in s and "\n" not in s and not any(ord(ch) < 32 and ch != "\t" for ch in s):
        return "'%s'" % s
    return '"%s"' % s.replace("\\", "\\\\").replace('"', '\\"').replace("\t", "\\t")


def key(k):
    return k if BARE.match(k) else q(k)


def toml_path(root, folder):
    if folder.startswith("devices" + os.sep) or folder.startswith("devices/"):
        return os.path.join(root, folder, layered.TOML_MODEL)
    return os.path.join(root, folder, os.path.basename(folder) + ".toml")


def parse(root, path):
    """-> (include or None, [(comments, key, value)], trailing comments)"""
    inc, rows, pend = None, [], []
    for ln in open(os.path.join(root, path), encoding="utf-8").read().split("\n"):
        if not ln.strip() or ln.lstrip().startswith("#"):
            pend.append(ln)
            continue
        if "=" not in ln:
            raise SystemExit("fold: %s: not key=value: %r" % (path, ln))
        k, v = ln.split("=", 1)
        if k == layered.INCLUDE:
            if len(v.split()) != 1:
                raise SystemExit("fold: %s: more than one include" % path)
            inc = v
            rows.append((pend, k, v))
        else:
            rows.append((pend, k, v))
        pend = []
    while pend and not pend[-1].strip():
        pend.pop()
    return inc, rows, pend


def fold(root):
    by = {}
    for folder, kind, path in descriptors(root):
        by.setdefault(folder, []).append((kind, path))
    plan = {}
    for folder, kinds in by.items():
        parsed = {k: parse(root, p) for k, p in kinds}
        incs = {k: v[0] for k, v in parsed.items() if v[0]}
        ext = None
        for k in layered.INCLUDED:
            if incs.get(k):
                ext = os.path.dirname(incs[k])
                break
        seen = {}
        for k, (_, rows, _) in parsed.items():
            for _, kk, v in rows:
                if kk is not None:
                    seen.setdefault((kk, v), []).append(k)
        dup = {kv for kv, ks in seen.items() if len(ks) > 1}
        facts = {kk: v for kk, v in dup if sum(1 for a, _ in dup if a == kk) == 1}
        plan[folder] = (kinds, parsed, ext, facts)
    for folder, (kinds, parsed, ext, facts) in plan.items():
        out = ["# %s: the descriptors of this %s (tools/devices/layered.py: one table per kind, read as the old"
               % (os.path.relpath(toml_path(root, folder), root), "model" if folder.startswith("devices") else
                  "family folder"),
               "# key=value files)"]
        if ext:
            out.append("extends = %s" % q(ext))
        if facts:
            out += ["", "[facts]   # given by more than one kind of this folder"]
            out += ["%s = %s" % (key(k), q(v)) for k, v in facts.items()]
        for kind in layered.KINDS:
            if kind not in parsed:
                continue
            inc, rows, tail = parsed[kind]
            out += ["", "[%s]" % kind]
            for pend, k, v in rows:
                out += [c if c.strip() else "" for c in pend]
                if k is None or k == layered.INCLUDE:
                    continue
                out.append("%s = %s" % (key(k), "{ fact = %s }" % q(k) if facts.get(k) == v else q(v)))
            out += [c if c.strip() else "" for c in tail]
        while len(out) > 1 and out[-1] == "":
            out.pop()
        txt = re.sub(r"\n{3,}", "\n\n", "\n".join(out) + "\n")
        open(toml_path(root, folder), "w", encoding="utf-8").write(txt)
        for _, path in kinds:
            os.remove(os.path.join(root, path))
    for folder, (kinds, parsed, ext, facts) in plan.items():   # an include= the extends chain does not give stays
        p = toml_path(root, folder)
        for kind in layered.INCLUDED:
            inc = parsed.get(kind, (None,))[0]
            got = [ln for ln in layered.read_text(os.path.join(root, folder, layered.conf_name(folder, kind))).split("\n")
                   if ln.startswith(layered.INCLUDE + "=")] if inc else []
            if inc and got[:1] != ["%s=%s" % (layered.INCLUDE, inc)]:
                txt = open(p, encoding="utf-8").read()
                h = "\n[%s]\n" % kind
                txt = txt.replace(h, h + "%s = %s   # builds on another family than extends\n" % (layered.INCLUDE, q(inc)),
                                  1)
                open(p, "w", encoding="utf-8").write(txt)
    return plan


def snapshot(root):
    """every descriptor's own text, effective view, include chain and data lookups"""
    snap = {}
    names = set()
    for folder, kind, path in descriptors(root):
        names.add(os.path.basename(path))
    for dp, ds, fs in os.walk(os.path.join(root, "devices")):
        for f in fs:
            if f.endswith((".tsv", ".json", ".txt")):
                names.add(os.path.relpath(os.path.join(dp, f), dp))
    for folder, kind, path in descriptors(root):
        p = os.path.join(root, path)
        own = layered.read_text(p)
        try:
            eff = layered.text(p)
        except layered.LayerError:   # a family file alone ({codename} outside a model): an error before and after
            eff = "ERROR"
        chain = [os.path.relpath(x, root) for x in layered.files(p)]
        finds = {n: (os.path.relpath(layered.find(p, n), root) if layered.find(p, n) else None)
                 for n in sorted(names) if "/" not in n}
        snap[path] = (own, eff, chain, finds)
    return snap


def placed(text):
    """TEXT with its include= line just before its first other key line (where read_text() puts it)."""
    lines = text.split("\n")
    inc = [ln for ln in lines if ln.startswith(layered.INCLUDE + "=")]
    rest = [ln for ln in lines if not ln.startswith(layered.INCLUDE + "=")]
    i = next((n for n, ln in enumerate(rest) if ln.strip() and not ln.lstrip().startswith("#")), len(rest))
    return "\n".join(rest[:i] + inc + rest[i:])


def main(argv):
    if not argv or argv[0].startswith("-"):
        print(__doc__, file=sys.stderr)
        return 2
    root = os.path.abspath(argv[0])
    before = snapshot(root)
    plan = fold(root)
    bad, moved = [], []
    for path, (own, eff, chain, finds) in before.items():
        p = os.path.join(root, path)
        if not layered.exists(p):
            bad.append("%s: gone after the fold" % path)
            continue
        o2 = layered.read_text(p)
        if o2 != own and placed(o2) == placed(own):   # the same text, its include= line before the first key line
            moved.append(path)
        elif o2 != own:
            import difflib
            bad.append("%s: own text differs:\n%s" % (path, "\n".join(list(difflib.unified_diff(
                own.split("\n"), o2.split("\n"), "before", "after", lineterm="", n=1))[:12])))
        try:
            e2 = layered.text(p)
        except layered.LayerError:
            e2 = "ERROR"
        if e2 != eff:
            bad.append("%s: effective view differs" % path)
        c2 = [os.path.relpath(x, root) for x in layered.files(p)]
        if c2 != chain:
            bad.append("%s: include chain %s -> %s" % (path, chain, c2))
        f2 = {n: (os.path.relpath(layered.find(p, n), root) if layered.find(p, n) else None) for n in finds}
        if f2 != finds:
            bad.append("%s: data lookups differ: %s" % (path, {n: (finds[n], f2[n]) for n in finds
                                                                 if finds[n] != f2[n]}))
    nf = sum(len(v[3]) for v in plan.values())
    print("fold: %d descriptors in %d folders -> %d TOML files, %d facts given once instead of twice; %s" % (
        len(before), len(plan), len(plan), nf, "IDENTICAL (own text byte for byte, %d with the include= line moved to "
        "the first key line; effective view, include chain, data lookups)" % len(moved) if not bad else
        "%d DIFFER" % len(bad)))
    for b in bad[:40]:
        print("  " + b)
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
