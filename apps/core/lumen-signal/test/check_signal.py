#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""lumen-signal checks that need the files, not the JVM (./gradlew :lumen-signal:check runs it):
1. data: every signal.tsv and signal.model.tsv names only known HAL items, once each, never the banned vendor calls
   (IGmpf 194 isPlayingHDRVideo, IGmpf 275 light sensor, IGmpf2 252 laser current); every app recipe with module
   lumen-signal ships the tables of its model as assets/lumen_signal/items.tsv and model.tsv; every profile with
   signal.panel has a signal.tsv. Which rows each model has: ModelRowsTest;
2. the HDMI receiver: hdmi_format is a row only where the image ships the bridge, with its port map, and the script serves
   exactly those models. What the script does to the receiver: hdmirx_bridge_test.sh.
"""
import glob
import os
import re
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
MOD = os.path.dirname(HERE)
G = os.path.abspath(os.path.join(MOD, "..", "..", ".."))
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "..", "..", "tools", "devices"))
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "..", "..", "tools", "apps"))
import lumen_apps  # noqa: E402  (one reader of recipes and menus, tools/apps/app)
bad = []


def ok(what, cond):
    if cond:
        print("ok   " + what)
    else:
        print("FAIL " + what)
        bad.append(what)


def read(p):
    return lumen_apps.read_text(p)


items_src = read(os.path.join(MOD, "src/org/lumen/signal/SignalItem.java"))
hal = {t for t, h, b in re.findall(r'\("([a-z_]+)", (true|false), ReadSpeed\.[A-Z_]+, (?:true|false)(?:, (true|false))?\)',
                                   items_src) if h == "true" or b == "true"}
ok("SignalItem: HAL items found (%d)" % len(hal), len(hal) >= 9)
BANNED = re.compile(r"IGmpf 194|IGmpf 275|IGmpf2 252|isPlayingHDRVideo|getCurHwCurrent|LightSensor", re.I)
sys.path.insert(0, os.path.join(G, "tools", "devices"))
import layered  # noqa: E402  (a model's data: its own file, else its family's, devices/README.md)
models = sorted(c for c in os.listdir(os.path.join(G, "devices")) if layered.exists(os.path.join(G, "devices", c, "device.conf")))
have = {c: layered.find(os.path.join(G, "devices", c, "device.conf"), "signal.tsv") for c in models}
own = {c: layered.find(os.path.join(G, "devices", c, "device.conf"), "signal.model.tsv") for c in models}
ok("signal.tsv of 8 models (%d)" % len([c for c in have if have[c]]), len([c for c in have if have[c]]) >= 8)
for p in sorted(set(p for p in list(have.values()) + list(own.values()) if p)):
    c = os.path.relpath(p, G)
    rows = [l.split("\t") for l in read(p).splitlines() if l and not l.startswith("#") and not l.startswith("item\t")]
    toks = [r[0][1:] if p.endswith(".model.tsv") and r[0].startswith("-") else r[0] for r in rows]
    ok("%s: known HAL items, once each" % c, all(t in hal for t in toks) and len(toks) == len(set(toks)) and toks)
    ok("%s: no banned vendor call" % c, not BANNED.search(read(p)))
for j in glob.glob(os.path.join(G, "devices/*/menu.json")):
    c = os.path.basename(os.path.dirname(j))
    if '"signal.panel"' in read(j):
        ok("%s: profile has signal.panel and a signal.tsv" % c, bool(have.get(c)))
for (c, app), lines in sorted(lumen_apps.every_recipe(G).items()):
    if c == "-":
        continue
    rec = "%s of %s" % (app, c)
    r = "".join("%-9s %s\n" % (x[0], " ".join(x[1:])) for x in lines)
    if not re.search(r"^module\s+lumen-signal\s*$", r, re.M):
        continue
    for asset, table in (("items", have.get(c) or os.path.join(G, "devices", c, "signal.tsv")), ("model", own.get(c))):
        shipped = re.findall(r"^file\s+(\S+)\s+assets/lumen_signal/%s\.tsv\s*$" % asset, r, re.M)
        ok("%s: %s.tsv of the panel is %s" % (rec, asset, shipped), shipped == ([os.path.relpath(table, G)] if table else []))
    ok("%s: names lumen-icons (dependency)" % rec, re.search(r"^module\s+lumen-icons", r, re.M) is not None)
    ok("%s: names lumen-ui (dependency)" % rec, re.search(r"^module\s+lumen-ui\s*$", r, re.M) is not None)

# the HDMI receiver bridge: every registry model whose rows (its own or its family's) have hdmi_format and that has an
# image is served by the script, so a new model is data only
import devices as registry  # noqa: E402
import image_plan  # noqa: E402
want_models = set()
for c, d in registry.load(G).items():
    if d.get("image") == "none" or not have.get(c):               # image=none: no image recipe yet
        continue
    row = layered.signal_rows(os.path.join(G, "devices", c, "device.conf")).get("hdmi_format")
    files = image_plan.plan(c, G).files()
    ships = files.get("etc/init/lumen_hdmirx.rc") == "apps/core/lumen-signal/image/lumen_hdmirx.rc" \
        and files.get("etc/lumen/lumen_hdmirx.sh") == "apps/core/lumen-signal/image/lumen_hdmirx.sh"
    ok("%s: hdmi_format %s and the image %s the bridge" % (c, "listed" if row else "not listed", "ships" if ships else "does not ship"),
       bool(row) == ships)
    if row:
        want_models |= set(d["models"])
        ok("%s: hdmi_format names its port map" % c, re.search(r"\bports=\d:\d(,\d:\d)*\b", row[1]) is not None)
served = re.search(r'^MODELS="([^"]*)"', read(os.path.join(MOD, "image/lumen_hdmirx.sh")), re.M)
# plus the codes an image puts on the list itself at compose (its plan has the word ADD_CODE: tools/devices/layered.py)
have_models = set(served.group(1).split()) | set(layered.added_codes(G)) if served else set()
ok("bridge script: MODELS = the registry models with hdmi_format and an image (%s)" % " ".join(sorted(want_models ^ have_models)),
   have_models == want_models)

print(("ok   " if not bad else "FAIL ") + "check_signal: %d problem(s)" % len(bad))
sys.exit(1 if bad else 0)
