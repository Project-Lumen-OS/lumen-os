#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""cast_models.py: screen casting is ONE shared feature on every model (2026-11-21). Checks that rule on the tree.

  cast_models.py [--root DIR]     exit 1 with every problem named

For every model with an image:
  - its apps have the Miracast sink (LumenMiracast, the stock screen mirroring's place: a priv-app, so it cannot come from
    the Store) and its Wi-Fi Direct TV device type (LumenWifiP2pOverlay);
  - the image has the sink's privileged and default permission files;
  - its apps have none of the Store (2026-12-16: the image is bare like stock, the user installs
    Lumen AirPlay with the casting screen, Lumen Play with its DLNA renderer and the network API app from the Store);
and for every one with a table [cast] (the casting screen finds its row by the vendor's model code, the tile is in its menu):
  - it says airplay=1 and miracast=1 and mirror_4k=0|1, and no other key;
  - the menu profile (devices/<c>/menu.json) names the quick menu tile "mirroring" and the All settings row
    "settings.casting".
The table of the casting screen, apps/airplay/assets/cast/models.tsv, is made of the same words by the task modelTables.
"""
import argparse
import os
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
sys.path[:0] = [os.path.join(ROOT, "tools", "devices"), os.path.join(ROOT, "tools", "apps")]
import image_plan  # noqa: E402
import layered  # noqa: E402
import lumen_apps  # noqa: E402  (one reader of recipes and menus, tools/apps/app)

KEYS = ("airplay", "miracast", "mirror_4k")
APPS = ("LumenMiracast", "LumenWifiP2pOverlay")
# the apps the Store installs (catalog format 4): never in an image
STORE_APPS = ("LumenAirPlay", "LumenPlay")
STORE_MODULE = "LumenModule"   # how the name of every module of the Store begins (the repository lumen-modules)
OVERLAYS = ("platform/image/etc/privapp-permissions-lumen-miracast.xml", "platform/image/etc/lumen-miracast-default-permissions.xml")
FEATURES = ("mirroring", "settings.casting")


def table(root, c, kind):
    return layered.effective(os.path.join(root, "devices", c, kind + ".conf"))


def image_models(root):
    """Every model with an image: each ships the receivers (Lumen's own apps are no capability)."""
    return [c for c in layered.models(root) if table(root, c, "build")]


def devices(root):
    """Those with casting data. A model without it (KD11CN) runs the receivers on the defaults of the casting screen."""
    return [c for c in image_models(root) if table(root, c, "cast")]


def problems(root):
    bad = []
    for c in image_models(root):
        apps = table(root, c, "device").get("apps", "").split()
        for a in APPS:
            if a not in apps:
                bad.append("%s: its apps lack %s" % (c, a))
        # the bare image: AirPlay, Lumen Play (DLNA, Send) and the modules come from the Store; the casting
        # screen shows the receivers a unit has
        for a in apps:
            if a in STORE_APPS or a.startswith(STORE_MODULE):
                bad.append("%s: its apps have %s, which the Store installs (the image is bare)" % (c, a))
        placed = image_plan.plan(c, root).sources()
        for o in OVERLAYS:
            if o not in placed:
                bad.append("%s: the image lacks %s" % (c, o))
        cast = table(root, c, "cast")
        if not cast:
            continue
        extra = sorted(set(cast) - set(KEYS))
        if extra:
            bad.append("%s: [cast] has unknown keys %s" % (c, ", ".join(extra)))
        for k in ("airplay", "miracast"):
            if cast.get(k) != "1":
                bad.append("%s: [cast] %s=%s, every model has every receiver" % (c, k, cast.get(k)))
        if cast.get("mirror_4k") not in ("0", "1"):
            bad.append("%s: [cast] mirror_4k must be 0 or 1" % c)
        menu = os.path.join(root, "devices", c, "menu.json")
        feats = lumen_apps.menu(menu).get("features", {}) if os.path.isfile(menu) else {}
        for f in FEATURES:
            if f not in feats:
                bad.append("%s: menu.json features lack %s" % (c, f))
    return bad


def main(argv):
    ap = argparse.ArgumentParser()
    ap.add_argument("--root", default=ROOT)
    a = ap.parse_args(argv)
    bad = problems(a.root)
    for b in bad:
        print("cast_models: " + b)
    print("cast_models: %s, %d models with casting data" % ("RED" if bad else "OK", len(devices(a.root))))
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
