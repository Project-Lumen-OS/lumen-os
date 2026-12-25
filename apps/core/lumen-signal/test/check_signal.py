#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""lumen-signal checks that need the files, not the JVM (./gradlew :lumen-signal:check runs it):
1. texts: res/values and res/values-ru hold exactly the SignalText keys, with the same %N$s arguments; plain words
   (no semicolon, no long dash, never DSU, vbmeta or slot); the frame rate row's label apart from the menu's MEMC one;
2. data: every devices/*/signal.tsv names only known HAL items, once each, never the banned vendor calls
   (IGmpf 194 isPlayingHDRVideo, IGmpf 275 light sensor, IGmpf2 252 laser current); every app recipe with module
   lumen-signal ships its model's signal.tsv as assets/lumen_signal/items.tsv; every profile with signal.panel has
   a signal.tsv; a row the family's HAL client refuses is not in it;
3. the HDMI receiver: hdmi_format is a row only where the image ships the bridge, with its port map, and the script serves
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


src = read(os.path.join(MOD, "src/org/lumen/signal/SignalText.java"))
all_block = src[src.index("ALL = {"):src.index("};", src.index("ALL = {"))]
names = re.findall(r"\b([A-Z][A-Z0-9_]+)\b", all_block)
consts = dict(re.findall(r"\b([A-Z][A-Z0-9_]+) = \"([a-z0-9_]+)\"", src))
keys = {consts[n] for n in names if n in consts}
ok("SignalText.ALL names every key constant (%d)" % len(consts), keys == set(consts.values()))

texts = {}
for loc in ("values", "values-ru"):
    x = read(os.path.join(MOD, "res", loc, "lumen_signal_strings.xml"))
    texts[loc] = dict(re.findall(r'<string name="lumen_signal_([a-z0-9_]+)">([^<]*)</string>', x))
    ok("%s: exactly the SignalText keys" % loc, set(texts[loc]) == keys)
    for k, v in texts[loc].items():
        if ";" in v or "\u2014" in v or "\u2013" in v or re.search(r"\b(dsu|vbmeta|slot)\b", v, re.I):
            bad.append("%s %s: not plain: %r" % (loc, k, v))
for k in keys & set(texts["values"]) & set(texts["values-ru"]):
    a = sorted(re.findall(r"%\d\$s", texts["values"][k]))
    b = sorted(re.findall(r"%\d\$s", texts["values-ru"][k]))
    if a != b:
        bad.append("arguments differ for %s: %s / %s" % (k, a, b))
ok("texts: plain words, same arguments in English and Russian", not [b for b in bad if "not plain" in b or "arguments" in b])

# the frame rate row (source rate against the chip rate) stands next to the menu's motion smoothing (MEMC) row: two
# labels starting with the same word (Плавность / Плавность движения) read as one setting
for loc in ("values", "values-ru"):
    m = re.search(r'<string name="lumen_m_panel_memc">([^<]*)</string>',
                  read(os.path.join(G, "apps/core/lumen-menu/res", loc, "lumen_strings_menu.xml")))
    cad = texts[loc].get("r_cadence", "")
    ok("%s: frame rate row %r apart from the MEMC row %r" % (loc, cad, m.group(1) if m else None),
       m is not None and cad != "" and cad.split()[0].lower() != m.group(1).split()[0].lower())

items_src = read(os.path.join(MOD, "src/org/lumen/signal/SignalItem.java"))
hal = {t for t, h, b in re.findall(r'\("([a-z_]+)", (true|false), ReadSpeed\.[A-Z_]+, (?:true|false)(?:, (true|false))?\)',
                                   items_src) if h == "true" or b == "true"}
ok("SignalItem: HAL items found (%d)" % len(hal), len(hal) >= 9)
BANNED = re.compile(r"IGmpf 194|IGmpf 275|IGmpf2 252|isPlayingHDRVideo|getCurHwCurrent|LightSensor", re.I)
sys.path.insert(0, os.path.join(G, "tools", "devices"))
import layered  # noqa: E402  (a model's data: its own file, else its family's, devices/README.md)
models = sorted(c for c in os.listdir(os.path.join(G, "devices")) if layered.exists(os.path.join(G, "devices", c, "device.conf")))
have = {c: layered.find(os.path.join(G, "devices", c, "device.conf"), "signal.tsv") for c in models}
ok("signal.tsv of 8 models (%d)" % len([c for c in have if have[c]]), len([c for c in have if have[c]]) >= 8)
devs = sorted(set(p for p in have.values() if p))
for p in devs:
    c = os.path.relpath(os.path.dirname(p), os.path.join(G, "devices"))
    rows = [l.split("\t") for l in read(p).splitlines() if l and not l.startswith("#") and not l.startswith("item\t")]
    toks = [r[0] for r in rows]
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
    want = r"^file\s+%s\s+assets/lumen_signal/items\.tsv\s*$" % re.escape(os.path.relpath(have[c], G) if have.get(c) else "devices/%s/signal.tsv" % c)
    ok("%s: ships devices/%s/signal.tsv" % (rec, c), re.search(want, r, re.M) is not None)
    ok("%s: names lumen-icons (dependency)" % rec, re.search(r"^module\s+lumen-icons", r, re.M) is not None)
    ok("%s: names lumen-ui (dependency)" % rec, re.search(r"^module\s+lumen-ui\s*$", r, re.M) is not None)

# HB live audit 2026-11-24: a row the model's HAL client refuses is asked again and again for nothing (the HB has no
# getOutputTimingInfo, so its chip row never showed and the log filled)
ok("HB: no chip row", not re.search(r"^chip\t", read(os.path.join(G, "vendors/xgimi/lines/hb/signal.tsv")), re.M))
ok("signal.tsv notes carry no unmeasured picture stall (2026-11-18: UNVERIFIED)",
   not any(re.search(r"stall the picture about", open(f, encoding="utf-8").read())
           for f in glob.glob(os.path.join(G, "devices", "*", "signal.tsv"))))

# the HDMI receiver bridge: every registry model whose rows (its own or its family's) have hdmi_format and that has an
# image is served by the script, so a new model is data only
import devices as registry  # noqa: E402
import image_plan  # noqa: E402
want_models = set()
for c, d in registry.load(G).items():
    tsv = layered.find(os.path.join(G, "devices", c, "device.conf"), "signal.tsv")
    if d.get("image") == "none" or not tsv:                       # image=none: no image recipe yet
        continue
    row = re.search(r"^hdmi_format\t([^\t]*)", read(tsv), re.M)
    files = image_plan.plan(c, G).files()
    ships = files.get("etc/init/lumen_hdmirx.rc") == "apps/core/lumen-signal/image/lumen_hdmirx.rc" \
        and files.get("etc/lumen/lumen_hdmirx.sh") == "apps/core/lumen-signal/image/lumen_hdmirx.sh"
    ok("%s: hdmi_format %s and the image %s the bridge" % (c, "listed" if row else "not listed", "ships" if ships else "does not ship"),
       bool(row) == ships)
    if row:
        want_models |= set(d["models"])
        ok("%s: hdmi_format names its port map" % c, re.search(r"\bports=\d:\d(,\d:\d)*\b", row.group(1)) is not None)
served = re.search(r'^MODELS="([^"]*)"', read(os.path.join(MOD, "image/lumen_hdmirx.sh")), re.M)
# plus the codes an image puts on the list itself at compose (its plan has the word ADD_CODE: tools/devices/layered.py)
have_models = set(served.group(1).split()) | set(layered.added_codes(G)) if served else set()
ok("bridge script: MODELS = the registry models with hdmi_format and an image (%s)" % " ".join(sorted(want_models ^ have_models)),
   have_models == want_models)

for loc in ("values", "values-ru"):
    x = read(os.path.join(MOD, "res", loc, "lumen_signal_strings.xml"))
    hints = re.findall(r'name="lumen_signal_hint_(?:hold|more|gone)">([^<]*)<', x)
    ok("%s: card hint words, no symbol glyphs (icons draw the keys)" % loc,
       len(hints) == 3 and all(re.match(r"^[\w ]+$", h) for h in hints))
# the apps card's three rates, each in its own unit and own words: the film's frames per second, Android's hertz and
# the panel timing's hertz (a Russian card reads "кадр/с" for the film, "Гц" for the two screens, never one for the other)
ru, en = texts["values-ru"], texts["values"]
ok("values-ru: the Video row counts frames, the screen rows hertz",
   ru["fps"] == "%1$s кадр/с" and ru["hz"] == "%1$s Гц" and "fps" in en["fps"] and "Hz" in en["hz"])
ok("values-ru: Video, Android screen and Panel timing are three different words",
   ru["r_video"] == "Видео" and ru["r_screen"] == "Экран Android" and ru["r_panel"] == "Тайминг панели"
   and len({ru["r_video"], ru["r_screen"], ru["r_panel"]}) == 3)
ok("values: Video, Android screen and Panel timing are three different words",
   len({en["r_video"], en["r_screen"], en["r_panel"]}) == 3 and "Android" in en["r_screen"])
for b in bad:
    if "not plain" in b or "arguments" in b:
        print("FAIL " + b)
print(("ok   " if not bad else "FAIL ") + "check_signal: %d problem(s)" % len(bad))
sys.exit(1 if bad else 0)
