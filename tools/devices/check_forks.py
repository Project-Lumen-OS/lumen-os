#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""check_forks.py: deliberate copies of one device's files in another device's port do not drift unnoticed. Reads the table named
by the device's 'forks' key.

  check_forks.py [--root DIR] (--device CODENAME | --all) [--forks FILE]
  --forks FILE   check this table instead of the registry's (one device only)

Every device whose forks is not none: rows are copy <TAB> origin <TAB> origin sha256 <TAB> note [<TAB> config_equal=NAME,...]
(the header row and '#' lines are skipped). Both files exist, no copy is listed twice, and the origin's sha256
still equals the recorded one (a change means: review it, port what applies, record the new sha256). A copy that is
the same as its origin is an error: the origin itself does, and the copy goes. The optional fifth column names items
of an Android resource XML that are equal in both. A class of the same name that does another vendor's work is no copy
and has no row.
A device with forks=none is an origin only: "no forks", exit 0. Exit 0 = green, 1 = red, 2 = usage.
The assembler of the apps reads the same tables (image-plan/README-apps.md): a file that stands in front of another one has its row.
"""
import hashlib
import os
import re
import sys
import xml.etree.ElementTree as ET

sys.dont_write_bytecode = True
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import devices  # noqa: E402


def sha(path):
    return hashlib.sha256(open(path, "rb").read()).hexdigest()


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
    kind, _, arg = check.partition("=")
    if kind != "config_equal" or not arg:
        errors.append("%s: unknown check %r (config_equal=NAME,...)" % (where, check))
        return
    names = arg.split(",")
    try:
        a, b = config_items(os.path.join(root, copy)), config_items(os.path.join(root, origin))
    except ET.ParseError as e:
        errors.append("%s: XML: %s" % (copy, e))
        return
    bad = sorted(n for n in names if n not in a or a[n] != b.get(n))
    if bad:
        errors.append("%s: differs from %s in %s" % (copy, origin, ", ".join(bad)))
    else:
        notes.append("%s: %s equal %s" % (copy, ", ".join(names), origin))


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
        if sha(os.path.join(root, copy)) == got:
            errors.append("%s: %s is the same as %s: take the origin, delete the copy and its row" % (where, copy, origin))
        if len(p) >= 5 and p[4].strip():
            check_pair(root, where, copy, origin, p[4].strip(), errors, notes)
    notes.append("%s: %s: %d row(s)" % (codename, name, rows))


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
