#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""layered.py: what a model is, for the scripts. The same rules as ModelTree.kt in image-plan, and the task modelTables
holds the two against each other for every model (docs/ADD_A_MODEL.md has the words).

A model has the file devices/<code>/model.toml, a family vendors/<vendor>/<axis>/<family>/<family>.toml, a vendor
vendors/<vendor>/<vendor>.toml. `extends` names the next wider folder. Each file has a table for each kind of facts, and

  - the word of the nearest folder counts, for each key by itself. An empty one takes away what a wider folder says;
  - `without = 'ota installer'` takes whole tables of the wider folders away;
  - {code}, {name}, {id}, {slug} and any other key of the model's own table [facts] stand for its text, {codename} for the
    name of its folder and {keys} for the directory of your keys (LUMEN_KEYS). Any other word in braces stays.

The scripts name a table like a file of its own: devices/<code>/ota.conf is the table [ota] of that model, and
vendors/xgimi/lines/x50/x50.device.conf what the family x50 and the wider ones say in [device]. The tables [image]
and [capabilities] are read by image-plan alone, and of [release] the scripts read the lines `install` (installs()). A
file key=value of such a name stands for all of the table, whatever the folders say: tests change one table of a copy
of the tree in this way (unfold).

  layered.py FILE                  the lines key=value of a table (exit 1 on an error)
  layered.py --exists FILE         exit 0 when the model or the family has the table
  layered.py --unfold FILE         write the table to FILE, for a copy of the tree
  layered.py --files FILE          FILE and the same table of each family, one path per line, the nearest first
  layered.py --find FILE NAME      the data file NAME of FILE's model: its own, else that of its nearest family
  layered.py --members ROOT FAMILY the models of the family FAMILY in the tree ROOT
  layered.py --family ROOT FAMILY  the folder of the family FAMILY, relative to ROOT
  layered.py --resolve ROOT NAME   the folder that NAME means: itself, or the code of an old name in devices/ALIASES.tsv
  layered.py --dump ROOT           every table of every model: model, table, key and value with tabs
