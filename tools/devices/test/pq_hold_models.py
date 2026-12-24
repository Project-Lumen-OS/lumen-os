#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""pq_hold_models.py [TREE]: the "Same contrast and DBLE everywhere" row of every model against its stock picture store.

The stock facts per model code are data (devices/_menu/stock_pq_hold.tsv: whether the model's xgimipq.db keeps AI
contrast, dynamic black and its level, local contrast and dynamic contrast per window-input-mode-videotype key). The
option row picture.keep_contrast stands in a model's effective menu profile exactly where its stock keeps them per key
("yes") and the profile has at least one of those settings' rows, and it stands in that profile's picture settings
page; no model outside the MT9681 family carries it, nor the two rows it replaced. Every MT9681 model profile must be
in the table, so a model that joins without its row fails here.
"""
import glob
import json
import os
import sys

G = os.path.abspath(sys.argv[1] if len(sys.argv) > 1 else os.path.join(os.path.dirname(__file__), "..", "..", ".."))
sys.path.insert(0, os.path.join(G, "tools", "apps"))
import lumen_apps  # noqa: E402  (one reader of recipes and menus, tools/apps/app)

ROW = "picture.keep_contrast"
HELD = ("picture.ai_contrast", "picture.dynamic_black", "picture.db_page", "picture.local_contrast",
        "picture.dynamic_contrast")
GONE = ("picture.anti_rbe_keep_black", "picture.hdr_keep_ai")
bad = []


def ok(what, cond):
    print(("ok   " if cond else "FAIL ") + what)
    if not cond:
        bad.append(what)


def rows_of(node, out):
    """Every row id of a sections tree (pages included)."""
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


def settings_page(prof):
    """The rows of the picture settings page of a profile, [] when it has none."""
    def find(node):
        if isinstance(node, dict):
            if node.get("page") == "picture.settings":
                return rows_of(node.get("groups", []), [])
            for v in node.values():
                r = find(v)
                if r is not None:
                    return r
        elif isinstance(node, list):
            for v in node:
                r = find(v)
                if r is not None:
                    return r
        return None
    return find(prof.get("sections", {})) or []


stock = {}
with open(os.path.join(G, "devices", "_menu", "stock_pq_hold.tsv"), encoding="utf-8") as f:
    for line in f:
        if line.startswith("#") or not line.strip():
            continue
        code, _fw, per_key, _rbe, _dtm, _where = line.rstrip("\n").split("\t")
        stock[code] = per_key

mt9681 = 0
for p in sorted(glob.glob(os.path.join(G, "devices", "*", "menu.json"))):
    name = os.path.basename(os.path.dirname(p))
    prof = lumen_apps.menu(p)
    feats = prof.get("features", {})
    for gone in GONE:
        ok("%s: no %s (replaced by %s)" % (name, gone, ROW), gone not in feats and gone not in rows_of(prof.get("sections", {}), []))
    if not any(x.replace(os.sep, "/").endswith("/platforms/mt9681/mt9681.menu.json") for x in lumen_apps.layers(p)):
        ok("%s (not MT9681): no %s" % (name, ROW), ROW not in feats)
        continue
    mt9681 += 1
    code = prof.get("model") or name.upper()
    ok("%s: in devices/_menu/stock_pq_hold.tsv" % code, code in stock)
    if code not in stock:
        continue
    held = [r for r in HELD if r in feats]
    want = stock[code] == "yes" and bool(held)
    ok("%s: %s %s (per key %s, held rows %s)" % (code, ROW, "offered" if want else "not offered", stock[code],
                                               ", ".join(held) or "none"), (ROW in feats) == want)
    if want:
        page = settings_page(prof)
        ok("%s: %s on the picture settings page, after its settings" % (code, ROW), ROW in page
           and all(page.index(ROW) > page.index(r) for r in held if r in page))
ok("the MT9681 profiles were found (%d)" % mt9681, mt9681 >= 14)
print("pq_hold_models: %d failed" % len(bad))
sys.exit(1 if bad else 0)
