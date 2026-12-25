#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""check_forks.py: deliberate copies of one device's files in another device's port do not drift unnoticed
. Reads the table named by the device's 'forks' key in devices/<codename>/device.conf.

  check_forks.py [--root DIR] (--device CODENAME | --all) [--forks FILE]
  --forks FILE   check this table instead of the registry's (one device only)

1. Every device whose forks is not none: rows are copy <TAB> origin <TAB> origin sha256 <TAB> note [<TAB> check]
   (the header row and '#' lines are skipped). Both files exist, no copy is listed twice, and the origin's sha256
   still equals the recorded one (a change means: review it, port what applies, record the new sha256). A row whose
   note starts with 'same:' is a byte-identical copy: the copy's sha256 must also equal the recorded one (an edited
   copy, or an origin re-recorded without re-copying, is red). The optional fifth column names what must stay equal
   between the copy and its origin (check F of the design notes):
     keys                     the same handled key codes (Z9xKeys.*, KeyEvent.KEYCODE_*) and scancodes (Java)
     wire_size=N              WIRE_SIZE is N in the copy and in the origin (Java)
     config_equal=NAME,...    these items of an Android resource XML are equal in both
2. A device folder with res_not_shared.txt (the Play 6): every file under apps/LumenProjector/core/res is listed in
   apps/LumenProjector/core.shared or in the device's core list (devices/<codename>/app/*.aipq), or matches a pattern
   of devices/<codename>/res_not_shared.txt (pattern <TAB> reason), never both; every pattern matches a file. Until
   core.shared exists the shared files are reported as pending and do not fail.
A device with forks=none is an origin only: "no forks", exit 0. Exit 0 = green, 1 = red, 2 = usage.
"""
import fnmatch
import glob
import hashlib
import os
import re
import sys
import xml.etree.ElementTree as ET

sys.dont_write_bytecode = True
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import devices  # noqa: E402

CORE = "apps/LumenProjector/core"


def mask(src):
    """Same length as src: comment and literal contents become spaces (newlines kept)."""
    out = list(src)
    i, n = 0, len(src)
    while i < n:
        c = src[i]
        if c == "/" and src.startswith("//", i):
            j = src.find("\n", i)
            j = n if j < 0 else j
            for k in range(i, j):
                out[k] = " "
            i = j
        elif c == "/" and src.startswith("/*", i):
            j = src.find("*/", i + 2)
            j = n if j < 0 else j + 2
            for k in range(i, j):
                if src[k] != "\n":
                    out[k] = " "
            i = j
        elif src.startswith('"""', i):
            j = src.find('"""', i + 3)
            j = n if j < 0 else j + 3
            for k in range(i + 3, j - 3):
                if src[k] != "\n":
                    out[k] = " "
            i = j
        elif c in "\"'":
            j = i + 1
            while j < n and src[j] != c and src[j] != "\n":
                j += 2 if src[j] == "\\" else 1
            for k in range(i + 1, min(j, n)):
                out[k] = " "
            i = j + 1
        else:
            i += 1
    return "".join(out)


def sha(path):
    return hashlib.sha256(open(path, "rb").read()).hexdigest()


def key_set(path):
    m = mask(open(path, encoding="utf-8").read())
    keys = set(re.findall(r"\b(?:Z9xKeys\.[A-Z][A-Z0-9_]*|KeyEvent\.KEYCODE_\w+)", m))
    keys |= {"scancode " + x for x in re.findall(r"getScanCode\(\)\s*[=!]=\s*([\w.]+)", m)}
    keys |= {"scancode " + x for x in re.findall(r"\b([\w.]+)\s*[=!]=\s*\w+\.getScanCode\(\)", m)}
    return keys


def wire_size(path):
    m = re.search(r"\bWIRE_SIZE\s*=\s*(\d+)", mask(open(path, encoding="utf-8").read()))
    return int(m.group(1)) if m else None


