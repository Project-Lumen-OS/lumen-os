#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""anti_rbe_models.py [TREE]: the rainbow reduction row (picture.anti_rbe) of every model against its stock.

The stock facts per model code are data (devices/_menu/stock_anti_rbe.tsv: tree node and feature.xml key; stock shows
the row only with both). The Lumen side is data too, one shared row: the effective menu profile (devices/<c>/menu.json
layers), the HB model rows (devices/g0130/hal/model_features.tsv, one image for several codes) and the gmpf
firmware list of the row (GmpfFirmware.RAINBOW_REDUCTION, the hashes the model's HashRule gives). Every model profile
must be in the stock table. The mode row (picture.anti_rbe_mode, standard / enhanced) stands where the stock tree has the
mode page (the last column). Mutants: anti_rbe_models_test.py.
"""
import glob
import os
import re
import sys

G = os.path.abspath(sys.argv[1] if len(sys.argv) > 1 else os.path.join(os.path.dirname(__file__), "..", "..", ".."))
sys.path.insert(0, os.path.join(G, "tools", "apps"))
import lumen_apps  # noqa: E402  (one reader of recipes and menus, tools/apps/app)

ROW = "picture.anti_rbe"
MODE = "picture.anti_rbe_mode"
bad = []


def ok(what, cond):
    print(("ok   " if cond else "FAIL ") + what)
    if not cond:
        bad.append(what)


def read(p):
    with open(os.path.join(G, p), encoding="utf-8") as f:
        return f.read()


hal = "vendors/xgimi/modules/lumen-hal/src/org/lumen/hal/"
HASH = read(hal + "GmpfHash.java")
CONSTS = dict(re.findall(r'static final String (\w+) = "([^"]*)";', HASH))
RULES = {n: [a.strip().replace("GmpfHash.", "") for a in args.split(",")]
         for n, args in re.findall(r"static final HashRule (\w+) = new HashRule\(([^)]*)\)", HASH)}
MODELS = {c: rule for c, rule in re.findall(r'\w+\("(\w+)", "\w+", GmpfHash\.(\w+), "[^"]*"\)', read(hal + "GmpfModel.java"))}
FW = re.search(r"RAINBOW_REDUCTION\(([^)]*)\)", read(hal + "GmpfFirmware.java"))
FWROW = {a.strip().replace("GmpfHash.", "") for a in FW.group(1).split(",")} if FW else set()
STOCK = [l.split("\t") for l in read("devices/_menu/stock_anti_rbe.tsv").splitlines() if l.strip() and not l.startswith("#")]
HBROWS = {l.split("\t")[0]: l.split("\t")[1].split() for l in read("devices/g0130/hal/model_features.tsv").splitlines()
          if l.strip() and not l.startswith("#") and "\t" in l}

profiles = sorted(os.path.basename(os.path.dirname(p)) for p in glob.glob(os.path.join(G, "devices", "*", "menu.json"))
                  if not os.path.basename(os.path.dirname(p)).startswith("_"))
ok("every model profile has a stock row here (%d profiles)" % len(profiles), sorted({s[0] for s in STOCK}) == profiles)
for c in profiles:
    rows = [s for s in STOCK if s[0] == c]
    stock = {r[1]: r[3] == "yes" and r[4] == "true" for r in rows if r[5] == "open"}
    menu = lumen_apps.menu(os.path.join(G, "devices", c, "menu.json"))
    shown = ROW in menu.get("features", {})
    ok("%s: the profile offers rainbow reduction iff a stock model of it shows it (%s)" % (c, ", ".join(
        "%s %s" % (k, "yes" if v else "no") for k, v in sorted(stock.items()))), shown == any(stock.values()))
    modes = {r[1]: r[7] == "yes" for r in rows if r[5] == "open"}
    ok("%s: the profile offers the rainbow reduction mode iff a stock model of it has the mode page (%s)" % (c, ", ".join(
        "%s %s" % (k, "yes" if v else "no") for k, v in sorted(modes.items()))),
       (MODE in menu.get("features", {})) == any(modes.values()) and (not any(modes.values()) or all(modes.values())))
    ok("%s: a mode page only with the row" % c, all(stock[k] for k, v in modes.items() if v))
    if MODE in menu.get("features", {}):
        ok("%s: the mode row offers standard and enhanced" % c, menu["features"][MODE].get("options") == ["standard", "enhanced"])
    if not shown:
        ok("%s: a layer turns the row off with its reason" % c,
           any((layer.get("off") or {}).get(ROW) for _, layer in lumen_apps.chain(os.path.join(G, "devices", c, "menu.json"))))
    if c == "g0130":
        for code, want in sorted(stock.items()):
            ok("%s %s: model_features.tsv %s ANTI_RBE" % (c, code, "keeps" if want else "hides"),
               code in HBROWS and ("ANTI_RBE" in HBROWS[code]) != want)
    if c in MODELS:
        rule = RULES.get(MODELS[c], [])
        hashes = [rule[0]] + rule[2::2] if rule else []
        listed = [h for h in hashes if h in FWROW]
        want = all(stock.values())
        ok("%s: GmpfFirmware.RAINBOW_REDUCTION %s every firmware of %s (%s)" % (
            c, "lists" if want else "lists none of", MODELS[c], " ".join(hashes)),
           len(listed) == len(hashes) if want else not listed)
closed = [r for r in STOCK if r[5] == "closed"]
for r in closed:
    ok("%s %s: Lumen does not run on it yet, so no model row (the image hides every model-dependent row there)" % (r[0], r[1]),
       r[1] not in HBROWS)
ok("every stock row is a model profile with an open or closed state", all(len(r) == 8 and r[0] in profiles and r[5] in ("open", "closed")
                                                                          and r[3] in ("yes", "no") and r[7] in ("yes", "no")
                                                                          for r in STOCK))
print("rainbow reduction: %d profiles, %d failed" % (len(profiles), len(bad)))
sys.exit(1 if bad else 0)