"""
import os
import re
import sys

# the directory of your keys, outside of every repository: "{keys}" in a table. LUMEN_KEYS names it
KEYS = os.environ.get("LUMEN_KEYS") or "~/.lumen-keys"
# old registry names (the stock codenames the folders had before they took the model code) -> model code: kits and
# builders that still say goat_elegant keep working; one row per name, OLD<TAB>CODE, '#' comments
ALIASES = os.path.join("devices", "ALIASES.tsv")
# the vendor layer: vendors/<vendor>/<axis>/<family>/ (a family is named by its folder name, unique over the axes)
VENDORS = "vendors"
AXES = ("platforms", "lines", "hal-tables", "firmware")
KINDS = ("device", "build", "catalog", "installer", "ota", "cast", "wallcolor")
# what a table may say of every model without a check whether the model has it
FACTS = ("code", "name", "id", "slug")
WORD = re.compile(r"\{([a-z_]+)\}")


class LayerError(Exception):
    pass


def _toml(folder, _cache={}):
    """(path, content) of the TOML file of FOLDER, None without one."""
    for name in ("model.toml", os.path.basename(folder) + ".toml"):
        p = os.path.join(folder, name)
        if os.path.isfile(p):
            st = os.stat(p)
            key = (p, st.st_mtime_ns, st.st_size)
            if key not in _cache:
                import tomllib
                with open(p, "rb") as f:
                    _cache[key] = tomllib.load(f)
            return p, _cache[key]
    return None


def _root_of(folder):
    """The tree of a folder below <tree>/devices/ or <tree>/vendors/, None for another one."""
    d = folder
    while d != os.path.dirname(d):
        if os.path.basename(d) in ("devices", VENDORS):
            return os.path.dirname(d)
        d = os.path.dirname(d)
    return None


def _chain(folder):
    """[(folder, its TOML path or None, its content)]: FOLDER and every wider one, the nearest first."""
    folder = os.path.abspath(folder)
    root, out = _root_of(folder), []
    while True:
        path, data = _toml(folder) or (None, {})
        out.append((folder, path, data))
        wider = data.get("extends")
        if wider is None:
            return out
        folder = os.path.join(root or "", str(wider).rstrip("/"))
        if any(folder == f for f, _, _ in out):
            raise LayerError("%s: a circle through %s" % (path, wider))
        if not _toml(folder):
            raise LayerError("%s: extends %s, which has no %s.toml" % (path, wider, os.path.basename(folder)))


def _place(path):
    """(folder, kind) of <folder>/<kind>.conf or <folder>/<family>.<kind>.conf; the kind is None for any other name."""
    folder, name = os.path.split(os.path.abspath(path))
    kind = name[:-len(".conf")].rpartition(".")[2] if name.endswith(".conf") else None
    return folder, kind if kind in KINDS else None


def _name(folder, kind):
    """The path that stands for the table KIND of FOLDER."""
    model = os.path.basename(os.path.dirname(folder)) == "devices"
    return os.path.join(folder, kind + ".conf" if model else "%s.%s.conf" % (os.path.basename(folder), kind))


def _read(path):
    """{key: value} of a file key=value with '#' comments."""
    out = {}
    with open(path, encoding="utf-8") as f:
        for n, line in enumerate(f, 1):
            if not line.strip() or line.lstrip().startswith("#"):
                continue
            k, eq, v = line.rstrip("\n").partition("=")
            if not eq:
                raise LayerError("%s:%d: not key=value: %r" % (path, n, line.rstrip("\n")))
            if k.strip() in out:
                raise LayerError("%s:%d: %s given twice" % (path, n, k.strip()))
            out[k.strip()] = v.strip()
    return out


def _meant(text, words, where):
    def word(m):
        if m.group(1) in FACTS and m.group(1) not in words:
            raise LayerError("%s has %s, and the model has no such fact" % (where, m.group(0)))
        return words.get(m.group(1), m.group(0))
    return WORD.sub(word, text)


def resolved(path):
    """({key: value}, {key: the file that says it}) of the table that PATH names, the keys of the widest folder first."""
    folder, kind = _place(path)
    if os.path.isfile(path) and kind is None:
        vals = _read(path)
        return vals, dict.fromkeys(vals, path)
    if kind is None:
        raise FileNotFoundError(path)
    chain, layers = _chain(folder), []
    for d, toml, data in chain:
        # a file of the asked name stands for the table of its folder and of every wider one
        own = path if d == folder else _name(d, kind)
        if os.path.isfile(own):
            layers.append((own, _read(own)))
            break
        table = data.get(kind, {})
        for k, v in table.items():
            if not isinstance(v, str):
                raise LayerError("%s: [%s] %s is no text" % (toml, kind, k))
        layers.append((toml, table))
        if kind in str(data.get("without", "")).split():
            break
    vals, origin = {}, {}
    for src, table in reversed(layers):
        for k, v in table.items():
            vals[k], origin[k] = v, src
    vals = {k: v for k, v in vals.items() if v}
    facts = chain[0][2].get("facts", {})
    if os.path.basename(os.path.dirname(folder)) == "devices":
        words = dict(facts, codename=os.path.basename(folder))
        vals = {k: _meant(v, words, "%s: [%s] %s" % (origin[k], kind, k)) for k, v in vals.items()}
    return {k: v.replace("{keys}", KEYS) for k, v in vals.items()}, origin


def effective(path):
    """{key: value} of the table that PATH names (no key checks: the parser of the format does those)."""
    return resolved(path)[0]


def text(path):
    """The lines key=value of a table."""
    return "".join("%s=%s\n" % kv for kv in effective(path).items())


def _install_lines(folder):
    path, data = _toml(folder) or (None, {})
    lines = data.get("release", {}).get("install", [])
    if not isinstance(lines, list) or not all(isinstance(x, str) and len(x.split()) >= 3 for x in lines):
        raise LayerError("%s: [release] install is a list of CODE STOCK live, dry or refuse" % path)
    return lines


def installs(root, codename):
    """[(model code, stock version, live, dry or refuse)]: on which stock Lumen OS may be installed for good, as the owner
    has decided it in the table [release] of the model. No family has a say in it. image-plan refuses a pair without a
    line (ReleasePolicy.kt) and gives the same lines to the installer in a trial."""
    return [tuple(x.split()[:3]) for x in _install_lines(os.path.join(root, "devices", codename))]


def exists(path):
    """The model or the family has the table that PATH names. Any other PATH is a file."""
    return os.path.isfile(path) or _place(path)[1] is not None and bool(effective(path))


def unfold(path):
    """Write the table that PATH names to PATH, which then counts in the place of what the folders say."""
    if not os.path.isfile(path):
        made = text(path)
        with open(path, "w", encoding="utf-8") as f:
            f.write(made)
    return path


def dirs(path):
    """The folder of PATH and those of its families, the nearest first: where data files and recipes are looked up."""
    return [d for d, _, _ in _chain(os.path.dirname(os.path.abspath(path)))]


def files(path):
    """PATH and the name of the same table of each family, the nearest first."""
    folder, kind = _place(path)
    return [path] + [_name(d, kind) for d in dirs(path)[1:]]


def find(path, name):
    """The data file NAME of the folder of PATH, else of the nearest family that has it, None when no folder has it."""
    return next((os.path.join(d, name) for d in dirs(path) if os.path.isfile(os.path.join(d, name))), None)


def signal_rows(path):
    """{item: [item, call, note]} of the signal panel for the model of PATH: signal.tsv with the model's
    signal.model.tsv over it, as the app reads them (lumen-signal SignalItems.rows). {} when no folder has a table."""
    out = {}
    for p in filter(None, (find(path, "signal.tsv"), find(path, "signal.model.tsv"))):
        for line in open(p, encoding="utf-8"):
            row = line.rstrip("\n").split("\t")
            if line.strip() and row[0] != "item" and not line.startswith("#"):
                if row[0].startswith("-"):
                    out.pop(row[0][1:], None)
                else:
                    out[row[0]] = row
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
    names the data of a vendor this way, never by the vendor's name. LayerError when no
    vendor or more than one has it."""
    top = os.path.join(root, VENDORS)
    hits = [v for v in (sorted(os.listdir(top)) if os.path.isdir(top) else [])
            if os.path.exists(os.path.join(top, v, rel)) or _toml(os.path.join(top, v, os.path.dirname(rel))) and exists(os.path.join(top, v, rel))]
    if len(hits) != 1:
        raise LayerError("%s/<vendor>/%s: %s" % (VENDORS, rel, "in %s" % " and ".join(hits) if hits else "missing"))
    return os.path.join(VENDORS, hits[0], rel)