def config_items(path):
    out = {}
    for el in ET.parse(path).getroot():
        name = el.get("name")
        if not name:
            continue
        val = [(" ".join((i.text or "").split())) for i in el] if len(el) else " ".join((el.text or "").split())
        out[name] = (el.tag, el.get("translatable"), val)
    return out


def check_pair(root, where, copy, origin, check, errors, notes):
    """The fifth column of a row: what must stay equal between the copy and its origin."""
    cp, og = os.path.join(root, copy), os.path.join(root, origin)
    kind, _, arg = check.partition("=")
    if kind == "keys" and not arg:
        a, b = key_set(cp), key_set(og)
        if a != b:
            errors.append("%s: handled keys differ from %s: only the copy %s, only the origin %s"
                          % (copy, origin, sorted(a - b), sorted(b - a)))
        else:
            notes.append("%s: same %d key codes / scancodes as %s" % (copy, len(a), origin))
    elif kind == "wire_size" and arg.isdigit():
        a, b = wire_size(cp), wire_size(og)
        if a != int(arg) or b != int(arg):
            errors.append("%s: WIRE_SIZE %s, origin %s %s (both must be %s)" % (copy, a, origin, b, arg))
    elif kind == "config_equal" and arg:
        names = arg.split(",")
        try:
            a, b = config_items(cp), config_items(og)
        except ET.ParseError as e:
            errors.append("%s: XML: %s" % (copy, e))
            return
        bad = sorted(n for n in names if a.get(n) != b.get(n))
        if bad:
            errors.append("%s: differs from %s in %s" % (copy, origin, ", ".join(bad)))
        else:
            notes.append("%s: %s equal %s (HDMI-CEC defaults: tools/devices/cec_defaults.py)"
                         % (copy, ", ".join(names), origin))
    else:
        errors.append("%s: unknown check %r (keys, wire_size=N, config_equal=NAME,...)" % (where, check))


def check_table(root, codename, table, errors, notes):
    rows, seen = 0, set()
    name = os.path.relpath(table, root)
    for n, line in enumerate(open(table, encoding="utf-8"), 1):
        if not line.strip() or line.startswith("#"):
            continue
        p = line.rstrip("\n").split("\t")
        if len(p) >= 3 and p[2] == "origin_sha256":
            continue   # the header row (copy, origin, origin_sha256, note)
        where = "%s:%d" % (name, n)
        if len(p) < 3 or not re.match(r"^[0-9a-f]{64}$", p[2]):
            errors.append("%s: expected copy, origin, sha256 (tab-separated)" % where)
            continue
        copy, origin, want = p[0], p[1], p[2]
        same = len(p) >= 4 and p[3].startswith("same:")
        rows += 1
        if copy in seen:
            errors.append("%s: %s listed twice" % (where, copy))
        seen.add(copy)
        if not os.path.isfile(os.path.join(root, copy)):
            errors.append("%s: the copy %s does not exist" % (where, copy))
            continue
        if not os.path.isfile(os.path.join(root, origin)):
            errors.append("%s: the origin %s does not exist" % (where, origin))
            continue
        got = sha(os.path.join(root, origin))
        if got != want:
            errors.append("%s: origin %s changed since the fork (sha256 %s, recorded %s): review the change, "
                          "port what applies to %s, then record the new sha256" % (where, origin, got, want, copy))
        if same:
            cgot = sha(os.path.join(root, copy))
            if cgot != want:
                errors.append("%s: %s is a 'same:' copy but differs from the recorded sha256 (copy %s, recorded %s): "
                              "copy the origin again, never edit a same copy" % (where, copy, cgot, want))
        if len(p) >= 5 and p[4].strip():
            check_pair(root, where, copy, origin, p[4].strip(), errors, notes)
    notes.append("%s: %s: %d row(s)" % (codename, name, rows))


