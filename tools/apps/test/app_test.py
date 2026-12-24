#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""tools/apps/app and lumen_apps.py on this checkout and on changed copies of it, as the other tests use them. The rules of a recipe and of a
menu are tested where they are (image-plan, appSourceTest)."""
import json
import os
import shutil
import sys
import tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.dirname(HERE))
import lumen_apps  # noqa: E402

G = lumen_apps.TREE
MENU = os.path.join(G, "devices/g0082/menu.json")
bad = 0


def ok(name, good, detail=""):
    global bad
    print("%s %s%s" % ("ok  " if good else "FAIL", name, "" if good else "\n" + str(detail)))
    bad += not good


def refused(what, action):
    try:
        action()
    except lumen_apps.AppsError as e:
        return ok("refused: " + what, what in str(e), e)
    ok("refused: " + what, False, "nothing was refused")


every = lumen_apps.every_recipe(G)
one = lumen_apps.recipe(G, "g0111", "LumenProjector")
ok("one recipe and all recipes say the same", [x if x[0] != "module" else ["module", os.path.basename(x[1])] for x in every["g0111", "LumenProjector"]] == one)
ok("each recipe that is listed can be read", {(m, a) for m, a, _ in lumen_apps.all_recipes(G)} == {k for k in every if k[0] != "-"})
ok("an app with a recipe of its own", lumen_apps.recipe_of(every, "g0111", "LumenHome") == every["-", "LumenHome"] and lumen_apps.folder(G, "LumenHome") == "apps/home")
ok("the overlay of the framework is known by its recipe", lumen_apps.is_framework_overlay(G, every, "g0111", "LumenPowerOverlay") and not lumen_apps.is_framework_overlay(G, every, "g0111", "LumenHome"))
text = lumen_apps.menu_text(MENU)
names = [os.path.relpath(p, G) for p in lumen_apps.layers(MENU)]
ok("a menu begins at the widest layer and ends at the own one", names[0] == "devices/_menu/base.menu.json" and names[-1] == "devices/g0082/menu.json", names)
ok("the finished menu has no layers any more", "include" not in json.loads(text) and json.loads(text)["device"], text[:200])
with tempfile.TemporaryDirectory() as t:
    tree = lumen_apps.tree(G, "g0082", "LumenProjector", os.path.join(t, "tree"))
    files = lumen_apps.files(G, "g0082", "LumenProjector")
    made = {os.path.relpath(os.path.join(d, f), tree) for d, _, fs in os.walk(tree) for f in fs}
    ok("the tree has the files that are listed", made - {"BUILD_VERSION"} == set(files), made ^ set(files))
    with open(os.path.join(tree, "assets/lumen_menu/menu.json"), encoding="utf-8") as f:
        ok("and the finished menu", f.read() == text)
    refused("there is something already", lambda: lumen_apps.tree(G, "g0082", "LumenProjector", tree))
    view = os.path.join(t, "view")
    lumen_apps.ask(G, "menu-view", view)
    with open(os.path.join(view, "devices/g0082/menu.json"), encoding="utf-8") as f:
        ok("the view has the finished menu in the place of the layer", f.read() == text and os.path.islink(os.path.join(view, "apps")))
    ok("and is a checkout that can be asked again", lumen_apps.menu_text(os.path.join(view, "devices/g0082/menu.json")) == text)
    copy = os.path.join(t, "copy")
    for top in ("devices", "vendors"):
        shutil.copytree(os.path.join(G, top), os.path.join(copy, top), ignore=shutil.ignore_patterns("research", "image", "*.png"))
    own = os.path.join(copy, "devices/g0082/menu.json")
    with open(own, encoding="utf-8") as f:
        layer = json.load(f)
    layer["include"] = "devices/_menu/none.json"
    with open(own, "w", encoding="utf-8") as f:
        json.dump(layer, f)
    refused("devices/_menu/none.json", lambda: lumen_apps.menu(own))
    ok("the other models of the copy are as before", lumen_apps.menu_text(os.path.join(copy, "devices/g0111/menu.json")) == lumen_apps.menu_text(os.path.join(G, "devices/g0111/menu.json")))
refused("no such word", lambda: lumen_apps.ask(G, "nothing"))
refused("NoApp of g0111 has no recipe", lambda: lumen_apps.recipe(G, "g0111", "NoApp"))
print("app_test: %s" % ("%d FAILED" % bad if bad else "all good"))
sys.exit(1 if bad else 0)
