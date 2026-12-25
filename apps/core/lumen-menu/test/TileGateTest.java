// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

/**
 * TileGate: a tile's OK in the window on screen always does its job (TITAN Noir Max user, beta25: the card opened,
 * its sliders moved, every tile did nothing until a restart). The host side (a waiting window that closes
 * tells its owner) is reproduced on the real ActivityPanelHost in test/keytools.
 */
public final class TileGateTest {
    private static int passed, failed;

    private static void ok(String what, boolean cond) {
        if (cond) passed++;
        else { failed++; System.out.println("FAIL " + what); }
    }

    public static void main(String[] a) {
        ok("the menu's window on screen: the tile runs", TileGate.of(true, false, false, false) == TileGate.Act.RUN);
        ok("stuck: the menu lost its window, the card's window on screen is taken",
                TileGate.of(false, true, false, false) == TileGate.Act.ADOPT);
        ok("stuck: the menu holds another window, the card's window on screen is taken",
                TileGate.of(true, true, false, false) == TileGate.Act.ADOPT);
        ok("no window of the menu on screen: closed during the press", TileGate.of(false, false, false, false) == TileGate.Act.CLOSED);
        ok("the editor with its sheet takes OK itself", TileGate.of(true, false, true, true) == TileGate.Act.EDITOR);
        ok("stuck: an editor whose sheet is gone ends, then the tile runs", TileGate.of(true, false, true, false) == TileGate.Act.END_EDITOR);
        ok("taken first, then the editor rule", TileGate.of(false, true, true, true) == TileGate.Act.ADOPT);
        System.out.println("TileGateTest: " + passed + " passed, " + failed + " failed");
        if (failed > 0) System.exit(1);
    }
}