def check_res(root, codename, errors, notes):
    """Part 2: every resource of the one projector app has a place (core.shared, the device's core list, or
    devices/<codename>/res_not_shared.txt)."""
    rns = os.path.join(root, "devices", codename, "res_not_shared.txt")
    if not os.path.isfile(rns):
        return
    rname = os.path.relpath(rns, root)
    core = os.path.join(root, CORE)
    res = sorted(os.path.relpath(os.path.join(d, f), core)
                 for d, _, fs in os.walk(os.path.join(core, "res")) for f in fs if f != ".DS_Store")
    patterns = []
    for n, line in enumerate(open(rns, encoding="utf-8"), 1):
        if not line.strip() or line.startswith("#"):
            continue
        pat, _, reason = line.rstrip("\n").partition("\t")
        if not reason.strip():
            errors.append("%s:%d: %s has no reason" % (rname, n, pat))
        patterns.append((n, pat.strip()))
    shared = None
    files_path = os.path.join(root, CORE + ".shared")
    if os.path.isfile(files_path):
        shared = {l.split("#", 1)[0].strip() for l in open(files_path, encoding="utf-8")} - {""}
        # the core files the device's recipe takes from the one projector app itself
        for core_list in sorted(glob.glob(os.path.join(root, "devices", codename, "app", "*.aipq"))):
            shared |= {l.split("#", 1)[0].strip() for l in open(core_list, encoding="utf-8")} - {""}
    used, pending = set(), []
    for r in res:
        hit = [n for n, pat in patterns if fnmatch.fnmatchcase(r, pat)]
        used.update(hit)
        if shared is not None and r in shared and hit:
            errors.append("%s is in FILES and in %s (line %s)" % (r, rname, hit[0]))
        elif shared is not None and r not in shared and not hit:
            errors.append("%s is neither in %s.shared (or the device's core list) nor in %s" % (r, CORE, rname))
        elif shared is None and not hit:
            pending.append(r)
    for n, pat in patterns:
        if n not in used:
            errors.append("%s:%d: %s matches no file of %s" % (rname, n, pat, CORE))
    if shared is None:
        notes.append("%s: resources: %d files, %d not shared (%s), %d pending until %s.shared exists"
                     % (codename, len(res), len(res) - len(pending), rname, len(pending), CORE))
    else:
        notes.append("%s: resources: %d files placed (FILES or %s)" % (codename, len(res), rname))


def check_device(root, d, forks_file):
    errors, notes = [], []
    c = d["codename"]
    table = forks_file or (None if d["forks"] == "none" else os.path.join(root, d["forks"]))
    if table is None:
        print("check_forks: %s: no forks" % c)
        return 0
    if not os.path.isfile(table):
        errors.append("%s: %s does not exist" % (c, table))
    else:
        check_table(root, c, table, errors, notes)
    if not forks_file:
        check_res(root, c, errors, notes)
    for x in notes:
        print("check_forks: " + x)
    for x in errors:
        print("check_forks: ERROR " + x)
    print("check_forks: %s: %s" % (c, "FAILED" if errors else "OK"))
    return 1 if errors else 0


def main(argv):
    root = devices.ROOT
    if argv[:1] == ["--root"] and len(argv) > 1:
        root, argv = os.path.abspath(argv[1]), argv[2:]
    forks_file = None
    if "--forks" in argv:
        i = argv.index("--forks")
        if i + 1 >= len(argv):
            print(__doc__)
            return 2
        forks_file = os.path.abspath(argv[i + 1])
        argv = argv[:i] + argv[i + 2:]
    try:
        reg = devices.load(root)
    except devices.RegistryError as e:
        print("check_forks: ERROR %s" % e)
        return 1
    if argv == ["--all"] and not forks_file:
        targets = sorted(reg)
    elif len(argv) == 2 and argv[0] == "--device" and argv[1] in reg:
        targets = [argv[1]]
    else:
        if len(argv) == 2 and argv[0] == "--device":
            print("check_forks: unknown device %r (devices.py list)" % argv[1])
            return 1
        print(__doc__)
        return 2
    status = 0
    for c in targets:
        status |= check_device(root, reg[c], forks_file)
    return status


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
