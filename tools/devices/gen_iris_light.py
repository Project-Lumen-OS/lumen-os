#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""gen_iris_light.py [--check|--write] [--root DIR]: the X50 family adapter's data of the option "Allow lowering
brightness at F5.5 and F7" (StockIrisLight), generated from devices/_menu/stock_iris_light.tsv (which models' stock
forces the light level 10 at f/5.5 and f/7), devices/_menu/stock_laser_table.tsv (the vendor's laser table at those
stops, read from units) and devices/_menu/stock_lumens_mode.tsv (the picture modes of each lumens mode).

A model is in the class only where its link is "yes" and its table is "measured" with every lumens mode complete at
both stops (levels 1..10, R G B each) and the picture modes of every lumens mode read: the adapter decides the option and its top level from this data alone, never
from a model list in code, and computes the top level itself (IrisLight.cap). --check (the default) compares the class
byte for byte and exits 1 on a difference or a bad table; --write writes it. Exit 0 green, 1 red, 2 usage.
"""
import os
import sys
import textwrap

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
MODELS_TSV = "devices/_menu/stock_iris_light.tsv"
TABLE_TSV = "devices/_menu/stock_laser_table.tsv"
MODES_TSV = "devices/_menu/stock_lumens_mode.tsv"
OUT = "apps/LumenProjector/host/activity/src/org/lumen/x50/projector/StockIrisLight.java"
STOPS = (55, 70)
LEVELS = range(1, 11)


def lines(root, rel):
    for line in open(os.path.join(root, rel), encoding="utf-8"):
        if line.startswith("#") or not line.strip():
            continue
        yield line.rstrip("\n").split("\t")


def models(root):
    """[(code, link, table)] of stock_iris_light.tsv, in its order."""
    out = []
    for f in lines(root, MODELS_TSV):
        if len(f) != 5:
            raise ValueError("%s: 5 columns expected: %r" % (MODELS_TSV, f))
        code, _fw, link, table, _where = f
        if link not in ("yes", "no", "unread") or table not in ("measured", "none"):
            raise ValueError("%s: %s link %r / table %r (yes / no / unread, measured / none)" % (MODELS_TSV, code, link, table))
        if table == "measured" and link != "yes":
            raise ValueError("%s: %s has a table but no link" % (MODELS_TSV, code))
        out.append((code, link, table))
    return out


def tables(root):
    """{code: {(iris, lumens mode): {level: (R, G, B)}}} of stock_laser_table.tsv."""
    t = {}
    for f in lines(root, TABLE_TSV):
        if len(f) != 8:
            raise ValueError("%s: 8 columns expected: %r" % (TABLE_TSV, f))
        code, iris, mode, lv, r, g, b = f[0], int(f[1]), int(f[2]), int(f[3]), int(f[4]), int(f[5]), int(f[6])
        if iris not in STOPS or lv not in LEVELS or min(r, g, b) <= 0:
            raise ValueError("%s: %s iris %d level %d: a stop 55 / 70, a level 1..10, currents above 0" % (TABLE_TSV, code, iris, lv))
        key = t.setdefault(code, {}).setdefault((iris, mode), {})
        if lv in key:
            raise ValueError("%s: %s iris %d mode %d level %d twice" % (TABLE_TSV, code, iris, mode, lv))
        key[lv] = (r, g, b)
    return t


def lumens_modes(root):
    """{code: {lumens mode: [picture modes]}} of stock_lumens_mode.tsv; a picture mode in one lumens mode only."""
    out = {}
    for f in lines(root, MODES_TSV):
        if len(f) != 4:
            raise ValueError("%s: 4 columns expected: %r" % (MODES_TSV, f))
        code, mode, pics = f[0], int(f[1]), [int(x) for x in f[2].split(",")]
        m = out.setdefault(code, {})
        if mode in m or any(p in v for v in m.values() for p in pics):
            raise ValueError("%s: %s lumens mode %d or one of its picture modes twice" % (MODES_TSV, code, mode))
        m[mode] = pics
    return out


def offered(root):
    """[(code, [(iris, mode, [R, G, B of levels 1..10])], [picture modes])] of the models that offer the option."""
    m, t, lm = models(root), tables(root), lumens_modes(root)
    measured = [c for c, _, tab in m if tab == "measured"]
    for code in t:
        if code not in measured:
            raise ValueError("%s: %s has rows, but %s does not say measured" % (TABLE_TSV, code, MODELS_TSV))
    out = []
    for code in measured:
        tab = t.get(code, {})
        for iris in STOPS:
            if not any(k[0] == iris for k in tab):
                raise ValueError("%s: %s has no table at iris %d" % (TABLE_TSV, code, iris))
        rows = []
        for (iris, mode), lv in sorted(tab.items()):
            if sorted(lv) != list(LEVELS):
                raise ValueError("%s: %s iris %d mode %d: levels %s, 1..10 needed" % (TABLE_TSV, code, iris, mode, sorted(lv)))
            if any(lv[1][k] > lv[10][k] for k in range(3)):     # IrisLight.cap would be 0: nothing to offer
                raise ValueError("%s: %s iris %d mode %d: level 1 above the stock level 10, no level stays at or below"
                                 " the stock light" % (TABLE_TSV, code, iris, mode))
            rows.append((iris, mode, [x for n in LEVELS for x in lv[n]]))
        read = sorted({mode for _, mode, _ in rows})
        for iris in STOPS:
            if sorted({k[1] for k in tab if k[0] == iris}) != read:
                raise ValueError("%s: %s: the same lumens modes at both stops needed" % (TABLE_TSV, code))
        pics = []
        for mode in read:
            if mode not in lm.get(code, {}):
                raise ValueError("%s: %s lumens mode %d has no picture modes" % (MODES_TSV, code, mode))
            pics += lm[code][mode]
        out.append((code, rows, sorted(pics)))
    return out


def java(root):
    o = offered(root)
    body = []
    def wrap(nums):
        return "\n".join(textwrap.wrap("{" + ", ".join(str(x) for x in nums) + "},", 108, initial_indent=" " * 12,
                                       subsequent_indent=" " * 16, break_on_hyphens=False))
    pics = []
    for i, (code, rows, modes) in enumerate(o):
        for iris, mode, v in rows:
            body.append(wrap([i, iris, mode] + v))
        pics.append(wrap([i] + modes))
    codes = ", ".join("\"%s\"" % c for c, _, _ in o)
    return """// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
