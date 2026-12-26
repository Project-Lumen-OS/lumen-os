# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""The theme check: no raw UI value (a colour, a text size, a radius, a duration, tools/theme/scan.py) outside the theme.
A screen with a number of its own looks different from the others and stays as it is when the look changes, and no test of
the screen itself can tell, so the check reads the text.

    python3 tools/theme/check_theme.py              every raw value, exit 1 with one
    python3 tools/theme/check_theme.py --file PATH  the raw values of one file with the token that replaces each

It also refuses a weight alone (Weight.MEDIUM) in code outside the theme: a screen takes a text role (Theme.Text.X),
which has its weight.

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
TOKENS = "tools/theme/tokens.json"

# the token kinds whose steps code may not name: --file suggests their roles and variants instead
ROLE_ONLY = (("radius", "Radius", "radius"), ("space", "Space", "spacing"), ("alpha", "Alpha", "alpha"))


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
    for base, name, a in gen_theme.ladder_names(tok):
        rgb = tok["color"]["ladders"][base][1:].upper()
        idx["color"].setdefault("#%02X%s" % (gen_theme.java_round_alpha(a), rgb), "Theme.Color.%s_%s" % (base, name))
    for name, _, st, _ in gen_theme.text_styles(tok):
        idx["text_size"].setdefault(scan.norm_num(str(st.size)), "Theme.Text.%s or another text role of this size" % name)
    for a in tok["alpha"]["scale"]:
        idx["alpha"][scan.norm_num(str(a))] = "Theme.Alpha." + gen_theme.alpha_name(a)
    for key, cls, prefix, cat in (("radius", "Radius", "R", "radius"),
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
    ap.add_argument("--file")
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
    bad = ["%s:%d: %s %s outside the theme (--file %s names its token)" % (f, line, cat, val, f)
           for cat, val, f, line, _ in scan.scan(root) if cat in scan.THEMED]
    bad += ["%s:%d: %s alone, take a text role (Theme.Text.X)" % (f, line, weight) for weight, f, line in scan.weights(root)]
    for b in bad:
        print("check_theme: " + b)
    print("check_theme: " + ("RED, %d values outside the theme" % len(bad) if bad else "GREEN"))
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main())
