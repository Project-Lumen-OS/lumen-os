#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""The Android power menu is one definition for every model.

Android's own power menu (the held KEYCODE_POWER where a family maps it to the menu) takes its entries from
config_globalActionsList and its power off / restart screen from layout/shutdown_dialog. Both live once in the one
framework RRO apps/overlays/framework (res/values/lumen_power_menu.xml, res/layout/shutdown_dialog.xml and its theme
values res/values/lumen_shutdown.xml) and reach every model through its recipe (apps/overlays/framework.layers), whose
top layer is the model's data folder (devices/<m>/overlays/framework, else its family's). Red when:
  - the shared list is not exactly power, restart (decision 2026-10-04: Power off and Restart; everything else
    is in Lumen's own power menu),
  - a model ships no framework RRO or more than one, or one that is not built from apps/overlays/framework,
  - a model's data folder gives one of the shared files (its own copy of the menu or the screen),
  - any other resource file defines config_globalActionsList (a family's own list again).

  python3 apps/overlays/framework/test/power_menu_test.py [--self-test]
"""
import os
import re
import shutil
import sys
import tempfile

G = os.path.abspath(os.path.join(os.path.dirname(__file__), "../../../.."))
sys.path.insert(0, os.path.join(G, "tools", "devices"))
import layered  # noqa: E402  (vendor_path: data of the vendor layer, named without the vendor)
# the line of the one image of devices/g0130 (its recipes, RRO data and build descriptor), found through that model
LINE_BUILD = os.path.relpath(layered.files(os.path.join(G, "devices", "g0130", "build.conf"))[1], G)
LINE_DIR = os.path.dirname(LINE_BUILD)
RRO = "apps/overlays/framework"
SHARED = ("res/values/lumen_power_menu.xml", "res/layout/shutdown_dialog.xml", "res/values/lumen_shutdown.xml")
LIST = RRO + "/res/values/lumen_power_menu.xml"
ENTRIES = ["power", "restart"]
ARRAY = re.compile(r'<string-array\s+name="config_globalActionsList"[^>]*>(.*?)</string-array>', re.S)


def asm(root):
    """tools/devices/assemble_app.py of the tree ROOT (a scratch copy in the self-test)."""
    sys.path.insert(0, os.path.join(root, "tools", "devices"))
    try:
        for m in ("assemble_app", "devices", "layered", "menu_layers", "patch_file"):
            sys.modules.pop(m, None)
        import assemble_app
        return assemble_app
    finally:
        sys.path.pop(0)


def models(root, a):
    """{model: [apps]} of every model folder with a build.conf (its effective apps= line)."""
    d = os.path.join(root, "devices")
    return {m: a.layered.effective(os.path.join(d, m, "build.conf")).get("apps", "").split()
            for m in sorted(os.listdir(d))
            if not m.startswith("_") and a.layered.exists(os.path.join(d, m, "build.conf"))
            and not a.layered.flag_off(os.path.join(d, m, "build.conf"), "apps")}


def check(root):
    errs = []
    a = asm(root)
    src = os.path.join(root, LIST)
    m = ARRAY.search(open(src, encoding="utf-8").read()) if os.path.isfile(src) else None
    got = re.findall(r"<item>\s*([^<\s]+)\s*</item>", m.group(1)) if m else None
    if got != ENTRIES:
        errs.append("%s: config_globalActionsList is %s, not %s" % (LIST, got, ENTRIES))
    for f in SHARED:
        if not os.path.isfile(os.path.join(root, RRO, f)):
            errs.append("%s/%s missing" % (RRO, f))
    rros, data = set(), set()
    ms = models(root, a)
    for name, apps in ms.items():
        mine = [x for x in apps if a.framework_overlay(root, name, x)]
        if len(mine) != 1:
            errs.append("%s ships %d framework RROs (%s), not one" % (name, len(mine), " ".join(mine) or "none"))
            continue
        d = a.framework_rro_data(root, name, mine[0])
        if not d:
            errs.append("%s: %s is not built from %s (its recipe: include apps/overlays/framework.layers)"
                        % (name, mine[0], RRO))
            continue
        rros.add(mine[0])
        data.add(d)
    for d in sorted(data):
        for f in SHARED:
            if os.path.isfile(os.path.join(root, d, f)):
                errs.append("%s/%s: a model's own copy of the shared %s/%s" % (d, f, RRO, f))
    for where in ("apps", "devices", "vendors"):
        for top, dirs, files in os.walk(os.path.join(root, where)):
            dirs[:] = [x for x in dirs if x not in ("build", "_baseline", ".git")]
            for f in files:
                if not f.endswith(".xml") or "/res/values" not in top.replace(os.sep, "/") + "/":
                    continue
                rel = os.path.relpath(os.path.join(top, f), root)
                if rel == LIST:
                    continue
                text = open(os.path.join(top, f), encoding="utf-8", errors="replace").read()
                if "config_globalActionsList" in text and ARRAY.search(text):
                    errs.append("%s defines config_globalActionsList: the list lives only in %s" % (rel, LIST))
    return errs, len(ms), sorted(rros)


def self_test():
    """Each mutant of a scratch copy (the shared RRO, the model data, the recipes, the registry) must turn the check
    red."""
    base = tempfile.mkdtemp(prefix="pmt_")
    try:
        def fresh():
            t = os.path.join(base, "t")
            shutil.rmtree(t, ignore_errors=True)
            for top in ("devices", "vendors"):
                shutil.copytree(os.path.join(G, top), os.path.join(t, top),
                                ignore=shutil.ignore_patterns("_baseline", "research", "*.png", "*.zip", "*.img"))
            shutil.copytree(os.path.join(G, "tools", "devices"), os.path.join(t, "tools", "devices"),
                            ignore=shutil.ignore_patterns("test", "__pycache__"))
            shutil.copytree(os.path.join(G, RRO), os.path.join(t, RRO), ignore=shutil.ignore_patterns("test"))
            # every recipe fragment under apps/ (.layers, .modules, .features: the framework RRO's and the ones other
            # recipes include, e.g. apps/overlays/tvsettings.layers, apps/updater/app.modules): the check parses every
            # recipe of every model
            frags = ["apps/app_dirs.tsv"]
            for top, dirs, files in os.walk(os.path.join(G, "apps")):
                dirs[:] = [x for x in dirs if x not in ("build", "test")]
                frags += [os.path.relpath(os.path.join(top, x), G) for x in files if x.endswith((".layers", ".modules", ".features"))]
            for f in frags:
                os.makedirs(os.path.dirname(os.path.join(t, f)), exist_ok=True)
                shutil.copy2(os.path.join(G, f), os.path.join(t, f))
            # the manifests the check reads to find each model's framework RRO
            for top, dirs, files in os.walk(os.path.join(G, "apps")):
                dirs[:] = [x for x in dirs if x != "build"]
                if "AndroidManifest.xml" in files:
                    dst = os.path.join(t, os.path.relpath(top, G))
                    os.makedirs(dst, exist_ok=True)
                    shutil.copy2(os.path.join(top, "AndroidManifest.xml"), dst)
            return t

        def edit(t, rel, old, new):
            p = os.path.join(t, rel)
            layered.unfold(p)   # a descriptor of the scratch copy as its own file (the file wins over the TOML table)
            s = open(p, encoding="utf-8").read()
            assert old in s, (rel, old)
            open(p, "w", encoding="utf-8").write(s.replace(old, new, 1))

        def own(t, rel):
            p = os.path.join(t, rel)
            os.makedirs(os.path.dirname(p), exist_ok=True)
            shutil.copy2(os.path.join(t, RRO, "res", rel.split("/res/", 1)[1]), p)

        z9x = layered.vendor_path(G, "lines/z9x/overlays/framework/res/values/config.xml")
        x50 = layered.vendor_path(G, "platforms/mt9681/overlays/framework") + "/res/values/lumen_power_menu.xml"
        mutants = [
            ("a third entry in the shared list", lambda t: edit(t, LIST, "<item>restart</item>",
                                                                 "<item>restart</item><item>screenshot</item>"),
             "not ['power', 'restart']"),
            ("restart dropped from the shared list", lambda t: edit(t, LIST, "<item>restart</item>", ""),
             "not ['power', 'restart']"),
            ("the shared power off screen gone",
             lambda t: os.remove(os.path.join(t, RRO, "res/layout/shutdown_dialog.xml")),
             RRO + "/res/layout/shutdown_dialog.xml missing"),
            ("the X50 family's own copy of the list",
             lambda t: own(t, x50), x50 + ": a model's own copy"),
            ("the HB's own power off screen",
             lambda t: own(t, LINE_DIR + "/overlays/framework/res/layout/shutdown_dialog.xml"),
             LINE_DIR + "/overlays/framework/res/layout/shutdown_dialog.xml: a model's own copy"),
            ("a family list back in the Z9X config.xml",
             lambda t: edit(t, z9x, "<resources>",
                            '<resources><string-array name="config_globalActionsList"><item>power</item></string-array>'),
             z9x + " defines config_globalActionsList"),
            ("a model without its framework RRO",
             lambda t: edit(t, layered.vendor_path(G, "lines/rs30/rs30.build.conf"), "LumenPowerOverlay ", ""), "ships 0 framework RROs"),
            ("a model with two framework RROs",
             lambda t: edit(t, LINE_BUILD, "LumenFrameworkOverlay ",
                            "LumenFrameworkOverlay LumenFrameworkOverlay "), "ships 2 framework RROs"),
            ("the Play 6 RRO built from a folder of its own",
             lambda t: edit(t, "devices/g0058/app/LumenFrameworkOverlay.layers",
                            "include   apps/overlays/framework.layers\n", "base      devices/g0058/overlays/framework\n"),
             "LumenFrameworkOverlay is not built from apps/overlays/framework"),
        ]
        bad = 0
        for name, fn, want in mutants:
            t = fresh()
            fn(t)
            errs, _, _ = check(t)
            hit = any(want in e for e in errs)
            print("  %s: %s" % ("killed" if hit else "SURVIVED", name))
            bad += not hit
        t = fresh()
        errs, n, _ = check(t)
        if errs:
            print("  the unchanged scratch copy is red: %s" % errs[0])
            bad += 1
        print("self-test: %d of %d mutants killed" % (len(mutants) - bad, len(mutants)))
        return bad
    finally:
        shutil.rmtree(base, ignore_errors=True)


def main(argv):
    errs, n, rros = check(G)
    for e in errs:
        print("power_menu: RED " + e)
    print("power_menu: %d models, framework RROs %s from %s, one list (%s) and one power off / restart screen: %s"
          % (n, " ".join(rros), RRO, ", ".join(ENTRIES), "RED" if errs else "OK"))
    rc = 1 if errs else 0
    if "--self-test" in argv:
        rc |= 1 if self_test() else 0
    return rc


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
