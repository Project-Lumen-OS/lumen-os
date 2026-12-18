// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import java.nio.file.Files;
import java.nio.file.Paths;

/**
 * UnlistedValue: the game picture of the vendor (not an option of the picture mode list) shows its own label on the
 * row and on a remote key's bar, every family (TITAN Noir Max user, beta25: "..." in the professional settings).
 * Then the wiring: MenuController gives every choice row that placeholder, ProBar draws the row's placeholder.
 *   java org.lumen.menu.UnlistedValueTest MENU_MODULE_DIR
 */
public final class UnlistedValueTest {
    private static int passed, failed;

    private static void ok(String what, boolean cond) {
        if (cond) passed++;
        else { failed++; System.out.println("FAIL " + what); }
    }

    public static void main(String[] a) throws Exception {
        ok("the game picture, not listed, labelled: its label", UnlistedValue.showsLabel(null, "game", false, true));
        ok("a listed value: the option itself, no placeholder", !UnlistedValue.showsLabel(null, "game", true, true));
        ok("the device's placeholder wins", !UnlistedValue.showsLabel("Auto (full)", "game", false, true));
        ok("no label for the value: the dash, never a raw token", !UnlistedValue.showsLabel(null, "x9", false, false));
        ok("nothing read: the dash", !UnlistedValue.showsLabel(null, null, false, true));
        String m = a.length > 0 ? a[0] : ".";
        String mc = new String(Files.readAllBytes(Paths.get(m, "src/org/lumen/projector/panel/MenuController.java")), "UTF-8");
        ok("MenuController: every choice row gets the rule's placeholder", mc.contains(
                "        r.setPlaceholder(UnlistedValue.showsLabel(ph, val, i >= 0, val != null && labelled(f, val)) ? optionLabel(f, val) : ph);"));
        ok("MenuController: a label is the menu's own (runtime or MenuLabels)", mc.contains(
                "        return (as != null && MenuLabels.option(f, as) != 0) || MenuLabels.option(f, token) != 0;"));
        String bar = new String(Files.readAllBytes(Paths.get(m, "src/org/lumen/projector/panel/ProBar.java")), "UTF-8");
        ok("ProBar: the row's own text (option or placeholder)", bar.contains("CharSequence t = PageAccess.choiceLabel(c);"));
        String labels = new String(Files.readAllBytes(Paths.get(m, "src/org/lumen/projector/panel/MenuLabels.java")), "UTF-8");
        ok("MenuLabels: the game picture has its label", labels.contains("case \"picture.mode|game\": return R.string.lumen_m_pm_game;"));
        System.out.println("UnlistedValueTest: " + passed + " passed, " + failed + " failed");
        if (failed > 0) System.exit(1);
    }
}