def family_of(rel):
    """The family name of a path relative to the tree when it lies in a family folder (vendors/<v>/<axis>/<f>/...),
    else None."""
    p = rel.replace(os.sep, "/").split("/")
    return p[3] if len(p) > 4 and p[0] == VENDORS and p[2] in AXES else None


def models(root):
    """The folders below ROOT/devices that say what device they are: every model, those without an image too."""
    top = os.path.join(root, "devices")
    return [c for c in sorted(os.listdir(top) if os.path.isdir(top) else [])
            if os.path.isdir(os.path.join(top, c)) and exists(os.path.join(top, c, "device.conf"))]


def members(root, family):
    """The models of the family FAMILY (directly or through a narrower family), sorted: the model lists of tests come
    from here, not from a hand list."""
    want = os.path.join(os.path.abspath(root), family_dir(root, family))
    return [c for c in models(root) if want in dirs(os.path.join(root, "devices", c, "device.conf"))[1:]]


def added_codes(root):
    """{model code: codename} of the models whose image gets the model's own code on the model lists of the shared image
    scripts (the rows `edit model-code` of its plan), so the script files themselves and every other image stay as they
    are. Tests of those lists read the codes from here."""
    import image_plan
    return {r["value"]: c for c in image_plan.models(root) for r in image_plan.plan(c, root).has("edit", "model-code")}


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


def dump(root):
    """Every table of every model below ROOT that the scripts read, one line for each word."""
    out = []
    for c in models(root):
        for kind in KINDS:
            out += [(c, kind, k, v) for k, v in sorted(effective(os.path.join(root, "devices", c, kind + ".conf")).items())]
        out += [(c, "release", "install", x) for x in _install_lines(os.path.join(root, "devices", c))]
    return "".join("\t".join(x) + "\n" for x in out)


def main(argv):
    try:
        if len(argv) == 3 and argv[0] == "--resolve":
            print(resolve(argv[1], argv[2]))
        elif len(argv) == 3 and argv[0] == "--members":
            print("\n".join(members(argv[1], argv[2])))
        elif len(argv) == 3 and argv[0] == "--family":
            print(family_dir(argv[1], argv[2]))
        elif len(argv) == 2 and argv[0] == "--files":
            print("\n".join(files(argv[1])))
        elif len(argv) == 2 and argv[0] == "--exists":
            return 0 if exists(argv[1]) else 1
        elif len(argv) == 2 and argv[0] == "--unfold":
            unfold(argv[1])
        elif len(argv) == 3 and argv[0] == "--find":
            p = find(argv[1], argv[2])
            if not p:
                return 1
            print(p)
        elif len(argv) == 2 and argv[0] == "--dump":
            sys.stdout.reconfigure(encoding="utf-8")
            sys.stdout.write(dump(argv[1]))
        elif len(argv) == 1 and not argv[0].startswith("-"):
            sys.stdout.reconfigure(encoding="utf-8")
            sys.stdout.write(text(argv[0]))
        else:
            print(__doc__, file=sys.stderr)
            return 2
        return 0
    except (LayerError, OSError) as e:
        print("layered: ERROR %s" % e, file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
