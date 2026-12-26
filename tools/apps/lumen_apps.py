# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""The recipes and the menus of the apps, for the generators that are Python (tools/devices/cec_defaults.py, vendors/xgimi/tools/hal/derive.py).
Every answer comes from tools/apps/app, so there is one reader of a recipe and of a menu, the one that the packages are built with."""
import json
import os
import subprocess

HERE = os.path.dirname(os.path.abspath(__file__))


class AppsError(Exception):
    pass


def ask(root, *words):
    r = subprocess.run(["sh", os.path.join(HERE, "app"), "--root", root] + list(words), capture_output=True)
    if r.returncode:
        raise AppsError(r.stderr.decode("utf-8", "replace").strip())
    return r.stdout.decode("utf-8")


def _rows(root, *words):
    return [line.split("\t") for line in ask(root, *words).splitlines()]


# ---------------------------------------------------------------- recipes
def all_recipes(root):
    """[(model, app, file)] of every recipe in the folders of the models."""
    return [(m, a, os.path.join(root, f)) for m, a, f in _rows(root, "recipes")]


def every_recipe(root):
    """{(model, app): [[word, name, ...]]} of all recipes, those beside the sources of an app with - as the model. A module is
    there with its folder. One call for all of them, because each call starts a Java."""
    out = {}
    for m, a, line in _rows(root, "every-recipe"):
        out.setdefault((m, a), []).append(line.split())
    return out


def recipe_of(every, model, app):
    """The recipe out of every_recipe() that MODEL builds APP with, or None."""
    return every.get((model, app)) or every.get(("-", app))


def manifest(root, lines):
    """The file with the manifest of a recipe: the one of the last layer that has one. A patch is not in it."""
    for line in [x for x in lines if x[0] == "top"] + [x for x in reversed(lines) if x[0] in ("base", "file")]:
        if line[0] == "file" and line[2] == "AndroidManifest.xml":
            return line[1]
        if line[0] != "file" and os.path.isfile(os.path.join(root, line[1], "AndroidManifest.xml")):
            return line[1] + "/AndroidManifest.xml"
    return None


FRAMEWORK = "apps/overlays/framework"


def framework_data(every, model, app):
    """The folder with the data of MODEL, if its recipe of APP makes the one overlay of the framework, else None."""
    lines = recipe_of(every, model, app) or []
    if not any(x[0] == "base" and x[1] == FRAMEWORK for x in lines):
        return None
    return next((x[1] for x in lines if x[0] == "top"), None)


def is_framework_overlay(root, every, model, app):
    """True if APP of MODEL replaces resources of the framework itself: by its manifest, or because others make the one overlay of the
    framework under this name."""
    if any(framework_data(every, m, a) for m, a in every if a == app):
        return True
    man = manifest(root, recipe_of(every, model, app) or [])
    if not man:
        return False
    with open(os.path.join(root, man), encoding="utf-8") as f:
        return 'android:targetPackage="android"' in f.read()


# ---------------------------------------------------------------- menus
def menu(root, name):
    """The finished menu of a layer, such as devices/g0082/menu.json."""
    return json.loads(ask(root, "menu", name))
