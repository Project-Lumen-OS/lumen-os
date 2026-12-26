#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""family_test.py: how the scripts read what a model is (tools/devices/layered.py).

  python3 tools/devices/test/family_test.py [GSI]

1. the rules on a small tree: the nearest word, an empty one, `without`, the names in braces, a file in the place of a
   table, and what is refused. That the real models read the same here and in image-plan is asked by the task modelTables;
2. the folders of the families: a menu that is not named after its folder is read by nobody, and the models of the family lose its rows
   without a word. So is a family folder outside of the axes.
Exit 0 green, 1 red.
"""
import os
import shutil
import sys
import tempfile

G = os.path.abspath(sys.argv[1] if len(sys.argv) > 1 else os.path.join(os.path.dirname(__file__), "..", "..", ".."))
sys.path.insert(0, os.path.join(G, "tools", "devices"))
import layered  # noqa: E402

bad = []


def ok(name, cond):
    print(("ok   " if cond else "FAIL ") + name)
    if not cond:
        bad.append(name)


def raises(name, fn, want):
    try:
        fn()
    except layered.LayerError as e:
        ok(name, want in str(e))
        return
    ok(name + " (no error)", False)


def put(root, rel, text):
    p = os.path.join(root, rel)
    os.makedirs(os.path.dirname(p), exist_ok=True)
    with open(p, "w", encoding="utf-8") as f:
        f.write(text)
    return p


# ---- 1. the rules
T = tempfile.mkdtemp(prefix="family_test.")
try:
    ONE = "extends = 'vendors/v/lines/near'\n[facts]\ncode = 'M1'\nid = 'one'\nurl = 'far/x'\n"
    put(T, "vendors/v/v.toml", "[device]\nmodels = '{code}'\nkeys_dir = '{keys}/{codename}'\nabi = 'a'\n[ota]\nwire_id = '{id}'\ntag = '{url}/{version}'\n")
    put(T, "vendors/v/lines/near/near.toml", "extends = 'vendors/v'\n[device]\nabi = 'b'\nhal = 'h'\n")
    put(T, "vendors/v/lines/near/signal.tsv", "x\n")
    put(T, "devices/m1/model.toml", ONE + "[device]\nhal = ''\n")
    put(T, "devices/m2/model.toml", "extends = 'vendors/v/lines/near'\nwithout = 'ota cast'\n[facts]\ncode = 'M2'\n")
    dev, ota = os.path.join(T, "devices/m1/device.conf"), os.path.join(T, "devices/m1/ota.conf")
    ok("the nearest word counts, an empty one takes the family's away", layered.effective(dev) == {"models": "M1", "keys_dir": layered.KEYS + "/m1", "abi": "b"})
    ok("a fact stands for its text, any other name stays", layered.effective(ota) == {"wire_id": "one", "tag": "far/x/{version}"})
    ok("a family speaks of no model yet", layered.effective(os.path.join(T, "vendors/v/lines/near/near.device.conf"))["models"] == "{code}")
    ok("without takes a whole table away", layered.exists(ota) and not layered.exists(os.path.join(T, "devices/m2/ota.conf")))
    ok("models and members", layered.models(T) == ["m1", "m2"] and layered.members(T, "near") == ["m1", "m2"])
    ok("files(): the table in the model and its families", [os.path.relpath(p, T) for p in layered.files(dev)]
       == ["devices/m1/device.conf", "vendors/v/lines/near/near.device.conf", "vendors/v/v.device.conf"])
    ok("find(): the file of the nearest family", layered.find(dev, "signal.tsv") == os.path.join(T, "vendors/v/lines/near/signal.tsv")
       and layered.find(dev, "none.tsv") is None)
    ok("dump(): every word of every model", "m1\tota\twire_id\tone\n" in layered.dump(T) and "m2\tota" not in layered.dump(T))
    put(T, "devices/m2/model.toml", "extends = 'vendors/v/lines/near'\n")
    raises("a name in braces that the model does not say", lambda: layered.effective(os.path.join(T, "devices/m2/device.conf")), "{code}")
    put(T, "devices/m1/device.conf", "# changed\nabi=c\n")
    ok("a file stands for all of its table", layered.effective(dev) == {"abi": "c"})
    put(T, "vendors/v/lines/near/near.ota.conf", "wire_id={id}-x\n")
    ok("so does one of a family, for its models", layered.effective(ota) == {"wire_id": "one-x"})
    put(T, "devices/m1/device.conf", "abi=c\nabi=d\n")
    raises("a key twice in a file", lambda: layered.effective(dev), "given twice")
    put(T, "devices/m1/device.conf", "abi\n")
    raises("a line that is no key=value", lambda: layered.effective(dev), "not key=value")
    put(T, "vendors/v/v.toml", "extends = 'vendors/v/lines/near'\n")
    raises("a circle", lambda: layered.dirs(dev), "a circle through")
    put(T, "vendors/v/v.toml", "extends = 'vendors/none'\n")
    raises("a family that is not there", lambda: layered.dirs(dev), "which has no none.toml")
finally:
    shutil.rmtree(T)

# ---- 2. the folders of the families
try:
    fams = layered.families(G)
    ok("family folder names are unique over the axes (%d folders)" % len(fams), True)
except layered.LayerError as e:
    fams = {}
    ok("family folder names are unique over the axes (%s)" % e, False)
for f, d in sorted(fams.items()):
    for p in sorted(os.listdir(os.path.join(G, d))):
        if p.endswith(".toml"):
            ok("%s/%s is named after its folder (%s.toml)" % (d, p, f), p == f + ".toml")
        elif p.endswith(".menu.json"):   # a second layer, for the models that have more: FAMILY-WHAT.menu.json
            ok("%s/%s is named after its folder (%s.menu.json, %s-WHAT.menu.json)" % (d, p, f, f), p == f + ".menu.json" or p.startswith(f + "-"))
for v in sorted(os.listdir(os.path.join(G, "vendors"))):
    for x in sorted(os.listdir(os.path.join(G, "vendors", v))):
        if os.path.isdir(os.path.join(G, "vendors", v, x)) and any(n.endswith(".toml") for n in os.listdir(os.path.join(G, "vendors", v, x))):
            ok("vendors/%s/%s: a family folder outside the axes %s" % (v, x, " ".join(layered.AXES)), False)

print("family_test: %s" % ("RED %d" % len(bad) if bad else "GREEN"))
sys.exit(1 if bad else 0)
