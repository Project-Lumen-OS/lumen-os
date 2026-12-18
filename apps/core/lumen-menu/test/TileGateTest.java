// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import java.nio.file.Files;
import java.nio.file.Paths;

/**
 * TileGate: a tile's OK in the window on screen always does its job (TITAN Noir Max user, beta25: the card opened,
 * its sliders moved, every tile did nothing until a restart). The rule, then its wiring in MenuController.onTile and
 * QpdPanel (the window holding the card, the editor's sheet on screen). The host side (a waiting window that closes
 * tells its owner) is reproduced on the real ActivityPanelHost in test/keytools.
 *   java org.lumen.menu.TileGateTest MENU_MODULE_DIR
 */
public final class TileGateTest {
    private static int passed, failed;

    private static void ok(String what, boolean cond) {
        if (cond) passed++;
        else { failed++; System.out.println("FAIL " + what); }
    }

    public static void main(String[] a) throws Exception {
        ok("the menu's window on screen: the tile runs", TileGate.of(true, false, false, false) == TileGate.Act.RUN);
        ok("stuck: the menu lost its window, the card's window on screen is taken",
                TileGate.of(false, true, false, false) == TileGate.Act.ADOPT);
        ok("stuck: the menu holds another window, the card's window on screen is taken",
                TileGate.of(true, true, false, false) == TileGate.Act.ADOPT);
        ok("no window of the menu on screen: closed during the press", TileGate.of(false, false, false, false) == TileGate.Act.CLOSED);
        ok("the editor with its sheet takes OK itself", TileGate.of(true, false, true, true) == TileGate.Act.EDITOR);
        ok("stuck: an editor whose sheet is gone ends, then the tile runs", TileGate.of(true, false, true, false) == TileGate.Act.END_EDITOR);
        ok("taken first, then the editor rule", TileGate.of(false, true, true, true) == TileGate.Act.ADOPT);
        String m = a.length > 0 ? a[0] : ".";
        String mc = new String(Files.readAllBytes(Paths.get(m, "src/org/lumen/projector/panel/MenuController.java")), "UTF-8");
        ok("onTile asks the rule first", mc.contains("    private void onTile(String id) {\n        TileGate.Act act = tileAct();\n"));
        ok("onTile takes the window on screen", mc.contains("            panel = shown;\n            act = tileAct();\n"));
        ok("onTile ends an editor without its sheet", mc.contains("            endEditor();\n            act = tileAct();\n"));
        ok("onTile runs only on RUN", mc.contains("        if (act != TileGate.Act.RUN) return;"));
        ok("the rule reads the window on screen and the editor's sheet", mc.contains(
                "        return TileGate.of(panel != null && panel.isShowing(), shown != null && shown != panel, editing(),\n"
                        + "                panel != null && panel.sideSeen());"));
        ok("the window on screen is the host's, holding the card", mc.contains("        return q.holdsCard() ? q : null;"));
        String qp = new String(Files.readAllBytes(Paths.get(m, "src/org/lumen/projector/panel/QpdPanel.java")), "UTF-8");
        ok("QpdPanel: the card's window", qp.contains("    boolean holdsCard() { return root != null && card.getParent() == root; }"));
        ok("QpdPanel: the editor's sheet on screen", qp.contains(
                "        return side != null && root != null && side.getParent() == root && root.isAttachedToWindow();"));
        System.out.println("TileGateTest: " + passed + " passed, " + failed + " failed");
        if (failed > 0) System.exit(1);
    }
}
