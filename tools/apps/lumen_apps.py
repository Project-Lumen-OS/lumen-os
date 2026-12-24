# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""The recipes and the menus of the apps, for the tests that are Python. Every answer comes from tools/apps/app, so there is one
reader of a recipe and of a menu, the one that the packages are built with. Paths go in and come back as absolute ones."""
import json
import os
import re
import subprocess

HERE = os.path.dirname(os.path.abspath(__file__))
TREE = os.path.dirname(os.path.dirname(HERE))


class AppsError(Exception):
    pass


def ask(root, *words):
    r = subprocess.run(["sh", os.path.join(HERE, "app"), "--root", root] + list(words), capture_output=True)
    if r.returncode:
        raise AppsError(r.stderr.decode("utf-8", "replace").strip())
    return r.stdout.decode("utf-8")


def _rows(root, *words):
    return [line.split("\t") for line in ask(root, *words).splitlines()]


def _split(path):
    """The checkout of a file below devices/ or vendors/, and its name there."""
    path = os.path.abspath(path)
    for top in ("devices", "vendors"):
        at = path.rfind(os.sep + top + os.sep)
        if at >= 0:
            return path[:at], path[at + 1:].replace(os.sep, "/")
    raise AppsError("%s: no layer of a menu" % path)


# ---------------------------------------------------------------- recipes
def all_recipes(root):
    """[(model, app, file)] of every recipe in the folders of the models."""
    return [(m, a, os.path.join(root, f)) for m, a, f in _rows(root, "recipes")]


def recipes(root, model):
    return {a: os.path.join(root, f) for _, a, f in _rows(root, "recipes", model)}


def recipe(root, model, app):
    """The lines of the recipe as [[word, name, ...]]. APP may be the file of a recipe."""
    app = os.path.relpath(app, root) if os.path.isabs(app) else app
    return [line.split() for line in ask(root, "recipe", model, app).splitlines()]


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
    """The file with the manifest of a recipe: the one of the last layer that has one. A patch is not in it, see files()."""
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


def folders(every):
    """{app: [folder]}: the folders of an app, by apps/app_dirs.tsv and by the last layer of its recipes below apps/ and support/."""
    out = {}
    with open(os.path.join(TREE, "apps", "app_dirs.tsv"), encoding="utf-8") as f:
        for row in (line.rstrip("\n").split("\t") for line in f if not line.startswith("#")):
            if len(row) >= 2:
                out.setdefault(row[0], []).append(row[1])
    for (_, app), lines in every.items():
        for x in lines:
            if x[0] == "top" and x[1].startswith(("apps/", "support/")) and x[1] not in out.setdefault(app, []):
                out[app].append(x[1])
    return out


def files(root, model, app):
    """{name in the app: file of the checkout that it is}. A file that a patch has changed names both."""
    return dict(_rows(root, "files", model, app))


def tree(root, model, app, out):
    ask(root, "tree", model, app, out)
    return out


def image_apps(root):
    """{model: [app]}: the apps that the image of each model has."""
    out = {}
    for m, a in _rows(root, "image-apps"):
        out.setdefault(m, []).append(a)
    return out


def folder(root, app):
    return ask(root, "folder", app).strip()


def patch(root, file, diff):
    """The text of FILE with DIFF, which has to fit exactly."""
    return ask(root, "patch", file, diff)


# ---------------------------------------------------------------- menus
def is_menu(path):
    """True for devices/<model>/menu.json, the own layer of a model."""
    d, name = os.path.split(os.path.abspath(path))
    return name == "menu.json" and os.path.basename(os.path.dirname(d)) == "devices" and not os.path.basename(d).startswith("_")


def menu_text(path):
    return ask(_split(path)[0], "menu", _split(path)[1])


def menu(path):
    """The finished menu of the model whose own layer is PATH."""
    return json.loads(menu_text(path))


def layers(path):
    """The files of the layers from the widest to PATH."""
    root, name = _split(path)
    return [os.path.join(root, f) for f in ask(root, "menu-layers", name).splitlines()]


def chain(path):
    """[(file, layer)] of layers()."""
    out = []
    for p in layers(path):
        with open(p, encoding="utf-8") as f:
            out.append((p, json.load(f)))
    return out


def models(root):
    """The models with a menu."""
    d = os.path.join(root, "devices")
    return sorted(m for m in os.listdir(d) if is_menu(os.path.join(d, m, "menu.json")) and os.path.isfile(os.path.join(d, m, "menu.json")))


def layer_with(path, text):
    """The one layer of PATH that has TEXT, exactly once: where a test that breaks a menu has to change it."""
    hits = []
    for p in layers(path):
        with open(p, encoding="utf-8") as f:
            n = f.read().count(text)
        if n:
            hits.append((p, n))
    if len(hits) != 1 or hits[0][1] != 1:
        raise AppsError("%s: %r is in %s" % (path, text[:80], ", ".join("%s %d times" % h for h in hits) or "no layer"))
    return hits[0][0]


def copy_menu(src, dst):
    """Writes the finished menu of SRC to DST, a file or a folder, so a copy of a few files has it without its layers."""
    if os.path.isdir(dst):
        dst = os.path.join(dst, "menu.json")
    with open(dst, "w", encoding="utf-8") as f:
        f.write(menu_text(src))
    return dst


def read_text(path):
    """PATH as the package has it: the finished menu for the own layer of a model, a table of texts without its references
    to the shared ones, and any other file as it is."""
    if is_menu(path):
        return menu_text(path)
    if re.search(r"[/\\]res[/\\]values[^/\\]*[/\\][^/\\]+\.xml$", path):
        import importlib.util
        s = importlib.util.spec_from_file_location("res_strings", os.path.join(TREE, "tools", "i18n", "res_strings.py"))
        m = importlib.util.module_from_spec(s)
        s.loader.exec_module(m)
        return m.text(path)
    with open(path, encoding="utf-8") as f:
        return f.read()


def adapter_source(root, adapter):
    """The source file of the adapter that a menu names. The menu has the place that it had when the menu last changed: the
    adapters of apps/LumenProjector/vendor/<vendor>/<family> are in vendors/<vendor>/hal/<family> now."""
    old = "apps/LumenProjector/vendor/"
    if not os.path.exists(os.path.join(root, adapter)) and adapter.startswith(old) and "/" in adapter[len(old):]:
        v, rest = adapter[len(old):].split("/", 1)
        return "vendors/%s/hal/%s" % (v, rest)
    return adapter
