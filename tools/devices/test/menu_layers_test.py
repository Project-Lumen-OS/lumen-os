#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""menu_layers_test.py [TREE]: the menu of every model has ONE source (devices/README.md, "Menu profile").

Runs tools/devices/menu_layers.py guard() (assemble_app.py runs it too for every recipe with a menu line, so an app
build fails on it), which is red when
  1. a model's devices/<codename>/menu.json is no layer (no include: its own full copy of the menu),
  2. a layer does not merge (tools/devices/menu_layers.py: a repeated inherited value, off without a reason, a moved
     inherited row, an order of a section that is the shared tree's),
  3. a row of the shared sections (General, For developers, Network) or a module row is added below the base
     (a model or family keeping its own copy of a shared row, the way Remote buttons reached three models only),
  4. two layers on the same parent (two models of a family, two families, Z9X and HB on the base) add the same row,
     hint, key or stock order with the same value (a copy: it belongs in the parent),
  5. a model's menu chain leaves its family chain (device.conf includes),
  6. an app recipe ships menu.json with "file" (the raw layer) instead of "menu" (the merged profile),
  7. a device app handles a module row itself (FeatureId.<ROW> or case <ROW>: in apps/<App>/src, apps/LumenProjector/core/src).
Then every mutant of MUTANTS must turn it red. Exit 0 green, 1 red.
"""
import copy
import json
import os
import shutil
import sys
import tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.dirname(HERE))
import layered  # noqa: E402
import menu_layers  # noqa: E402
G = os.path.dirname(os.path.dirname(os.path.dirname(HERE)))

# ---------------------------------------------------------------- mutants: each one must turn the guard red
def _json_edit(rel, fn):
    def apply(root):
        p = os.path.join(root, rel)
        d = json.load(open(p, encoding="utf-8"))
        fn(d)
        with open(p, "w", encoding="utf-8") as f:
            f.write(menu_layers.dumps(d))
    return apply


def _text_edit(rel, old, new):
    def apply(root):
        p = os.path.join(root, rel)
        t = open(p, encoding="utf-8").read()
        if old not in t:
            raise AssertionError("mutant pattern not found in %s: %r" % (rel, old))
        open(p, "w", encoding="utf-8").write(t.replace(old, new, 1))
    return apply


def _full_copy(c):
    def apply(root):
        p = os.path.join(root, "devices", c, "menu.json")
        t = menu_layers.text(p)
        open(p, "w", encoding="utf-8").write(t)
    return apply


def _move_to_models(row, cs):
    def apply(root):
        _json_edit(menu_layers.BASE, lambda d: d["features"].pop(row))(root)
        for c in cs:
            _json_edit("devices/%s/menu.json" % c, lambda d: d.setdefault("features", {}).update({row: {}}))(root)
    return apply


MUTANTS = [
    ("a model repeats a base row", "repeats the inherited value",
     _json_edit("devices/g0111/menu.json", lambda d: d.setdefault("features", {}).update({"settings.remote": {}}))),
    ("a model carries its own full copy", "has no include", _full_copy("h0062")),
    ("Remote buttons only on Z9X, HB and Play 6 (the 04eece0c drift)", "lives in the base",
     _move_to_models("settings.remote_keys", ("g0082", "g0130", "g0058"))),
    ("two RS30 Flagship models carry the same row", "a copy",
     lambda root: [_json_edit("devices/%s/menu.json" % c, lambda d: d.setdefault("features", {}).update(
         {"zoom.digital": {}}))(root) for c in ("g0155", "g0171")]),
    ("an RS30 model carries a row of its sibling line", "a copy",
     _json_edit("devices/g0170/menu.json", lambda d: d.setdefault("features", {}).update(
         {"picture.memc": json.load(open(os.path.join(G, layered.vendor_path(G, "lines/rs30-flagship/rs30-flagship.menu.json")),
                                          encoding="utf-8"))["features"]["picture.memc"]}))),
    ("a model moves an inherited row", "no reordering",
     _json_edit("devices/g0100/menu.json", lambda d: d.update({"after": {"lamp.off": "settings.remote"}}))),
    ("a model orders the General section itself", "the rest is the shared tree",
     _json_edit("devices/h0061/menu.json", lambda d: d.setdefault("sections", {}).update(
         {"general": {"groups": [{"rows": ["settings.remote_keys", "settings.remote"]}]}}))),
    ("a model switches a row off without a reason", "needs its reason",
     _json_edit("devices/g0170/menu.json", lambda d: d.setdefault("off", {}).update({"settings.remote": " "}))),
    ("a model gives the family's stock order again", "repeats the inherited one",
     lambda root: _json_edit("devices/g0100/menu.json", lambda d: d["sections"]["keystone"].update(
         {"groups": copy.deepcopy(menu_layers.profile(root, "g0111")["sections"]["keystone"]["groups"])}))(root)),
    ("TITAN builds on the X50 Ultra layer", "outside its family chain",
     _json_edit("devices/h0062/menu.json", lambda d: d.update({"include": layered.vendor_path(G, "lines/x50-ultra/x50-ultra.menu.json")}))),
    ("a recipe ships the raw layer", "use 'menu SRC DEST'",
     _text_edit(layered.vendor_path(G, "platforms/mt9681/app/LumenProjector.layers"), "menu      {device}/menu.json", "file      {device}/menu.json")),
    ("the X50 pages handle Pair remote again", "handles the module row SETTINGS_REMOTE",
     _text_edit("apps/LumenProjector/host/activity/src/org/lumen/x50/projector/X50MenuPages.java",
                "            case SETTINGS_SLEEP_TIMER: return sleep();",
                "            case SETTINGS_REMOTE: return null;\n            case SETTINGS_SLEEP_TIMER: return sleep();")),
    ("SettingsRows opens Remote buttons again", "handles the module row SETTINGS_REMOTE_KEYS",
     _text_edit("apps/LumenProjector/core/src/org/lumen/projector/panel/SettingsRows.java",
                "            case VOICE_KEY: return VoiceKeyActivity.open(app);",
                "            case VOICE_KEY: return VoiceKeyActivity.open(app);\n            case SETTINGS_REMOTE_KEYS: return true;")),
]


def scratch_tree(root):
    """The parts check() reads, copied: devices/ and vendors/ (the family layers), the menu module's tables, the device
    app sources."""
    t = tempfile.mkdtemp(prefix="menu_layers_test.")
    for d in ("devices", "vendors"):
        shutil.copytree(os.path.join(root, d), os.path.join(t, d), symlinks=True,
                        ignore=shutil.ignore_patterns("research", "probe", "test", "certs", "image", "telegram", "*.apk"))
    for rel in (menu_layers.SPEC, menu_layers.FID):
        os.makedirs(os.path.dirname(os.path.join(t, rel)), exist_ok=True)
        shutil.copy(os.path.join(root, rel), os.path.join(t, rel))
    for src in menu_layers.DEVICE_SRC:     # those in vendors/ (the HAL adapters) came with it
        if os.path.isdir(os.path.join(root, src)) and not os.path.isdir(os.path.join(t, src)):
            shutil.copytree(os.path.join(root, src), os.path.join(t, src))
    return t


def main(argv):
    root = os.path.abspath(argv[0] if argv else os.path.join(HERE, "..", "..", ".."))
    errs = menu_layers.guard(root)
    for e in errs:
        print("FAIL " + e)
    if errs:
        return 1
    print("ok   menu layers: %d models, every one a layer on the base, no copies, shared rows in the base"
          % len(menu_layers.models(root)))
    # layer_with: a model's text resolves to the layer that holds it (the Z9X 3D modes are the z9x family's), a text two
    # layers of the chain hold is no place
    z9x = menu_layers.layer_with(os.path.join(root, "devices/g0082/menu.json"), '"sbs_2d",')
    try:
        menu_layers.layer_with(os.path.join(root, "devices/g0130/menu.json"), '"features": {')
        two = None
    except menu_layers.LayerError as e:
        two = str(e)
    if os.path.relpath(z9x, root) != layered.vendor_path(root, "lines/z9x/z9x.menu.json") or not two:
        print("FAIL layer_with: %s, %s" % (os.path.relpath(z9x, root), two))
        return 1
    print("ok   layer_with: a model's text found in the one layer that holds it")
    bad = 0
    for name, want, apply in MUTANTS:
        t = scratch_tree(root)
        try:
            apply(t)
            got = menu_layers.guard(t)
        except (AssertionError, KeyError) as e:
            got, bad = [], bad + 1
            print("FAIL mutant %s: cannot apply (%s)" % (name, e))
            continue
        finally:
            shutil.rmtree(t, ignore_errors=True)
        if any(want in g for g in got):
            print("ok   mutant killed: %s" % name)
        else:
            bad += 1
            print("FAIL mutant survived: %s (wanted %r, got %s)" % (name, want, got[:3]))
    print("menu_layers_test: %d of %d mutants killed" % (len(MUTANTS) - bad, len(MUTANTS)))
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
