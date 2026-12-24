#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Emulator mutants of the quick menu tiles (2026-11-24, any row of the full menu as a tile): each mutant breaks
one rule of the Android side (the tile works its row of the full menu, the strip, the greyed tile, the editor's All
settings list) and test/ui/quick_walk.py on the X50 Ultra (or, where named, the Z9X) test APK must turn red; the iris
mutants run test/ui/iris_tile_walk.py on the TITAN H0063 test APK, the window swap mutants test/ui/ok_after_swap_walk.py
on the Z9X one, the side panel mutants test/ui/shortcut_3d_walk.py on the TITAN H0063 one, the key back mutants
test/ui/key_back_walk.py on the TITAN H0063 one. The host side has its mutants in test/mutate.py. Edits the files IN PLACE and puts each one back: run it only on a scratch clone, with an emulator.

    python3 apps/core/lumen-menu/test/ui/mutate_quick.py SERIAL [OUT]
    MUT_ONLY=REGEX ...   only the mutants whose name matches
"""
import os
import re
import subprocess
import sys
import tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
MOD = os.path.dirname(os.path.dirname(HERE))
P = os.path.join(MOD, "src/org/lumen/projector/")
MC, UI, QP = P + "panel/MenuController.java", P + "ui/PageAccess.java", P + "panel/QpdPanel.java"
MODELS = {"x50": ("g0111", "LumenProjector", ["picture.memc", "picture.dynamic_black", "--via", "Professional settings"]),
          "z9x": ("g0082", "LumenProjector", ["picture.memc", "picture.ai_contrast"]),
          "titan_iris": ("h0063", "LumenProjector", [], "iris_tile_walk.py"),
          "z9x_swap": ("g0082", "LumenProjector", [], "ok_after_swap_walk.py"),
          "titan_3d": ("h0063", "LumenProjector", [], "shortcut_3d_walk.py"),
          "titan_keyback": ("h0063", "LumenProjector", ["--iris"], "key_back_walk.py")}
MUTANTS = [
    ("choice tile: OK no longer steps", MC, "PageAccess.cycle((ChoiceRow) row);\n", "PageAccess.activate((Row) row);\n"),
    ("choice tile: no round to the first option", UI, "        if (r.getSelected() + 1 >= choiceCount(r)) r.setSelected(-1);", ""),
    ("greyed tile: still acts", MC, "            if (!rowOpen(row)) { host.toast(R.string.lumen_qe_unavailable); return true; }\n", ""),
    ("greyed tile: not dimmed", MC, "        t.setUsable(rowOpen(row));\n", ""),
    ("switch tile: not lit", MC, "            t.setActive(Boolean.TRUE.equals(on));\n", ""),
    ("slider tile: no strip", MC, "            if (row instanceof SliderRow) { adjust().startOn(row, adjustWalk(row)); return true; }\n", ""),
    ("strip: LEFT and RIGHT not handed to the row", P + "panel/AdjustMode.java", "        if (step) row.dispatchKeyEvent(ev);", ""),
    ("strip: walks only the row itself (a row of a section page: Z9X contrast)", MC,
     "        for (Page p : pages.values()) if (p.rows().contains(row)) return p.rows();\n", "", "z9x"),
    ("strip: walks only the row itself (a row of a sub page: X50 contrast)", MC,
     "        for (Page p : subPages.values()) if (p.rows().contains(row)) return p.rows();\n", ""),
    ("tile value: not from the full menu's row", MC, "            else if (row instanceof Row) shown = rowValue(t, row);   // what the full menu's row shows now\n", ""),
    ("editor: the full menu rows not in the list", P + "panel/QuickEditMode.java",
     "for (QuickItem it : ed.catalog().group(g)) sheet.add(", "for (QuickItem it : ed.catalog().group(g)) if (it.section == null) sheet.add("),
    ("editor: the search result dropped", P + "panel/QuickEditMode.java", "            else showRows(null);\n", ""),
    ("editor: the add from the search goes back to the catalogue", P + "panel/QuickEditMode.java",
     "        if (list == ROWS) showRows(key);\n        else showCatalogue(key);", "        showCatalogue(key);"),
    ("iris tile: OK steps it blind again (circle, tile)", MC, "            if (row instanceof ChoiceRow && slides(id)) return openChooser(id);\n", "",
     "titan_iris"),
    ("iris tile: its row stepped instead of shown", MC, "            if (row instanceof ChoiceRow && slides(id)) return openChooser(id);",
     "            if (row instanceof ChoiceRow && slides(id)) { PageAccess.cycle((ChoiceRow) row); return true; }", "titan_iris"),
    ("iris tile: the slider kind not asked (any choice tile shows its row)", MC, "        return it != null && it.kind == ItemKind.SLIDER;",
     "        return it != null;"),
    ("iris tile: the slider look loses its inline slider", MC,
     "        if (pl.as == Presentation.SLIDER) {\n            QpdSliderRow r = sliderOf(pl.id);",
     "        if (pl.as == Presentation.SLIDER && !MenuSpec.isSliderTile(pl.id)) {\n            QpdSliderRow r = sliderOf(pl.id);", "titan_iris"),
    ("editor: reset keeps the user's menu", os.path.join(MOD, "src/org/lumen/menu/quick/QuickEditor.java"), "    public void reset() {\n", "    public void reset() { if (true) return;\n"),
    # user report 2026-12-01: OK dead on every tile after the brightness key, then the settings key (window swap)
    ("window swap: the editor of the old window stays", MC,
     "        if (edit != null && editPanel == old) endEditor();\n", "", "z9x_swap"),
    ("window swap: the picture strip of the old window stays", MC,
     "        if (adjust != null && adjust.active() && stripPanel == old) adjust.stop();\n", "", "z9x_swap"),
    # user report 2026-12-02 (TITAN Noir Max beta18): the 3D key over Professional settings left the 3D window unseen
    ("side panel: a page pushed during its fade out stays faded out", QP,
     "        boolean wasOpen = popup.getVisibility() == View.VISIBLE && !popupLeaving;",
     "        boolean wasOpen = popup.getVisibility() == View.VISIBLE;", "titan_3d"),
    ("side panel: its fade out not marked", QP, "        popupLeaving = true;\n", "", "titan_3d"),
    # TITAN Noir Max user (beta19): BACK after a remote key's page went to the card first (stock: closes at once)
    ("key back: BACK on the key's page goes up a level", QP,
     "        if (keyEntry.backCloses(stack.size(), inList)) return false;     // a remote key's page: BACK closes, as stock\n", "",
     "titan_keyback"),
    ("key back: the key's page never named", MC, "        if (opens != before && ours() && !panel.isBar()) panel.keyOpened();",
     "        if (false) panel.keyOpened();", "titan_keyback"),
    ("key back: a pop below the key's page keeps the rule", QP,
     "        Page top = stack.pop();\n        keyEntry.popped(stack.size());\n", "        Page top = stack.pop();\n", "titan_keyback"),
    ("key back: every open names the key's page (a Home tile too)", MC,
     "        show(section, null);\n    }\n",
     "        int b = opens;\n        show(section, null);\n        keyOpened(b);\n    }\n", "titan_keyback"),
    ("side panel: shown again but still marked (pops in again on every page change)", QP,
     "        popupLeaving = false;\n", "", "titan_3d"),
    # no mutant for showPopup's animate().cancel(): without it the drawn panel is the same (the fade in starts after the
    # fade out, so its alpha is the last one written in every frame, and the fade out's end action does nothing while a
    # page is pushed); it only spares those extra writes
]


def main():
    serial = sys.argv[1]
    out = sys.argv[2] if len(sys.argv) > 2 else tempfile.mkdtemp()
    adb = os.environ.get("ADB", "adb")
    env = dict(os.environ, WALK="QuickWalkActivity", QUICK_WALK_FIRST_FAIL="1")
    killed, survived = 0, []
    only = os.environ.get("MUT_ONLY", "")
    for m in MUTANTS:
        name, path, old, new = m[:4]
        if only and not re.search(only, name):
            continue
        dev, app, walk_args, *script = MODELS[m[4] if len(m) > 4 else "x50"]
        src = open(path, encoding="utf-8").read()
        if src.count(old) != 1:
            print("BROKEN  " + name + " (anchor found %d times)" % src.count(old))
            survived.append(name)
            continue
        open(path, "w", encoding="utf-8").write(src.replace(old, new))
        try:
            b = subprocess.run(["bash", os.path.join(HERE, "build.sh"), out, dev, app], env=env,
                               capture_output=True, text=True)
            if b.returncode != 0:
                print("KILLED  " + name + " (does not compile)")
                killed += 1
                continue
            pkg = open(os.path.join(out, "package")).read().strip()
            subprocess.run([adb, "-s", serial, "install", "-r", "-g", os.path.join(out, "walk.apk")], capture_output=True)
            subprocess.run([adb, "-s", serial, "shell", "cmd", "locale", "set-app-locales", pkg, "--locales", "en-US"])
            w = subprocess.run([sys.executable, os.path.join(HERE, script[0] if script else "quick_walk.py"), serial, pkg] + walk_args, env=env,
                               capture_output=True, text=True)
            fail = [l for l in w.stdout.splitlines() if l.startswith("FAIL ")]
            if w.returncode != 0 and fail:
                print("KILLED  " + name + "  <- " + fail[0][5:])
                killed += 1
            else:
                print("SURVIVED " + name)
                survived.append(name)
        finally:
            open(path, "w", encoding="utf-8").write(src)
    print("quick tile emulator mutants: %d killed, %d survived %s" % (killed, len(survived), survived))
    return 1 if survived else 0


if __name__ == "__main__":
    sys.exit(main())
