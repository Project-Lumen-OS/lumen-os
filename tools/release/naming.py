#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""The one place that names a GitHub release of Project-Lumen-OS/lumen-os (rules: tools/release/README.md "Naming").

    python3 tools/release/naming.py CODENAME VERSION      TITLE='...' and TAG='...' (shell: eval "$(...)")
    python3 tools/release/naming.py --channel CODENAME..  TITLE of an update channel release
    python3 tools/release/naming.py --slug "NAME" [CODE]  the tag slug a NEW model gets from its name
    python3 tools/release/naming.py --of-tag TAG          CODENAME VERSION of a published tag (old slugs too); exit 1
                                                          when no model's
    python3 tools/release/naming.py --line CODENAME       the model's tags among the tag names on stdin (`gh release
                                                          list --json tagName -q '.[].tagName'`), newest version first,
                                                          old slugs included: the previous build of a line

Title:  Lumen OS <version> · <Model> (<codes>)[ · Live]    (Live: the model has no install or update path, or wave.tsv gives
        this version out as Lumen OS Live alone)
Tag:    <slug>-<version>, the slug from devices/<c>/catalog.conf tag=, the pattern the Installer catalog matches.
        A model whose slug changed keeps its old tags as catalog.conf tags_before= (its published releases are never
        re-tagged): every reader of a published tag takes tag_patterns(), a new release takes tag().
Every input is registry data (devices/<c>/device.conf name, models, ota_engine and catalog.conf): no model is named here.
The registry (model.toml): [device] name is the name users see (no CJK), the slug is the [catalog] tag's (a [facts] slug
when the build table names it too, var.TAGP), never a bare model code; test/naming_test.py guards both.
"""
import os
import re
import sys

G = os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", ".."))
sys.path[:0] = [os.path.join(G, "tools", "devices")]
import devices  # noqa: E402

DOT = " \u00b7 "
VERSION = r"\d+\.\d+\.\d+(?:-(?:beta|rc)\d+)?"


def model_name(d, code=None):
    """registry name without the vendor and without a trailing model code: 'XGIMI RS30 Ultra G0114' -> 'RS30 Ultra';
    with a code, that code's own name (device.conf model_names) when it has one"""
    n = re.sub(r"^XGIMI\s+", "", devices.own_names(d).get(code) or d["name"])
    return re.sub(r"\s*\(?\b[A-Z]\d{4}\)?$", "", n).strip()


def groups(d, codes=None):
    """[(name, [codes])] of an entry's model codes (all, or those of codes) by the name users see, in registry order"""
    out = {}
    for m in d["models"]:
        if codes is None or m in codes:
            out.setdefault(model_name(d, m), []).append(m)
    return list(out.items())


def label(d):
    return ", ".join("%s (%s)" % (n, ", ".join(ms)) for n, ms in groups(d))


def brand_label(d, code=None):
    """the name with the maker and the codes, as every page shows a model: 'XGIMI RS30 Pro Flagship (G0171)',
    'XGIMI Z9X HB (G0130, G0148), XGIMI Z9X Flagship (G0118)'; with a code, that code's own name and the code only"""
    maker = d["name"].split()[0]
    return ", ".join("%s (%s)" % (n if n.split()[0] == maker else maker + " " + n, ", ".join(ms))
                     for n, ms in groups(d, None if code is None else {code}))


def live_only(d):
    return d.get("ota_engine", "none") == "none"


WAVE = os.path.join(G, "tools", "release", "wave.tsv")
WAVE_COLUMNS = ("model", "last", "day", "next", "way", "group", "decision")


def wave(path=None):
    """{codename: row} of wave.tsv (its header has the columns), in the order of the file"""
    out = {}
    with open(path or WAVE, encoding="utf-8") as f:
        for n, line in enumerate(f, 1):
            line = line.rstrip("\n")
            if not line or line.startswith("#"):
                continue
            v = line.split("\t")
            if len(v) != len(WAVE_COLUMNS) or not all(v) or v[0] in out or v[4] not in ("ota", "live"):
                raise SystemExit("%s:%d: %s, each model once, way ota or live" % (path or WAVE, n, " ".join(WAVE_COLUMNS)))
            out[v[0]] = dict(zip(WAVE_COLUMNS, v))
    return out


def live_version(codename, version):
    """wave.tsv gives this version of the model out as Lumen OS Live alone"""
    r = wave().get(codename)
    return bool(r) and r["next"] == version and r["way"] == "live"


def tag_pattern(codename):
    """devices/<c>/catalog.conf tag=, e.g. 'z9x-hb-{version}'"""
    p = os.path.join(G, "devices", codename, "catalog.conf")
    for line in devices.layered.open_text(p):
        k, _, v = line.partition("=")
        if k.strip() == "tag":
            return v.strip()
    raise SystemExit("%s: no tag= line" % p)


def tag_patterns(codename):
    """every tag pattern of the model, the current one first: catalog.conf tag= and its tags_before= (old slugs)"""
    p = os.path.join(G, "devices", codename, "catalog.conf")
    before = []
    for line in devices.layered.open_text(p):
        k, _, v = line.partition("=")
        if k.strip() == "tags_before":
            before = v.split()
    return [tag_pattern(codename)] + before


def slug_of(codename):
    """the slug of the model's new releases: 'rs30ultramax' for g0115"""
    return tag_pattern(codename).split("-{version}")[0]


def tag(codename, version):
    if not re.fullmatch(VERSION, version):
        raise SystemExit("version %r is not x.y.z or x.y.z-betaN" % version)
    return tag_pattern(codename).replace("{version}", version)


def title(codename, version):
    d = devices.get(G, codename)
    return "Lumen OS %s%s%s%s" % (version, DOT, label(d), DOT + "Live" if live_only(d) or live_version(codename, version) else "")


def channel_title(codenames):
    return "Lumen OS updates" + DOT + ", ".join(label(devices.get(G, c)) for c in codenames)


def slug(name, code=None, taken=()):
    """the tag slug of a NEW model: 'XGIMI RS 20 Pro' -> 'rs20pro'; a slug another model already has gets -<code>"""
    s = re.sub(r"[^a-z0-9]", "", re.sub(r"^xgimi\s+", "", name.lower()))
    if s in taken:
        if not code:
            raise SystemExit("slug %s is taken: give the model code" % s)
        s += "-" + code.lower()
    return s


def taken_slugs():
    """every slug a model has or had: a slug once published is never another model's"""
    out = set()
    for c in devices.load(G):
        if devices.layered.exists(os.path.join(G, "devices", c, "catalog.conf")):
            out.update(t.split("-{version}")[0] for t in tag_patterns(c))
    return out


def of_tag(t):
    """(codename, version) of a published tag under the model's current or an old slug, the longest slug first
    (rs30ultra before rs30); None if no model's"""
    best = None
    for c in devices.load(G):
        if not devices.layered.exists(os.path.join(G, "devices", c, "catalog.conf")):
            continue
        for p in tag_patterns(c):
            m = re.fullmatch(re.escape(p).replace(re.escape("{version}"), "(%s)" % VERSION), t)
            if m and (best is None or len(p) > best[2]):
                best = (c, m.group(1), len(p))
    return best[:2] if best else None


def version_key(v):
    """1.0.10-beta3 < 1.0.10-rc1 < 1.0.10 < 1.0.11-beta1"""
    m = re.fullmatch(r"(\d+)\.(\d+)\.(\d+)(?:-(beta|rc)(\d+))?", v)
    a, b, c, pre, n = m.groups()
    return (int(a), int(b), int(c), {"beta": 0, "rc": 1, None: 2}[pre], int(n or 0))


def line(codename, tags):
    """the model's tags among TAGS (current and old slugs), newest version first"""
    mine = [(version_key(o[1]), t) for t in tags for o in [of_tag(t.strip())] if o and o[0] == codename]
    return [t.strip() for _, t in sorted(mine, reverse=True)]


def main(argv):
    if not argv or argv[0] in ("-h", "--help"):
        print(__doc__, file=sys.stderr)
        return 2
    if argv[0] == "--channel":
        print(channel_title(argv[1:]))
    elif argv[0] == "--of-tag":
        o = of_tag(argv[1])
        if not o:
            return 1
        print("%s %s" % o)
    elif argv[0] == "--line":
        print("\n".join(line(argv[1], sys.stdin.read().split())))
    elif argv[0] == "--slug":
        print(slug(argv[1], argv[2] if len(argv) > 2 else None, taken_slugs()))
    else:
        print("TITLE='%s'\nTAG='%s'" % (title(argv[0], argv[1]).replace("'", "'\\''"), tag(argv[0], argv[1])))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
