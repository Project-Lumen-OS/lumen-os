#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""layered.py: the family files of the device descriptors (devices/README.md, "Family files").

A model's devices/<codename>/build.conf or device.conf may name, on its first key line, the family file it builds on:

    include=vendors/<vendor>/lines/x50/x50.build.conf

A family file has the same key=value format and may itself include a wider family file. The model's descriptor is
then: every key of the family files (the widest first, in their file order), then the model's own keys. A model key
that the family gives too replaces the family value in its place; the same value again is an error (a pointless copy:
drop the line). In a family file "{codename}" stands for the codename of the model that includes it (the codename=
key of the model file), so a path such as devices/{codename}/certs/platform.x509.pem is one family line.

The parsers of both formats (tools/build/recipe.py parse_conf, tools/devices/devices.py parse) read a descriptor only
through lines() and put(), and every other reader uses them or this command line:

    python3 layered.py FILE            the effective key=value lines of FILE, family keys resolved (exit 1 on an error)
    python3 layered.py --files FILE    FILE and every family file it includes, one path per line
    python3 layered.py --sources FILE  the files that hold them (a descriptor file, else its folder's TOML: what a build
                                       stages)
    python3 layered.py --text FILE     FILE's own key=value text (the file, else its table of the folder's TOML)
    python3 layered.py --typed FILE    the keys of a typed kind (TYPES: devices/<code>/base.conf = [base]) with their
                                       defaults, checked (exit 1 on an unknown, missing or bad key)
    python3 layered.py --exists FILE   exit 0 when FILE or its table exists
    python3 layered.py --unfold FILE   write FILE's own text to FILE when only its table holds it (a test's scratch copy)
    python3 layered.py --find FILE NAME   the data file NAME of FILE's model: its own, else its nearest family's
    python3 layered.py --members ROOT FAMILY   the models of the family folder FAMILY in the tree ROOT (test model lists)
    python3 layered.py --family ROOT FAMILY    the folder of the family FAMILY in the tree ROOT (relative to ROOT)
    python3 layered.py --resolve ROOT NAME     the registry folder NAME means in the tree ROOT: NAME itself, or the model
                                               code devices/ALIASES.tsv gives an old registry name (horse_popular)

An include is a path relative to the tree (the source tree); in a flat folder of staged inputs (<remote_dir>/in on the build host)
it is the file of the same name next to FILE.

