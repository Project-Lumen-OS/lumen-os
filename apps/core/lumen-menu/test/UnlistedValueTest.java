// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

/**
 * UnlistedValue: the game picture of the vendor (not an option of the picture mode list) shows its own label on the
 * row and on a remote key's bar, every family (TITAN Noir Max user, beta25: "..." in the professional settings).
 */
public final class UnlistedValueTest {
    private static int passed, failed;

    private static void ok(String what, boolean cond) {
        if (cond) passed++;
        else { failed++; System.out.println("FAIL " + what); }
    }

    public static void main(String[] a) {
        ok("the game picture, not listed, labelled: its label", UnlistedValue.showsLabel(null, "game", false, true));
        ok("a listed value: the option itself, no placeholder", !UnlistedValue.showsLabel(null, "game", true, true));
        ok("the device's placeholder wins", !UnlistedValue.showsLabel("Auto (full)", "game", false, true));
        ok("no label for the value: the dash, never a raw token", !UnlistedValue.showsLabel(null, "x9", false, false));
        ok("nothing read: the dash", !UnlistedValue.showsLabel(null, null, false, true));
        System.out.println("UnlistedValueTest: " + passed + " passed, " + failed + " failed");
        if (failed > 0) System.exit(1);
    }
}
