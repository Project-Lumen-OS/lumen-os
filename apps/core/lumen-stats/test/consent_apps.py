#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""consent_apps.py TREE: MODEL, -, - and the packages of the apps in the image of each model that take part in the statistics: a module of their
recipe says consent=statistics in its module.conf. The build writes the Projector and the Updater into every image that has them
(ro.lumen.stats.apps, image-plan/layer/FORMAT.md). Another app with such a module would be missing there and send without having asked, so
that is an error here."""
import os
import re
import sys

G = os.path.abspath(sys.argv[1])
sys.path.insert(0, os.path.join(G, "tools", "apps"))
import lumen_apps  # noqa: E402  (one reader of recipes and menus, tools/apps/app)

KNOWN = {"LumenProjector", "LumenUpdater"}
every = lumen_apps.every_recipe(G)


def text(rel):
    with open(os.path.join(G, rel), encoding="utf-8") as f:
        return f.read()


def takes_part(lines):
    return any(x[0] == "module" and re.search(r"(?m)^consent=statistics$", text(x[1] + "/module.conf")) for x in lines)


bad = 0
for model, apps in sorted(lumen_apps.image_apps(G).items()):
    found = {a: lumen_apps.recipe_of(every, model, a) for a in apps}
    mine = {a: lines for a, lines in found.items() if lines and takes_part(lines)}
    if set(mine) != KNOWN & set(apps):
        print("consent_apps: the image of %s says %s, and these apps have a module with consent=statistics: %s"
              % (model, " ".join(sorted(KNOWN & set(apps))), " ".join(sorted(mine))), file=sys.stderr)
        bad = 1
    packages = [re.search(r'<manifest\b[^>]*?\bpackage="([^"]+)"', re.sub(r"(?s)<!--.*?-->", "", text(lumen_apps.manifest(G, lines)))).group(1)
                for lines in mine.values()]
    print("%s\t-\t-\t%s" % (model, ",".join(sorted(packages))))
sys.exit(bad)