Family files live in the vendor layer, one folder per family named by its axis:
vendors/<vendor>/platforms/<soc>, lines/<line>, hal-tables/<library>, firmware/<package>, each with its files named
after the folder (<family>.device.conf, .build.conf, .menu.json); the vendor's own widest file is
vendors/<vendor>/<vendor>.device.conf. A family is named by its folder name, unique over the axes.
"""
import os
import sys

INCLUDE = "include"
TEMPLATE = "{codename}"
# old registry names (the stock codenames the folders had before they took the model code) -> model code: kits and
# builders that still say goat_elegant keep working; one row per name, OLD<TAB>CODE, '#' comments
ALIASES = os.path.join("devices", "ALIASES.tsv")
# the vendor layer: vendors/<vendor>/<axis>/<family>/ (the family folders of the include chains)
VENDORS = "vendors"
AXES = ("platforms", "lines", "hal-tables", "firmware")


class LayerError(Exception):
    pass


def _root_of(path):
    """The tree of a descriptor under <tree>/devices/ or <tree>/vendors/, else None (a flat folder of staged inputs)."""
    d = os.path.dirname(os.path.abspath(path))
    while d != os.path.dirname(d):
        if os.path.basename(d) in ("devices", VENDORS):
            return os.path.dirname(d)
        d = os.path.dirname(d)
    return None


def locate(path, inc):
    """The file an include= line of PATH names: <tree>/<inc>, else <dir of PATH>/<basename of inc> (staged inputs)."""
    root = _root_of(path)
    if root and exists(os.path.join(root, inc)):
        return os.path.join(root, inc)
    flat = os.path.join(os.path.dirname(os.path.abspath(path)), os.path.basename(inc))
    if exists(flat):
        return flat
    raise LayerError("%s: include %s not found" % (path, inc))


def _raw(path):
    with open_text(path) as f:
        return [(path, n, line.rstrip("\n")) for n, line in enumerate(f, 1)]


# ------------------------------------------------------------------ the descriptors of a folder in one TOML file
# A model folder (devices/<code>/) keeps its descriptors in model.toml, a family folder (vendors/<v>/<axis>/<f>/) in
# <f>.toml: one table per descriptor kind ([device], [build], [catalog], [installer], [ota], [cast], [wallcolor],
# [base]), each key the descriptor key, each value its text (a fact both kinds give is one [facts] key, written
# {fact = "k"} where it is used); extends = the folder whose layer it builds on (its chain gives each kind's include=,
# the nearest folder that has the kind); a kind that builds on another family keeps its own include key.
# Every reader still names the old file (devices/<code>/build.conf, <family>.build.conf, a family's cast.conf): when
# that file does not exist, read_text() gives the same key=value text from the TOML (the include= line from the
# extends chain: the nearest folder that has the kind), so the effective view of every model stays what it was.
TOML_MODEL = "model.toml"
KINDS = ("device", "build", "catalog", "installer", "ota", "cast", "wallcolor", "base")
INCLUDED = ("device", "build")   # the kinds whose files build on a family file (include=)

# ------------------------------------------------------------------ typed kinds
# The keys of a typed kind and their types: typed(PATH) gives the effective keys of such a descriptor checked here (an
# unknown key, a missing required key or a value not of its type is a LayerError) with the defaults filled in.
# Each key: (the regex its whole value must match, its default: None = required, "@key" = the value of that key).
_WORD = r"[A-Za-z0-9_.-]+"
_WORDS = r"%s(?: %s)*" % (_WORD, _WORD)
_COUNT = r"[1-9][0-9]*"
TYPES = {
    # [base]: the LineageOS base build of a model (build-logic/base/base.sh). The system build makes the base
    # system image; the optional lib build rebuilds single modules the image swaps in (lib_targets).
    "base": {
        "product": (_WORD, None),                              # breakfast target (gsi_tv_arm64, gsi_tv_arm)
        "targets": (_WORDS, None),                             # m targets of the system build
        "patches": ("(?:%s)?" % _WORDS, None),                 # lineage/patches/<set> folders laid over the tree
        "dexpreopt": ("boot-and-system-server|none", None),    # WITH_DEXPREOPT + ..._BOOT_IMG_AND_SYSTEM_SERVER_ONLY
        "uffd_gc": ("(?:true|false)?", None),                  # OVERRIDE_ENABLE_UFFD_GC, empty = the GSI default
        "out": ("tree|separate", None),                        # tree: <tree>/out, separate: a read-only tree, /out
        "attempts": (_COUNT, None),                            # build attempts (a step failing twice stops)
        "jobs": (_COUNT, None),                                # m -j default (JOBS overrides it)
        "lib_targets": ("(?:%s)?" % _WORDS, ""),               # modules of the lib build (empty: none)
        "lib_patches": ("(?:%s)?" % _WORDS, "@patches"),
        "lib_dexpreopt": ("boot-and-system-server|none", "@dexpreopt"),
        "lib_uffd_gc": ("(?:true|false)?", "@uffd_gc"),
        "lib_out": ("tree|separate", "@out"),
        "lib_attempts": (_COUNT, "1"),
        "lib_jobs": (_COUNT, "@jobs"),
    },
}


def _toml_load(p, _cache={}):
    import tomllib
    st = os.stat(p)
    k = (os.path.abspath(p), st.st_mtime_ns, st.st_size)
    if k not in _cache:
        with open(p, "rb") as f:
            _cache[k] = tomllib.load(f)
    return _cache[k]


def toml_of(path):
    """(the TOML file, kind) that holds the descriptor PATH (<dir>/<kind>.conf or <dir>/<family>.<kind>.conf), or
    None. A flat folder of staged inputs holds model.toml and <family>.toml side by side."""
    d, b = os.path.split(os.path.abspath(path))
    if not b.endswith(".conf"):
        return None
    stem = b[:-len(".conf")]
    fam, _, kind = stem.rpartition(".")
    if kind not in KINDS:
        return None
    # a family folder's plain <kind>.conf is only a data file kind (cast, wallcolor): its device and build files are
    # <family>.<kind>.conf
    cands = [os.path.join(d, fam + ".toml")] if fam else [os.path.join(d, TOML_MODEL)] + (
        [os.path.join(d, os.path.basename(d) + ".toml")] if kind not in INCLUDED else [])
    for t in cands:
        if os.path.isfile(t) and isinstance(_toml_load(t).get(kind), dict):
            return t, kind
    return None


def conf_name(folder_rel, kind):
    """The descriptor file name of KIND in a folder: <kind>.conf in devices/, <family>.<kind>.conf in a family folder
    for the included kinds (a family's cast.conf and wallcolor.conf are data files found by find())."""
    rel = folder_rel.replace(os.sep, "/")
    if rel.startswith(VENDORS + "/") and kind in INCLUDED:
        return "%s.%s.conf" % (rel.rstrip("/").split("/")[-1], kind)
    return kind + ".conf"


def _value(data, v):
    """a key's text: a {fact = "k"} value is that [facts] key, {fact = "k", suffix = "S"} the fact followed by S (the
    catalog tag {fact = "slug", suffix = "-{version}"} of a model whose build table also names its slug)"""
    if isinstance(v, dict) and "fact" in v:
        if set(v) - {"fact", "suffix"}:
            raise LayerError("a fact value takes only fact and suffix: %r" % (v,))
        return str(data.get("facts", {})[v["fact"]]) + str(v.get("suffix", ""))
    return str(v)


def _section(t, kind):
    """The lines of the table [KIND] of the TOML file T as written (comments and blank lines in place), without the
    blank lines that end it."""
    out, on = [], False
    with open(t, encoding="utf-8") as f:
        for line in f.read().split("\n"):
            s = line.strip()
            if s.startswith("[") and not s.startswith("[["):
                on = s.split("]")[0] == "[" + kind
                continue
            if on:
                out.append(line)
    while out and not out[-1].strip():
        out.pop()
    return out


def _virtual_text(path):
    """The old file's text from its TOML table: its comments and blank lines in place, each key=value line, and the
    include= line (from the extends chain) before the first key line."""
    hit = toml_of(path)
    if not hit:
        raise FileNotFoundError(path)
    t, kind = hit
    data = _toml_load(t)
    out = []
    ext = data.get("extends")
    if kind in INCLUDED and ext and INCLUDE not in data[kind]:   # an own include= key: this kind builds elsewhere
        root = _root_of(path)
        chain = [ext] if isinstance(ext, str) else list(ext)
        while chain:
            rel = chain.pop(0)
            fam = os.path.basename(rel.rstrip("/"))
            p = os.path.join(root, rel, fam + ".toml") if root else os.path.join(os.path.dirname(t), fam + ".toml")
            if not os.path.isfile(p):
                raise LayerError("%s: extends %s: no %s" % (t, rel, os.path.basename(p)))
            if isinstance(_toml_load(p).get(kind), dict):
                out.append("%s=%s/%s" % (INCLUDE, rel.rstrip("/"), conf_name(rel, kind)))
                break
            nxt = _toml_load(p).get("extends")
            chain = ([nxt] if isinstance(nxt, str) else list(nxt or [])) + chain
    inc, out, keys = out, [], iter(data[kind].items())
    for line in _section(t, kind):
        if not line.strip() or line.lstrip().startswith("#"):
            out.append(line)
            continue
        k, v = next(keys)
        out += inc + ["%s=%s" % (k, _value(data, v))]
        inc = []
    return "".join(x + "\n" for x in out + inc)


def _virtual(path):
    import io
    return io.StringIO(_virtual_text(path))


def read_text(path):
    """The text of a descriptor file: the file itself, else its kind's table of the folder's TOML as key=value lines."""
    if os.path.isfile(path):
        with open(path, encoding="utf-8") as f:
            return f.read()
    return _virtual_text(path)


def exists(path):
    """A descriptor file or its kind's table in the folder's TOML exists."""
    return os.path.isfile(path) or toml_of(path) is not None


def open_text(path):
    """A descriptor as an open text file (with, iteration): the file itself, else read_text() of its TOML table."""
    return open(path, encoding="utf-8") if os.path.isfile(path) else _virtual(path)


def glob(pattern):
    """The descriptors a pattern <dir>/*/<name>.conf means (devices/*/build.conf): every <dir>/<x>/<name>.conf that
    exists as a file or a TOML table, sorted, as glob.glob gave them when every descriptor was a file."""
    import glob as _glob
    head, name = os.path.split(pattern)
    return sorted(p for p in (os.path.join(d, name) for d in _glob.glob(head) if os.path.isdir(d)) if exists(p))


def drop(path):
    """Remove a descriptor from a test's scratch copy of the tree: its file, else its table of the folder's TOML."""
    if os.path.isfile(path):
        os.remove(path)
        return
    t, kind = toml_of(path) or (None, None)
    if t is None:
        raise FileNotFoundError(path)
    out, skip = [], False
    for line in open(t, encoding="utf-8").read().split("\n"):
        s = line.strip()
        if s.startswith("[") and not s.startswith("[["):
            skip = s.split("]")[0] == "[" + kind
        if not skip:
            out.append(line)
    with open(t, "w", encoding="utf-8") as f:
        f.write("\n".join(out))


def unfold(path):
    """Write a descriptor's own key=value text to its old file name when only its TOML table holds it, so that a test
    can edit one kind of a model in a scratch copy of the tree as text (the file wins over the TOML table)."""
    if not os.path.isfile(path):
        text = _virtual_text(path)
        with open(path, "w", encoding="utf-8") as f:
            f.write(text)
    return path


def _codename(rows):
    for _, _, line in rows:
        if line.startswith("codename="):
            return line.split("=", 1)[1].strip()
    return None


def lines(path, _seen=None, _codename_of=None):
    """-> [(file, line number, text)] of PATH with its include= line replaced by the included file's lines (its own
    includes first), "{codename}" in family lines replaced by the codename of the model file. LayerError on a missing
    include, a cycle, an include that is not the first key line or a family file that gives codename=."""
    seen = list(_seen or [])
    if os.path.abspath(path) in seen:
        raise LayerError("include cycle: %s" % " -> ".join(seen + [os.path.abspath(path)]))
    seen.append(os.path.abspath(path))
    rows = _raw(path)
    code = _codename_of or _codename(rows)
    out, keys = [], 0
    for src, n, line in rows:
        s = line.strip()
        if not s or line.lstrip().startswith("#"):
            out.append((src, n, line))
            continue
        keys += 1
        if line.startswith(INCLUDE + "="):
            if keys != 1:
                raise LayerError("%s:%d: include= must be the first key line" % (src, n))
            for inc in line.split("=", 1)[1].split():
                fam = lines(locate(path, inc), seen, code)
                if any(t.startswith("codename=") for _, _, t in fam):
                    raise LayerError("%s: a family file gives no codename=" % inc)
                out += fam
            continue
        if _seen is not None:
            if TEMPLATE in line and not code:
                raise LayerError("%s:%d: %s outside a model's include" % (src, n, TEMPLATE))
            line = line.replace(TEMPLATE, code or TEMPLATE)
        out.append((src, n, line))
    return out


def files(path, _seen=None):
    """PATH and every file it includes (the widest family last)."""
    out = [path]
    for src, n, line in _raw(path):
        if line.startswith(INCLUDE + "="):
            for inc in line.split("=", 1)[1].split():
                out += files(locate(path, inc))
    return out


def walked(path):
    """The TOML files of the extends chain that read_text(PATH) opens to find the nearest folder with PATH's kind: each
    one up to that folder's, the whole chain when none has the kind (a model whose family keeps no build table)."""
    hit = None if os.path.isfile(path) else toml_of(path)
    if not hit:
        return []
    t, kind = hit
    data = _toml_load(t)
    ext = data.get("extends")
    if kind not in INCLUDED or not ext or INCLUDE in data[kind]:
        return []
    root, out = _root_of(path), []
    chain = [ext] if isinstance(ext, str) else list(ext)
    while chain:
        rel = chain.pop(0)
        fam = os.path.basename(rel.rstrip("/"))
        p = os.path.join(root, rel, fam + ".toml") if root else os.path.join(os.path.dirname(t), fam + ".toml")
        if not os.path.isfile(p):
            break
        out.append(p)
        if isinstance(_toml_load(p).get(kind), dict):
            break
        nxt = _toml_load(p).get("extends")
        chain = ([nxt] if isinstance(nxt, str) else list(nxt or [])) + chain
    return out


def sources(path):
    """The files that hold PATH and every file it includes: each descriptor file itself, else its folder's TOML, and
    every TOML of the extends chain that reading it opens (what a build stages: a flat folder of staged inputs needs
    them all)."""
    out = []
    for p in files(path):
        hit = None if os.path.isfile(p) else toml_of(p)
        for q in [hit[0] if hit else p] + walked(p):
            if q not in out:
                out.append(q)
    return out


def dirs(path):
    """The folder of a descriptor and of each family file it includes, nearest first: where a model's data and app
    recipes are looked up (its own file wins, then its family's)."""
    out = []
    for p in files(path):
        d = os.path.dirname(os.path.abspath(p))
        if d not in out:
            out.append(d)
    return out


def find(path, name):
    """NAME (a relative path) in the folder of the descriptor PATH, else in the nearest family folder that has it:
    a model's data file (signal.tsv, audio/chip_volume.tsv ...) that its family shares. None when no folder has it."""
    for d in dirs(path):
        if os.path.isfile(os.path.join(d, name)) or name.endswith(".conf") and exists(os.path.join(d, name)):
            return os.path.join(d, name)
    return None


def put(out, origin, key, value, src, n, errs):
    """Store KEY=VALUE read at SRC:N into OUT ({key: value}, file order kept); ORIGIN maps each key to the file that
    gave it. A key twice in one file is an error, a later file replaces an earlier file's value in place, unless the
    value is the same (an error: the line repeats its family file)."""
    if key in out:
        if origin[key] == src:
            errs.append("%s:%d: %s given twice" % (src, n, key))
            return
        if out[key] == value:
            errs.append("%s:%d: %s repeats the value of %s (drop the line)" % (src, n, key, origin[key]))
            return
    out[key] = value
    origin[key] = src


def effective(path):
    """{key: value} of a descriptor with its family files (no key checks: the format's parser does those)."""
    out, origin, errs = {}, {}, []
    for src, n, line in lines(path):
        if not line.strip() or line.lstrip().startswith("#") or "=" not in line:
            continue
        k, v = line.split("=", 1)
        put(out, origin, k.strip(), v.strip(), src, n, errs)
    if errs:
        raise LayerError("; ".join(errs))
    return out


def flag_off(path, flag):
    """True when the build descriptor PATH turns the capability FLAG off (its flags_off= list): none of that
    capability's rules reach the model."""
    return flag in effective(path).get("flags_off", "").split()


def text(path):
    """The effective key=value lines of a descriptor as one text (for readers that search the file's text)."""
    return "".join("%s=%s\n" % kv for kv in effective(path).items())


def typed(path):
    """{key: value} of a descriptor of a typed kind (TYPES), every key of the kind in TYPES order with its default
    filled in. LayerError on a kind without types, an unknown key, a missing required key or a bad value."""
    import re
    kind = os.path.basename(path)[:-len(".conf")].rpartition(".")[2] if path.endswith(".conf") else ""
    if kind not in TYPES:
        raise LayerError("%s: not a typed kind (%s)" % (path, ", ".join(sorted(TYPES))))
    spec, got = TYPES[kind], effective(path)
    errs = ["%s: unknown key %s" % (path, k) for k in got if k not in spec]
    out = {}
    for k, (pat, default) in spec.items():
        if k in got:
            out[k] = got[k]
        elif default is None:
            errs.append("%s: no %s" % (path, k))
            continue
        else:
            out[k] = out.get(default[1:], "") if default.startswith("@") else default
        if not re.fullmatch(pat, out[k]):
            errs.append("%s: %s=%s is not %s" % (path, k, out[k], pat))
    if errs:
        raise LayerError("; ".join(errs))
    return out


def families(root):
    """{family name: its folder relative to ROOT} of every family folder of the vendor layer
    (vendors/<vendor>/<axis>/<family>, AXES). LayerError when two folders share a name."""
    out = {}
    top = os.path.join(root, VENDORS)
    for v in sorted(os.listdir(top)) if os.path.isdir(top) else []:
        for axis in AXES:
            d = os.path.join(top, v, axis)
            for f in sorted(os.listdir(d)) if os.path.isdir(d) else []:
                if os.path.isdir(os.path.join(d, f)):
                    if f in out:
                        raise LayerError("family %s twice: %s and %s" % (f, out[f], os.path.join(VENDORS, v, axis, f)))
                    out[f] = os.path.join(VENDORS, v, axis, f)
    return out


def family_dir(root, family):
    """The folder (relative to ROOT) of FAMILY: a family name, or a family folder path relative to the tree."""
    if os.sep in family or "/" in family:
        return os.path.normpath(family)
    d = families(root).get(family)
    if d is None:
        raise LayerError("no family %s under %s/<vendor>/{%s}" % (family, VENDORS, ",".join(AXES)))
    return d


def vendor_path(root, rel):
    """REL in the vendor layer, relative to ROOT: the one vendors/<vendor>/REL that exists. A generic tool or test
    names the data of a vendor this way, never by the vendor's name (tools/arch/layers.py L1). LayerError when no
    vendor or more than one has it."""
    top = os.path.join(root, VENDORS)
    hits = [v for v in (sorted(os.listdir(top)) if os.path.isdir(top) else [])
            if os.path.exists(os.path.join(top, v, rel)) or exists(os.path.join(top, v, rel))]   # a file or a descriptor
    if len(hits) != 1:
        raise LayerError("%s/<vendor>/%s: %s" % (VENDORS, rel, "in %s" % " and ".join(hits) if hits else "missing"))
    return os.path.join(VENDORS, hits[0], rel)


def family_of(rel):
    """The family name of a path relative to the tree when it lies in a family folder (vendors/<v>/<axis>/<f>/...),
    else None."""
    p = rel.replace(os.sep, "/").split("/")
    return p[3] if len(p) > 4 and p[0] == VENDORS and p[2] in AXES else None


def members(root, family):
    """The codenames whose device.conf includes the family folder FAMILY (directly or through a narrower family),
    sorted: the model lists of tests come from here, not from a hand list."""
    out = []
    want = family_dir(root, family) + os.sep
    for c in sorted(os.listdir(os.path.join(root, "devices"))):
        conf = os.path.join(root, "devices", c, "device.conf")
        if exists(conf) and any(os.path.relpath(f, root).startswith(want) for f in files(conf)[1:]):
            out.append(c)
    return out


def added_codes(root):
    """{model code: codename} of the image descriptors that derive addcodes: their compose puts the model's own code
    (var.ADD_CODE) on the model lists of the shared image scripts (the sub_file rows of their recipe), so the script
    files themselves and every other image stay as they are. Tests of those lists read the codes from here."""
    out = {}
    for c in sorted(os.listdir(os.path.join(root, "devices"))):
        p = os.path.join(root, "devices", c, "build.conf")
        if not exists(p):
            continue
        e = effective(p)
        if any(w.startswith("addcodes:") for w in e.get("derive", "").split()) and e.get("var.ADD_CODE"):
            out[e["var.ADD_CODE"]] = c
    return out


def aliases(root):
    """{old name: model code} of devices/ALIASES.tsv in the tree ROOT ({} without the file). LayerError on a row that is
    not OLD<TAB>CODE, a name given twice or a code that is itself an old name."""
    p = os.path.join(root, ALIASES)
    out = {}
    if not os.path.isfile(p):
        return out
    with open(p, encoding="utf-8") as f:
        for n, line in enumerate(f, 1):
            s = line.rstrip("\n")
            if not s.strip() or s.startswith("#"):
                continue
            w = s.split("\t")
            if len(w) != 2 or not all(x and x == x.strip() for x in w):
                raise LayerError("%s:%d: not OLD<TAB>CODE: %r" % (ALIASES, n, s))
            if w[0] in out:
                raise LayerError("%s:%d: %s given twice" % (ALIASES, n, w[0]))
            out[w[0]] = w[1]
    for old, code in out.items():
        if code in out:
            raise LayerError("%s: %s -> %s, but %s is an old name too" % (ALIASES, old, code, code))
    return out


def resolve(root, name):
    """The registry folder (devices/<folder>) NAME means: the model code of an old registry name, else NAME."""
    return aliases(root).get(name, name)


def old_name(root, code):
    """The name tables that units and servers already read give the entry CODE: its old registry name
    (devices/ALIASES.tsv: g0130 -> goat_elegant in the statistics and casting tables of shipped apps), else CODE."""
    return next((old for old, c in aliases(root).items() if c == code), code)


def main(argv):
    try:
        if len(argv) == 3 and argv[0] == "--resolve":
            print(resolve(argv[1], argv[2]))
            return 0
        if len(argv) == 3 and argv[0] == "--members":
            print("\n".join(members(argv[1], argv[2])))
            return 0
        if len(argv) == 3 and argv[0] == "--family":
            print(family_dir(argv[1], argv[2]))
            return 0
        if len(argv) == 2 and argv[0] == "--files":
            print("\n".join(files(argv[1])))
            return 0
        if len(argv) == 2 and argv[0] == "--sources":
            print("\n".join(sources(argv[1])))
            return 0
        if len(argv) == 2 and argv[0] == "--text":
            sys.stdout.write(read_text(argv[1]))
            return 0
        if len(argv) == 2 and argv[0] == "--typed":
            sys.stdout.write("".join("%s=%s\n" % kv for kv in typed(argv[1]).items()))
            return 0
        if len(argv) == 2 and argv[0] == "--exists":
            return 0 if exists(argv[1]) else 1
        if len(argv) == 2 and argv[0] == "--unfold":
            unfold(argv[1])
            return 0
        if len(argv) == 3 and argv[0] == "--find":
            p = find(argv[1], argv[2])
            if p:
                print(p)
            return 0 if p else 1
        if len(argv) == 1:
            sys.stdout.write(text(argv[0]))
            return 0
    except (LayerError, OSError) as e:
        print("layered: ERROR %s" % e, file=sys.stderr)
        return 1
    print(__doc__, file=sys.stderr)
    return 2


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
