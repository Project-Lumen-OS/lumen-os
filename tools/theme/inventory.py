# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Inventory of every raw UI value of the Lumen apps (tools/theme/scan.py): counts per category, value, module and
file, and the near-duplicate clusters a theme folds into one token.

    python3 tools/theme/inventory.py [--root GSI] OUT_DIR      writes the design notes and OUT_DIR/inventory.json
"""
import argparse
import collections
import json
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import scan  # noqa: E402

THEMED, REPORTED = scan.THEMED, scan.REPORTED


def module_of(rel):
    p = rel.split("/")
    if p[0] == "tools":
        return "/".join(p[:3])
    if p[1] == "core":
        return "/".join(p[:3])
    if p[1] == "LumenProjector":
        if p[2] == "vendor":
            return "/".join(p[:5])
        if p[2] == "host":
            return "/".join(p[:4])
        return "/".join(p[:3])
    if p[1] == "common":
        return "/".join(p[:3])
    return "/".join(p[:2])


def rgb(c):
    h = c.lstrip("#")
    return int(h[0:2], 16), int(h[2:4], 16), int(h[4:6], 16), int(h[6:8], 16)


def color_clusters(counter, dist=8):
    """Colours whose alpha differs by <= 10/255 and rgb by <= dist per channel: one token candidate each."""
    vals = [v for v in counter if v.startswith("#") and len(v) == 9]
    vals.sort(key=lambda v: -counter[v])
    seen, out = set(), []
    for v in vals:
        if v in seen:
            continue
        a = rgb(v)
        group = [v]
        for w in vals:
            if w == v or w in seen:
                continue
            b = rgb(w)
            if abs(a[0] - b[0]) <= 10 and max(abs(a[i] - b[i]) for i in (1, 2, 3)) <= dist:
                group.append(w)
        if len(group) > 1:
            seen.update(group)
            out.append(group)
    return out


def alpha_families(counter):
    """One rgb at several alphas (white at .82 / .85 / .88): the opacity scale candidates."""
    fam = collections.defaultdict(list)
    for v in counter:
        if v.startswith("#") and len(v) == 9:
            fam[v[3:]].append(v)
    return {k: sorted(vs) for k, vs in fam.items() if len(vs) > 2}


def num(v):
    s = str(v)
    for suf in ("dp", "dip", "sp", "px"):
        if s.endswith(suf):
            s = s[:-len(suf)]
    if s.startswith("a"):
        s = s[1:]
    try:
        return float(s)
    except ValueError:
        return None


def number_clusters(counter, rel=0.07, absol=1.0):
    """Values within 7 % or 1 unit of a more used one (23 / 24 / 25 radii): one token candidate each."""
    vals = [(v, f) for v, f in ((v, num(v)) for v in counter) if f is not None and f > 0]
    vals.sort(key=lambda t: (-counter[t[0]], t[1]))
    seen, out = set(), []
    for v, f in vals:
        if v in seen:
            continue
        group = [v]
        for w, g in vals:
            if w == v or w in seen:
                continue
            tol = max(absol, rel * f) if f >= 4 else 0.02 + rel * f   # alphas, scales, curve points: 0.02 + 7 %
            if abs(f - g) <= tol and _unit(v) == _unit(w):
                group.append(w)
        if len(group) > 1:
            seen.update(group)
            out.append(group)
    return out


def _unit(v):
    s = str(v)
    for suf in ("dp", "dip", "sp", "px"):
        if s.endswith(suf):
            return suf
    return ""


def build(root):
    hits = scan.scan(root)
    files = scan.files(root)
    by_cat = collections.defaultdict(collections.Counter)
    where = collections.defaultdict(lambda: collections.defaultdict(collections.Counter))
    per_file = collections.defaultdict(collections.Counter)
    per_mod = collections.defaultdict(collections.Counter)
    for cat, val, rel, line, text in hits:
        by_cat[cat][val] += 1
        where[cat][val][rel] += 1
        per_file[rel][cat] += 1
        per_mod[module_of(rel)][cat] += 1
    data = {
        "files_scanned": len(files),
        "hits": len(hits),
        "themed_hits": sum(1 for h in hits if h[0] in THEMED),
        "per_category": {c: {"hits": sum(by_cat[c].values()), "distinct": len(by_cat[c])} for c in THEMED + REPORTED},
        "values": {c: [{"value": v, "count": n, "files": dict(where[c][v].most_common())}
                       for v, n in by_cat[c].most_common()] for c in THEMED + REPORTED},
        "per_module": {m: dict(c) for m, c in sorted(per_mod.items())},
        "per_file": {f: dict(c) for f, c in sorted(per_file.items())},
        "clusters": {
            "color": color_clusters(by_cat["color"]),
            "alpha_families": alpha_families(by_cat["color"]),
            **{c: number_clusters(by_cat[c]) for c in ("text_size", "radius", "stroke", "spacing", "elevation",
                                                      "motion", "scale", "alpha")},
        },
        "hits_list": [list(h) for h in hits],
    }
    return data


def md(data):
    L = []
    w = L.append
    w("# Lumen UI inventory (raw values outside the theme)")
    w("")
    w("Generated by `tools/theme/inventory.py` (scanner `tools/theme/scan.py`, the same one `tools/theme/check_theme.py`")
    w("counts). Scope: every Java file and resource XML under `apps/` and `tools/base_patch/` except tests, build output,")
    w("translations and the theme itself. `size` = geometry through px()/dp() that no style call claimed (reported, not a")
    w("theme value by itself); `icon_color` = colours inside vector drawables (reported).")
    w("")
    w("Files scanned: %d. Hits: %d, of them themed categories: %d." % (data["files_scanned"], data["hits"],
                                                                   data["themed_hits"]))
    w("")
    w("| category | hits | distinct values |")
    w("|---|---:|---:|")
    for c, v in data["per_category"].items():
        w("| %s | %d | %d |" % (c, v["hits"], v["distinct"]))
    w("")
    w("## Per module (themed categories)")
    w("")
    w("| module | total | " + " | ".join(THEMED) + " |")
    w("|---|---:|" + "---:|" * len(THEMED))
    rows = []
    for m, c in data["per_module"].items():
        tot = sum(c.get(k, 0) for k in THEMED)
        rows.append((tot, m, c))
    for tot, m, c in sorted(rows, key=lambda r: (-r[0], r[1])):
        if tot == 0:
            continue
        w("| %s | %d | %s |" % (m, tot, " | ".join(str(c.get(k, 0)) for k in THEMED)))
    w("")
    w("## Near-duplicate clusters (one token each)")
    w("")
    vals = {c: {d["value"]: d["count"] for d in data["values"][c]} for c in data["values"]}
    for c, groups in data["clusters"].items():
        if c == "alpha_families":
            continue
        if not groups:
            continue
        w("### %s" % c)
        w("")
        for g in groups[:60]:
            w("- " + ", ".join("%s (%d)" % (v, vals[c if c != "alpha_families" else "color"].get(v, 0)) for v in g))
        if len(groups) > 60:
            w("- ... %d more clusters in inventory.json" % (len(groups) - 60))
        w("")
    w("### one rgb at three or more alphas (opacity scale candidates)")
    w("")
    for k, vs in sorted(data["clusters"]["alpha_families"].items(), key=lambda kv: -len(kv[1]))[:30]:
        w("- #..%s: %s" % (k, ", ".join("%s (%.2f, %d)" % (v, int(v[1:3], 16) / 255.0, vals["color"].get(v, 0))
                                         for v in vs)))
    w("")
    w("## Top values per category")
    for c in THEMED + REPORTED:
        w("")
        w("### %s" % c)
        w("")
        w("| value | count | files | top file |")
        w("|---|---:|---:|---|")
        for d in data["values"][c][:40]:
            top = next(iter(d["files"]))
            w("| `%s` | %d | %d | %s |" % (d["value"], d["count"], len(d["files"]), top))
        if len(data["values"][c]) > 40:
            w("| ... | | | %d more values in inventory.json |" % (len(data["values"][c]) - 40))
    w("")
    w("## Files with the most themed literals")
    w("")
    w("| file | themed | by category |")
    w("|---|---:|---|")
    fr = []
    for f, c in data["per_file"].items():
        tot = sum(c.get(k, 0) for k in THEMED)
        if tot:
            fr.append((tot, f, c))
    for tot, f, c in sorted(fr, key=lambda r: (-r[0], r[1]))[:80]:
        w("| %s | %d | %s |" % (f, tot, ", ".join("%s %d" % (k, c[k]) for k in THEMED if c.get(k))))
    w("")
    return "\n".join(L) + "\n"


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--root", default=os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", ".."))
    ap.add_argument("out")
    a = ap.parse_args()
    root = os.path.abspath(a.root)
    data = build(root)
    os.makedirs(a.out, exist_ok=True)
    with open(os.path.join(a.out, "inventory.json"), "w") as f:
        json.dump(data, f, indent=1, sort_keys=False)
    with open(os.path.join(a.out, "INVENTORY.md"), "w") as f:
        f.write(md(data))
    print("inventory: %d files, %d hits (%d themed) -> %s" % (data["files_scanned"], data["hits"], data["themed_hits"],
                                                            a.out))


if __name__ == "__main__":
    main()
