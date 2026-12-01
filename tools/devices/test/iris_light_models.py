#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""iris_light_models.py [TREE]: the "Allow lowering brightness at F5.5 and F7" row of every model against its data.

The facts per model code are data (devices/_menu/stock_iris_light.tsv: whether the model's xgimipq.db forces the light
level 10 at f/5.5 and f/7, and whether its laser table at those stops was read from a unit, rows in
devices/_menu/stock_laser_table.tsv). The option row picture.iris_light stands in a model's effective menu profile
exactly where the link is "yes" and the table "measured", right under the iris in that profile's sections; a model
with the link and no table keeps the stock lock and says so in its menu.json "off". No model outside the MT9681 family
carries it. The X50 family adapter decides the option and its top levels from the same data (StockIrisLight, generated
by tools/devices/gen_iris_light.py: no model list in code). Every MT9681 model profile must be in the table, so a model
that joins without its row fails here.
"""
import glob
import json
import os
import shutil
import subprocess
import sys
import tempfile

G = os.path.abspath(sys.argv[1] if len(sys.argv) > 1 else os.path.join(os.path.dirname(__file__), "..", "..", ".."))
sys.path.insert(0, os.path.join(G, "tools", "devices"))
import menu_layers  # noqa: E402
import gen_iris_light  # noqa: E402

ROW = "picture.iris_light"
bad = []


def ok(what, cond):
    print(("ok   " if cond else "FAIL ") + what)
    if not cond:
        bad.append(what)


def rows_of(node, out):
    """Every row id of a sections tree (pages included), in order."""
    if isinstance(node, str):
        out.append(node)
    elif isinstance(node, dict):
        if "page" in node:
            out.append(node["page"])
        for v in node.values():
            rows_of(v, out)
    elif isinstance(node, list):
        for v in node:
            rows_of(v, out)
    return out


stock = {code: (link, table) for code, link, table in gen_iris_light.models(G)}
offered = {code for code, _, _ in gen_iris_light.offered(G)}
mt9681 = 0
for p in sorted(glob.glob(os.path.join(G, "devices", "*", "menu.json"))):
    name = os.path.basename(os.path.dirname(p))
    prof = menu_layers.effective(p)
    feats = prof.get("features", {})
    if not any(x.replace(os.sep, "/").endswith("_family/mt9681/mt9681.menu.json") for x in menu_layers.files(p)):
        ok("%s (not MT9681): no %s" % (name, ROW), ROW not in feats)
        continue
    mt9681 += 1
    code = prof.get("model") or name.upper()
    ok("%s: in devices/_menu/stock_iris_light.tsv" % code, code in stock)
    if code not in stock:
        continue
    link, table = stock[code]
    want = link == "yes" and table == "measured"
    ok("%s: %s %s (link %s, laser table %s)" % (code, ROW, "offered" if want else "not offered", link, table),
       (ROW in feats) == want)
    ok("%s: offered by the adapter data exactly when the table says so" % code, (code in offered) == want)
    if want:
        rows = rows_of(prof.get("sections", {}), [])
        ok("%s: %s right under the iris" % (code, ROW), "picture.iris" in rows and ROW in rows
           and rows.index(ROW) == rows.index("picture.iris") + 1)
    elif link == "yes":
        own = json.load(open(p, encoding="utf-8"))
        ok("%s: the link without a laser table says why in its own menu.json off" % code,
           ROW in own.get("off", {}) and "laser table" in own["off"][ROW])
ok("the MT9681 profiles were found (%d)" % mt9681, mt9681 >= 14)
with tempfile.TemporaryDirectory() as tmp:       # a table whose level 1 is above its 10 (cap 0) offers nothing
    for rel in (gen_iris_light.MODELS_TSV, gen_iris_light.TABLE_TSV, gen_iris_light.MODES_TSV):
        os.makedirs(os.path.dirname(os.path.join(tmp, rel)), exist_ok=True)
        shutil.copy(os.path.join(G, rel), os.path.join(tmp, rel))
    first = next(f for f in gen_iris_light.lines(tmp, gen_iris_light.TABLE_TSV) if f[3] == "1")
    path = os.path.join(tmp, gen_iris_light.TABLE_TSV)
    text = open(path, encoding="utf-8").read()
    line = "\t".join(first)
    open(path, "w", encoding="utf-8").write(text.replace(line, "\t".join(first[:4] + ["2000"] + first[5:]), 1))
    try:
        gen_iris_light.offered(tmp)
        refused = False
    except ValueError as e:
        refused = "level 1 above the stock level 10" in str(e)
    ok("a laser table whose level 1 is above its stock 10 is refused (no top level >= 1)", refused)
gen = os.path.join(G, "tools", "devices", "gen_iris_light.py")
ok("StockIrisLight.java is generated from the two tables (gen_iris_light.py --check)",
   subprocess.run([sys.executable, "-B", gen, "--check", "--root", G], capture_output=True).returncode == 0)
print("iris_light_models: %d failed" % len(bad))
sys.exit(1 if bad else 0)
