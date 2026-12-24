#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""BACK on a place a remote key opened closes the menu at once, on every family (TITAN Noir Max user, beta19: "the quick
settings buttons 1-4 work, but BACK has to be pressed twice, it returns to the main menu first"; stock newsettings
SettingTreeCell.pageBack closes the window when its stack holds the one page an outside caller opened). KeyEntryTest
proves the rule and MenuRequest.KEY; this checks the glue by exact source lines: the menu window (QpdPanel) keeps one
KeyEntry and asks it on BACK before going up a level, every pop tells it; MenuController takes the key's mark off and
names the key's page after the open; every family's receiver marks the places its remote keys open (the key actions
through MenuRequest.place, the X50 picture keys and keystone key, the core keystone key) and its section mapping keeps
the mark. On an emulator: ui/key_back_walk.py.
  python3 key_entry_wiring.py GSI_ROOT"""
import os
import sys

G = sys.argv[1]
FAILS = []


def read(p):
    with open(os.path.join(G, p), encoding="utf-8") as f:
        return f.read()


def check(what, ok):
    print(("ok   " if ok else "FAIL ") + what)
    if not ok:
        FAILS.append(what)


def has(path, what, lines, never=()):
    text = read(path)
    for line in lines:
        check("%s: %s: %s" % (os.path.basename(path), what, " | ".join(l.strip() for l in line.strip().split("\n"))),
              line in text)
    for line in never:
        check("%s: %s: no %s" % (os.path.basename(path), what, line.strip()), line not in text)


M = "apps/core/lumen-menu/src/org/lumen/projector/panel/"
has(M + "QpdPanel.java", "the window keeps the key's page", [
    "    private final KeyEntry keyEntry = new KeyEntry();\n",
    "    void keyOpened() { keyEntry.opened(stack.size()); }\n",
    "        Page top = stack.pop();\n        keyEntry.popped(stack.size());\n",
    "        while (stack.size() > 1) PageAccess.hidden(stack.pop());\n        keyEntry.popped(stack.size());\n",
    "        if (side != null && host.onSideBack()) return true;\n"
    "        boolean inList = isAllMode() && root != null && all.inList(root.findFocus());\n"
    "        if (keyEntry.backCloses(stack.size(), inList)) return false;     // a remote key's page: BACK closes, as stock\n",
    "        while (stack.size() > 1) PageAccess.hidden(stack.pop());\n        keyEntry.popped(stack.size());                           // on the card",
    "        keyEntry.entered();                                      // BACK leads from this list to the rail again\n"])
has(M + "MenuController.java", "the key's mark comes off, the key's page is named after the open", [
    "        if (MenuRequest.byKey(section)) { showByKey(MenuRequest.unkey(section)); return; }\n",
    "    private void showByKey(String place) {\n        int before = opens;\n        show(place);\n        keyOpened(before);\n    }\n",
    "        if (opens != before && ours() && !panel.isBar()) panel.keyOpened();\n",
    "    private void openSection(String key, View focusRow, Page above) {\n        opens++;\n",
    "    private void openAll(String category, View focusRow) {\n        popupUntouched = false;\n        opens++;\n",
    "                int before = opens;\n"])
# the settings button set to Picture opens the stock settings window on a section: one BACK closes it (TITAN Noir Max
# user, beta19: BACK went to the quick menu card), and the card never shows under a direct open (it flashed)
has(M + "MenuController.java", "the settings button's Picture page is the key's page", [
    "        int before = opens;\n        openAll(MenuSpec.PICTURE, rows.isEmpty() ? null : rows.get(0));\n"
    "        keyOpened(before);                                    // the settings button's page: BACK on it closes\n"])
has(M + "QpdPanel.java", "a direct open into All settings keeps the card hidden", [
    "        boolean direct = isAllMode();\n        card.setVisibility(direct ? View.INVISIBLE : View.VISIBLE);\n"
    "        card.setAlpha(direct ? 0f : 1f);\n"], never=["        card.setBar(bar);\n        card.setVisibility(View.VISIBLE);\n"])
X = "apps/LumenProjector/host/activity/src/org/lumen/x50/projector/"
has(X + "KeyReceiver.java", "the X50 family's remote keys open a key's place", [
    "            case KeyEvent.KEYCODE_TV_NETWORK:\n                if (up) keyMenu(c, MenuRow.AUTO_KEYSTONE);\n",
    "            case KeyEvent.KEYCODE_TV_ZOOM_MODE:\n                if (up) keyMenu(c, MenuRow.PICTURE_MODE);\n",
    "            case KeyEvent.KEYCODE_TV_TIMER_PROGRAMMING:\n                if (up) keyMenu(c, MenuRow.PICTURE_MODE, MenuRequest.PRO_PAGE);\n",
    "            case KeyEvent.KEYCODE_TV_NUMBER_ENTRY:\n                if (up) keyMenu(c, MenuRow.LIGHT);\n",
    "        openMenu(c, asked, MenuRequest.key(section), false);\n"])
has(X + "PanelReceiver.java", "the X50 key actions keep MenuRequest.place's mark", [
    "            String place = MenuRequest.place(i.getAction(), null);\n",
    "            KeyReceiver.openMenu(c, null, place);\n"])
C = "apps/LumenProjector/core/src/org/lumen/projector/"
has(C + "KeyReceiver.java", "the core keystone key opens a key's place", [
    "            if (upOk) QuickPanel.show(ctx, MenuRequest.key(QuickPanel.SECTION_PROJECTION));\n"])
has(C + "home/PanelRequestReceiver.java", "the core key actions keep MenuRequest.place's mark", [
    "            final String section = MenuRequest.place(i.getAction(), i.getStringExtra(\"section\"));\n"])
for f in ("panel/QuickPanelController.java", "panel/Play6Menu.java"):
    has(C + f, "the section mapping keeps the key's mark", [
        "        if (MenuRequest.byKey(section)) return MenuRequest.key(sectionOf(MenuRequest.unkey(section)));\n"])
print("key_entry_wiring: " + ("all green" if not FAILS else "%d FAILED" % len(FAILS)))
sys.exit(1 if FAILS else 0)
