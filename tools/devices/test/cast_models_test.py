#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Tests of tools/devices/cast_models.py (screen casting on every model) and tools/devices/airplay_source.py (the
GPL source zip). python3 tools/devices/test/cast_models_test.py ; exit 0 = all passed."""
import os
import shutil
import subprocess
import sys
import tempfile
import zipfile

G = os.path.dirname(os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__)))))
sys.path.insert(0, os.path.join(G, "tools", "devices"))
import airplay_source  # noqa: E402
import cast_models  # noqa: E402
import layered  # noqa: E402  (vendor_path: data of the vendor layer, named without the vendor)

fails = runs = 0


def ok(what, cond):
    global fails, runs
    runs += 1
    if not cond:
        fails += 1
        print("FAIL " + what)


def copy_tree():
    """The parts of the tree cast_models reads: what the models are, their menus and their plans."""
    t = tempfile.mkdtemp()
    for c in layered.models(G):
        os.makedirs(os.path.join(t, "devices", c))
        for f in ("model.toml", "menu.json"):
            if os.path.isfile(os.path.join(G, "devices", c, f)):
                shutil.copy(os.path.join(G, "devices", c, f), os.path.join(t, "devices", c, f))
    shutil.copytree(os.path.join(G, "vendors"), os.path.join(t, "vendors"))
    shutil.copytree(os.path.join(G, "devices", "_menu"), os.path.join(t, "devices", "_menu"))   # the menu base layer
    shutil.copytree(os.path.join(G, "image-plan", "layer", "plans"), os.path.join(t, "image-plan", "layer", "plans"))
    return t


def edit(root, rel, old, new):
    p = os.path.join(root, rel)
    if p.endswith(".conf"):
        layered.unfold(p)   # a table of the scratch copy as a file of its own, which then counts
    s = open(p, encoding="utf-8").read()
    assert old in s, (rel, old)
    open(p, "w", encoding="utf-8").write(s.replace(old, new))


def red(root):
    return bool(cast_models.problems(root))


def main():
    ok("the tree is green", not red(G))
    devs = cast_models.devices(G)
    # every registry model with a build recipe, by the registry's own reader (no hand count: G0170 made it ten)
    import devices as registry
    built = sorted(c for c in registry.load(G) if layered.exists(os.path.join(G, "devices", c, "build.conf")))
    ok("every shipping device is checked", cast_models.image_models(G) == built and len(built) >= 10)
    ok("every model but one has casting data", len(devs) == len(built) - 1)
    vp = lambda rel: layered.vendor_path(G, rel)  # noqa: E731
    xu, tm = vp("lines/x50-ultra/x50-ultra.device.conf"), vp("lines/titan/titan.menu.json")
    cases = [
        ("a model without Miracast", "devices/g0111/cast.conf", "miracast=1", "miracast=0"),
        ("a model without AirPlay", "devices/h0063/cast.conf", "airplay=1", "airplay=0"),
        ("an unknown cast key", "devices/g0130/cast.conf", "mirror_4k=1", "mirror_4k=1\nhdcp=1"),
        ("a bad 4K flag", "devices/g0082/cast.conf", "mirror_4k=1", "mirror_4k=yes"),
        ("an HB recipe without the sink", os.path.relpath(layered.files(os.path.join(G, "devices/g0130/device.conf"))[1], G),
         " LumenMiracast ", " "),
        ("a TITAN recipe with AirPlay (a Store app)", vp("lines/titan/titan.device.conf"), " LumenMiracast ",
         " LumenMiracast LumenAirPlay "),
        ("an HB recipe with the network API app",
         os.path.relpath(layered.files(os.path.join(G, "devices/g0130/device.conf"))[1], G), " LumenMiracast ",
         " LumenMiracast LumenModuleNetApi "),
        ("an X50 recipe without the P2P overlay", xu, " LumenWifiP2pOverlay ", " "),
        ("an image without the sink permissions", "image-plan/layer/plans/g0155.tsv",
         "platform/image/etc/lumen-miracast-default-permissions.xml", "platform/image/etc/x.xml"),
        ("a model with Lumen Play in its image", xu, " LumenMiracast ", " LumenMiracast LumenPlay "),
        ("a profile without the casting row", "devices/g0058/menu.json", '  "off": {\n', '  "off": {\n    "settings.casting": "mutant",\n'),
        ("a profile without the mirroring tile", "devices/h0062/menu.json", '"include": "%s",\n' % tm,
         '"include": "%s",\n  "off": {"mirroring": "mutant"},\n' % tm),
    ]
    for what, rel, old, new in cases:
        t = copy_tree()
        try:
            edit(t, rel, old, new)
            ok("red: " + what, red(t))
        finally:
            shutil.rmtree(t)
    # the command line: check is green on the tree
    r = subprocess.run([sys.executable, "-B", os.path.join(G, "tools", "devices", "cast_models.py"), "--root", G],
                       capture_output=True, text=True)
    ok("check exit 0 on the tree: " + r.stdout[-200:], r.returncode == 0)
    # the source zip: the app, its native part, the modules, no binaries, same bytes twice
    d = tempfile.mkdtemp()
    try:
        a, b = os.path.join(d, "a.zip"), os.path.join(d, "b.zip")
        airplay_source.build(G, a)
        airplay_source.build(G, b)
        ok("source zip is reproducible", open(a, "rb").read() == open(b, "rb").read())
        names = zipfile.ZipFile(a).namelist()
        for need in ("apps/airplay/src/org/lumen/airplay/CastActivity.java", "apps/airplay/LICENSE",
                     "apps/airplay/jni/build_native.sh", "apps/airplay/NOTICE", ".gitmodules",
                     "apps/airplay/app.layers", "apps/core/lumen-ui/src/org/lumen/ui/Palette.java",
                     "apps/core/lumen-icons/res/drawable/lumen_ic_tiles.xml", "README-SOURCE.txt",
                     "image-plan/gradle/apps.gradle.kts", "image-plan/src/main/kotlin/org/lumen/imageplan/appsource/Assembler.kt",
                     "image-plan/packaging-tasks/src/main/kotlin/org/lumen/gradle/apps/NativeLibraries.kt", "build-logic/build.gradle.kts", "gradlew",
                     "gradle/verification-metadata.xml",
                     "apps/airplay/test/run.sh"):
            ok("source zip has " + need, need in names)
        # the sources of others are named by the commits that the repository really has
        links = subprocess.run(["git", "-C", G, "ls-tree", "HEAD", "apps/third_party/"], capture_output=True, text=True).stdout.split()
        with open(os.path.join(G, "apps/airplay/NOTICE"), encoding="utf-8") as f:
            notice = f.read()
        for commit, name in zip(links[2::4], links[3::4]):
            ok("NOTICE has the commit of " + name, commit[:8] in notice)
        ok("source zip has the patches", any(n.startswith("apps/airplay/jni/patches/uxplay/") for n in names))
        ok("source zip has no binary", not any(n.endswith((".so", ".apk", ".ttf")) or "/lib/" in n for n in names))
    finally:
        shutil.rmtree(d)
    print("%s cast_models_test: %d/%d" % ("OK" if fails == 0 else "RED", runs - fails, runs))
    return 1 if fails else 0


if __name__ == "__main__":
    sys.exit(main())