/*
 * GENERATED by tools/devices/gen_iris_light.py from devices/_menu/stock_iris_light.tsv,
 * devices/_menu/stock_laser_table.tsv and stock_lumens_mode.tsv: do not edit. Change the tables, then run
 * python3 tools/devices/gen_iris_light.py --write.
 */
package org.lumen.x50.projector;

import java.util.ArrayList;
import java.util.List;

/**
 * The models whose stock forces the light level 10 at f/5.5 and f/7 and whose laser table at those stops was read from
 * a unit (the option "Allow lowering brightness at F5.5 and F7", IrisLight), with those tables: per iris and lumens
 * mode the vendor's red, green and blue entry of levels 1..10 at its 46 C reference, and the picture modes of the
 * lumens modes read (stock_lumens_mode.tsv). No other model offers the option.
 */
final class StockIrisLight {
    private StockIrisLight() {}

    /** The model codes. */
    private static final String[] MODELS = {%s};
    /** Per table: the index in MODELS, the iris (55, 70), the lumens mode, then R, G, B of level 1, 2, .. 10. */
    private static final int[][] TABLES = {
%s
    };
    /** Per model: the index in MODELS, then the picture modes whose lumens mode has its tables here. */
    private static final int[][] PICTURE_MODES = {
%s
    };

    private static int index(String bootModel) {
        String b = bootModel == null ? "" : bootModel.trim();
        for (int i = 0; i < MODELS.length; i++) if (MODELS[i].equals(b)) return i;
        return -1;
    }

    /** Whether {@code bootModel} (the boot model code) offers the option. */
    static boolean has(String bootModel) { return index(bootModel) >= 0; }

    /**
     * The tables of {@code bootModel} at {@code iris}, one per lumens mode read: [level - 1][R, G, B]. Empty for any
     * other model or iris.
     */
    static List<int[][]> tables(String bootModel, int iris) {
        List<int[][]> out = new ArrayList<>();
        int m = index(bootModel);
        for (int[] t : TABLES) {
            if (t[0] != m || t[1] != iris) continue;
            int[][] lv = new int[10][3];
            for (int i = 0; i < 30; i++) lv[i / 3][i %% 3] = t[3 + i];
            out.add(lv);
        }
        return out;
    }

    /** Whether {@code pictureMode} (a vendor id) uses a lumens mode whose tables {@code bootModel} has. */
    static boolean tabled(String bootModel, int pictureMode) {
        int m = index(bootModel);
        for (int[] p : PICTURE_MODES) {
            if (p[0] != m) continue;
            for (int i = 1; i < p.length; i++) if (p[i] == pictureMode) return true;
        }
        return false;
    }
}
""" % (codes, "\n".join(body), "\n".join(pics))


def main(argv):
    mode, root = "--check", ROOT
    a = list(argv)
    while a:
        x = a.pop(0)
        if x in ("--check", "--write"):
            mode = x
        elif x == "--root" and a:
            root = os.path.abspath(a.pop(0))
        else:
            print(__doc__)
            return 2
    try:
        want = java(root)
    except ValueError as e:
        print("gen_iris_light: FAIL %s" % e)
        return 1
    path = os.path.join(root, OUT)
    if mode == "--write":
        with open(path, "w", encoding="utf-8") as f:
            f.write(want)
        print("gen_iris_light: wrote %s" % OUT)
        return 0
    have = open(path, encoding="utf-8").read() if os.path.isfile(path) else None
    if have != want:
        print("gen_iris_light: FAIL %s differs from %s, %s and %s (run --write)" % (OUT, MODELS_TSV, TABLE_TSV, MODES_TSV))
        return 1
    print("gen_iris_light: %s matches %s, %s and %s" % (OUT, MODELS_TSV, TABLE_TSV, MODES_TSV))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
