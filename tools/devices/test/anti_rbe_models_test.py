#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""anti_rbe_models_test.py: the mutants of tools/devices/test/anti_rbe_models.py. Each one changes one piece of the
rainbow reduction data in a scratch copy (a family layer that offers or hides the row, an HB model row, a firmware of
GmpfFirmware.RAINBOW_REDUCTION, a stock fact of devices/_menu/stock_anti_rbe.tsv) and must turn the rule red. Exit 0 when the rule is green on this
tree and every mutant is killed.
"""
import os
import shutil
import subprocess
import sys
import tempfile

G = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", "..", ".."))
RULE = os.path.join(G, "tools", "devices", "test", "anti_rbe_models.py")
COPY = ["devices", "tools/devices/layered.py", "tools/devices/menu_layers.py", "apps/core/lumen-hal/src/org/lumen/hal"]
ST = "devices/_menu/stock_anti_rbe.tsv"
FW = "apps/core/lumen-hal/src/org/lumen/hal/GmpfFirmware.java"
MUTANTS = [
    ("z9x_family_offers", "devices/_family/z9x/z9x.menu.json",
     '    "picture.anti_rbe": "Z9xFeatures has no PICTURE_ANTI_RBE: not on this model\'s stock tree or hardware (kept off as before)",\n', ""),
    ("play6_offers", "devices/dragon_healthy/menu.json",
     '    "picture.anti_rbe": "Play6Features has no PICTURE_ANTI_RBE: not on this model\'s stock tree or hardware (kept off as before)",\n', ""),
    ("mira_offers", "devices/_family/mira/mira.menu.json", '    "picture.anti_rbe": "the v1.3.1 gmpf table has no DisplayManager 203 / 205 (GmpfFirmware.RAINBOW_REDUCTION), the bollywood trees no picture_anti_rbe",\n', ""),
    ("titan_hides", "devices/_family/titan/titan.menu.json", '"off": {', '"off": {\n    "picture.anti_rbe": "mutant",'),
    ("hb_g0130_shows", "devices/goat_elegant/hal/model_features.tsv", "G0130\tANTI_RBE", "G0130\tBOOST"),
    ("hb_g0148_hides", "devices/goat_elegant/hal/model_features.tsv", "G0148\tBOOST", "G0148\tANTI_RBE BOOST"),
    ("fw_v1338_dropped", FW, "GmpfHash.X50_V1338, GmpfHash.TITAN_V1299, GmpfHash.RS30, GmpfHash.RS30_ULTRA)",
     "GmpfHash.TITAN_V1299, GmpfHash.RS30, GmpfHash.RS30_ULTRA)"),
    ("fw_rs30_ultra_dropped", FW, "GmpfHash.RS30, GmpfHash.RS30_ULTRA)", "GmpfHash.RS30)"),
    ("fw_mira_listed", FW, "GmpfHash.RS30, GmpfHash.RS30_ULTRA)", "GmpfHash.RS30, GmpfHash.RS30_ULTRA, GmpfHash.MIRA)"),
    ("hb_g0118_hides", "devices/goat_elegant/hal/model_features.tsv", "G0118\tBOOST", "G0118\tANTI_RBE BOOST"),
    ("hb_g0118_no_row", "devices/goat_elegant/hal/model_features.tsv", "G0118\tBOOST CUSTOM_PICTURE_MODE COLOR_TEMP\n", ""),
    # a code Lumen does not run on yet (closed) has no model row: the rule still holds now that no row is closed
    ("closed_with_row", ST, "goat_elegant\tG0118\tdapenghm\tyes\ttrue\topen", "goat_elegant\tG0118\tdapenghm\tyes\ttrue\tclosed"),
    ("stock_rs20_node", ST, "g0063\tG0063\tathena\tno\t-", "g0063\tG0063\tathena\tyes\ttrue"),
    ("stock_titan_key", ST, "h0062\tH0062\tdianahypro\tyes\ttrue", "h0062\tH0062\tdianahypro\tyes\t-"),
    ("stock_profile_missing", ST, "g0089\tG0089\tathenapromasterhl\tno\t-\topen\tRS 20 line\tno\n", ""),
    ("x50ultra_offers_mode", "devices/_family/x50ultra/x50ultra.menu.json", '"picture.anti_rbe_mode": "the dianapro', '"picture.zz": "the dianapro'),
    ("titan_hides_mode", "devices/_family/titan/titan.menu.json", '"off": {', '"off": {\n    "picture.anti_rbe_mode": "mutant",'),
    ("stock_titan_no_mode", ST, "h0063\tH0063\tdianahymax\tyes\ttrue\topen\tTITAN v1.2.99 and v1.3.38: a page with the switch and a Standard / Enhanced mode (206 setRainbowReductionLevel)\tyes",
     "h0063\tH0063\tdianahymax\tyes\ttrue\topen\tTITAN v1.2.99 and v1.3.38: a page with the switch and a Standard / Enhanced mode (206 setRainbowReductionLevel)\tno"),
    ("stock_mode_without_row", ST, "g0109\tG0109\tbollywood\tno\t-\topen\tMIRA v1.3.1\tno", "g0109\tG0109\tbollywood\tno\t-\topen\tMIRA v1.3.1\tyes"),
    ("mode_one_option", "devices/_family/x50/x50.menu.json", '"picture.anti_rbe_mode": {"options": ["standard", "enhanced"]}', '"picture.anti_rbe_mode": {"options": ["standard"]}'),
]


def run(root):
    return subprocess.run([sys.executable, "-B", RULE, root], capture_output=True, text=True)


r = run(G)
print(r.stdout.strip().splitlines()[-1] if r.stdout.strip() else r.stderr)
if r.returncode:
    print("FAIL the rule is red on the tree")
    sys.exit(1)
bad = 0
T = tempfile.mkdtemp(prefix="anti_rbe.")
try:
    for name, rel, old, new in MUTANTS:
        root = os.path.join(T, "r")
        shutil.rmtree(root, ignore_errors=True)
        for p in COPY:
            s, d = os.path.join(G, p), os.path.join(root, p)
            os.makedirs(os.path.dirname(d), exist_ok=True)
            (shutil.copytree if os.path.isdir(s) else shutil.copy2)(s, d)
        p = os.path.join(root, rel)
        s = open(p, encoding="utf-8").read()
        if old not in s:
            print("FAIL mutant %s: %r not in %s" % (name, old[:60], rel))
            bad += 1
            continue
        open(p, "w", encoding="utf-8").write(s.replace(old, new, 1))
        if run(root).returncode:
            print("ok   mutant %s killed" % name)
        else:
            print("FAIL mutant %s survived" % name)
            bad += 1
finally:
    shutil.rmtree(T, ignore_errors=True)
print("rainbow reduction mutants: %s (%d)" % ("GREEN" if bad == 0 else "RED %d" % bad, len(MUTANTS)))
sys.exit(1 if bad else 0)
