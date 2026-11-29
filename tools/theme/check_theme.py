# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""The theme check: raw UI values outside the theme (tools/theme/scan.py, themed categories) per file.

    python3 tools/theme/check_theme.py              the ratchet: every file holds exactly its count in
                                                    tools/theme/baseline.tsv (more = a new raw value, red; fewer = run
                                                    --update to lock the progress in, red until then)
    python3 tools/theme/check_theme.py --update     write the baseline from the tree
    python3 tools/theme/check_theme.py --strict     the end state: no raw value at all outside the theme (STRICT_EXEMPT
                                                    paths are listed but not counted; the ratchet still holds them)
    python3 tools/theme/check_theme.py --file PATH  the raw values of one file with the token that replaces each

Every mode but --update also refuses a numbered scale step of a migrated kind (category step: Type.T22, Weight.MEDIUM,
Space.S24, Radius.R20, Alpha.A50, Color.WHITE_A20) in code outside the theme: a screen takes a role (Theme.Text.X,
Theme.Space.ROW_GAP) or a variant of one; a step is how tokens.json builds the roles.

A value that is data, not look (a stock vendor colour code, a test pattern) carries `// theme: <reason>` on its line.
"""
import argparse
import collections
import json
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import scan  # noqa: E402

ROOT = os.path.abspath(os.path.join(HERE, "..", ".."))
BASELINE = "tools/theme/baseline.tsv"
TOKENS = "tools/theme/tokens.json"
# Paths --strict lists but does not count (prefix -> the reason). The ratchet above still holds their counts, so they
# never gain a raw value. One rule per separately published app, removed when that app moves onto the theme.
STRICT_EXEMPT = {
    "apps/LumenInstaller/": "Lumen OS Live: a separate public app (own repo, export apps/LumenInstaller/public/, its own "
                            "TvFocus copy); it moves onto the theme with its next Live release (owner 2026-11-29)",
}


ROLE_HINT = {"text": "Theme.Text.X", "space": "Theme.Space.ROW_GAP", "radius": "Theme.Radius.CARD",
             "alpha": "Theme.Alpha.SCRIM, Theme.Color.WHITE_<ALPHA ROLE>"}
# the token kinds whose steps code may not name: --file suggests their roles and variants instead
ROLE_ONLY = (("radius", "Radius", "radius"), ("space", "Space", "spacing"), ("alpha", "Alpha", "alpha"))


def exempt(f):
    """The STRICT_EXEMPT reason of a path, None when --strict counts it."""
    return next((why for pre, why in STRICT_EXEMPT.items() if f.startswith(pre)), None)


def counts(root):
    c = collections.Counter()
    hits = [h for h in scan.scan(root) if h[0] in scan.THEMED]
    for h in hits:
        c[h[2]] += 1
    return c, hits


def read_baseline(root):
    out = {}
    path = os.path.join(root, BASELINE)
    if not os.path.exists(path):
        return out
    for line in open(path, encoding="utf-8"):
        line = line.rstrip("\n")
        if not line or line.startswith("#"):
            continue
        n, f = line.split("\t")
        out[f] = int(n)
    return out


def write_baseline(root, c):
    lines = ["# tools/theme/check_theme.py: raw UI values outside the theme, per file (count TAB path). Only shrinks:",
             "# migrate a file to the theme, then `python3 tools/theme/check_theme.py --update`."]
    lines += ["%d\t%s" % (n, f) for f, n in sorted(c.items()) if n]
    with open(os.path.join(root, BASELINE), "w", encoding="utf-8") as fh:
        fh.write("\n".join(lines) + "\n")


# ---------------------------------------------------------------------------------------------- token suggestions
def token_index(root):
    """value -> token name per category, from tokens.json (roles first, then scale steps)."""
    import gen_theme
    tok = json.load(open(os.path.join(root, TOKENS), encoding="utf-8"))
    idx = collections.defaultdict(dict)
    pal = gen_theme.resolve_palette(tok)
    for theme in ("light", "dark"):
        for n, v in pal[theme].items():
            idx["color"].setdefault(scan.norm_color("%08X" % (v & 0xFFFFFFFF)), "Palette.%s (%s)" % (n, theme))
    for name, v, _ in tok["color"]["values"]:
        idx["color"]["#" + v[1:].upper()] = "Theme.Color." + name
    for base in ("WHITE", "BLACK"):
        rgb = tok["color"]["ladders"][base][1:].upper()
        for a in tok["alpha"]["scale"]:
            idx["color"].setdefault("#%02X%s" % (gen_theme.java_round_alpha(a), rgb),
                                    "Theme.Color.%s_%s" % (base, gen_theme.alpha_name(a)))
    for a in tok["alpha"]["scale"]:
        idx["alpha"][scan.norm_num(str(a))] = "Theme.Alpha." + gen_theme.alpha_name(a)
    for key, cls, prefix, cat in (("type", "Type", "T", "text_size"), ("radius", "Radius", "R", "radius"),
                                  ("stroke", "Stroke", "W", "stroke"), ("space", "Space", "S", "spacing"),
                                  ("elevation", "Elevation", "E", "elevation")):
        for v in tok[key]["scale"]:
            idx[cat][scan.norm_num(str(v))] = "Theme.%s.%s%s" % (cls, prefix, gen_theme.num_name(v))
    for key, cls, cat in ROLE_ONLY:
        named = collections.defaultdict(list)
        for r in tok[key]["roles"]:
            if not isinstance(r[1], dict):
                named[scan.norm_num(str(r[1]))].append(r[0])
        for v in tok[key].get("variants", []):
            named[scan.norm_num(str(v[2]))].append(v[0])
        for v in list(idx[cat]):
            names = named.get(v)
            idx[cat][v] = ("a Theme.%s role or variant of %s: %s" % (cls, v, ", ".join("Theme.%s.%s" % (cls, n)
                                                                                   for n in names[:3]))
                           if names else "a new Theme.%s role or variant of %s (tokens.json)" % (cls, v))
    for v in tok["motion"]["ms"]:
        idx["motion"][str(v)] = "Theme.Motion.MS%d" % v
    for name, pts, _ in tok["motion"]["curves"]:
        idx["curve"]["Path(%s)" % ",".join(scan.norm_num(str(x)) for x in pts)] = "Curves." + name
    for name, v, _ in tok["motion"]["scales"]:
        idx["scale"].setdefault(scan.norm_num(str(v)), "Theme.Focus." + name)
    for name, v in tok["type"]["weights"]:
        idx["typeface"]["wght %d" % v] = "Theme.Weight." + name
    for cat in ("spacing", "radius", "elevation", "stroke"):
        idx["dimen"].update(idx[cat])
    return idx


def suggest(idx, cat, val):
    v = val
    for suf, mul in (("dp", 2), ("dip", 2), ("sp", 2), ("px", 1)):
        if isinstance(v, str) and v.endswith(suf) and v[:-len(suf)].replace(".", "").isdigit():
            v = scan.norm_num(str(float(v[:-len(suf)]) * mul))
            break
    if cat == "window":
        return "Overlays.passive / Overlays.passiveFlags" if val.startswith("FLAG_NOT_TOUCH") else "(window flag)"
    t = idx.get(cat, {}).get(v)
    if cat == "curve" and not t:
        return "(no token: add the curve to tokens.json motion.curves)"
    if t:
        return t + ("" if v == val else "  (%s = %s design px)" % (val, v))
    try:
        f = float(v)
    except (TypeError, ValueError):
        return "(no token)"
    near = []
    for k, name in idx.get(cat, {}).items():
        try:
            near.append((abs(float(k) - f), name, k))
        except ValueError:
            pass
    if not near:
        return "(no token)"
    d, name, k = min(near)
    return "%s  (fold %s -> %s, a visible change: list it)" % (name, val, k)


# ---------------------------------------------------------------------------------------------- main
def main(argv=None):
    ap = argparse.ArgumentParser()
    ap.add_argument("--root", default=ROOT)
    g = ap.add_mutually_exclusive_group()
    g.add_argument("--update", action="store_true")
    g.add_argument("--strict", action="store_true")
    g.add_argument("--file")
    a = ap.parse_args(argv)
    root = os.path.abspath(a.root)
    if a.file:
        rel = os.path.relpath(os.path.abspath(a.file), root) if os.path.isabs(a.file) else a.file
        idx = token_index(root)
        hits = [h for h in scan.scan(root, [rel]) if h[0] in scan.THEMED]
        for cat, val, f, line, text in hits:
            print("%s:%d  %-9s %-14s -> %s\n    %s" % (f, line, cat, val, suggest(idx, cat, val), text))
        print("%d raw values in %s" % (len(hits), rel))
        return 0
    c, hits = counts(root)
    total = sum(c.values())
    st = [s for s in scan.steps(root) if not exempt(s[2])]
    for kind, step, f, line, _ in st:
        print("check_theme: %s:%d: %s step %s, take a role or a variant (%s)" % (f, line, kind, step, ROLE_HINT[kind]))
    if st and not a.update:
        print("check_theme: RED, %d numbered steps outside the theme (category step)" % len(st))
        return 1
    if a.update:
        write_baseline(root, c)
        print("check_theme: baseline written, %d raw values in %d files" % (total, len(c)))
        return 0
    if a.strict:
        left = 0
        for f, n in sorted(c.items()):
            if exempt(f):
                print("check_theme: %s: %d raw values, not counted: %s" % (f, n, exempt(f)))
                continue
            left += n
            print("check_theme: %s: %d raw values (--file %s)" % (f, n, f))
        print("check_theme: %s, %d raw values outside the theme (%d more in STRICT_EXEMPT paths)"
              % ("GREEN" if left == 0 else "RED", left, total - left))
        return 0 if left == 0 else 1
    base = read_baseline(root)
    bad = []
    for f in sorted(set(c) | set(base)):
        now, was = c.get(f, 0), base.get(f, 0)
        if now > was:
            bad.append("%s: %d raw values, the baseline allows %d (use the theme: --file %s)" % (f, now, was, f))
        elif now < was:
            bad.append("%s: %d raw values, the baseline still says %d (run --update to lock the progress in)"
                       % (f, now, was))
    for b in bad:
        print("check_theme: " + b)
    btotal = sum(base.values())
    print("check_theme: %s, %d raw values outside the theme in %d files (baseline %d)"
          % ("GREEN" if not bad else "RED", total, len(c), btotal))
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main())
