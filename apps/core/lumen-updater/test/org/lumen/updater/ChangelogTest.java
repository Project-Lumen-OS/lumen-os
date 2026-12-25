// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

import java.util.Arrays;
import java.util.List;

/** The notes of a release as a list on the update screen (Changelog). */
public final class ChangelogTest {
    private static int fails, runs;

    private static void eq(String what, Object want, Object got) {
        runs++;
        if (!want.equals(got)) {
            fails++;
            System.out.println("FAIL " + what + ": want " + want + ", got " + got);
        }
    }

    public static void main(String[] a) {
        List<String> none = Arrays.asList();
        eq("no notes", none, Changelog.lines(null));
        eq("blank notes", none, Changelog.lines(" \n\n "));
        eq("one paragraph stays one", Arrays.asList("Faster start."), Changelog.lines("Faster start."));
        eq("list marks dropped", Arrays.asList("Faster start", "New menu", "Fixes"),
                Changelog.lines("- Faster start\n* New menu\n\u2022 Fixes"));
        eq("blank lines and CRLF", Arrays.asList("One", "Two"), Changelog.lines("One\r\n\r\n  Two  \r\n"));
        eq("a dash inside a line stays", Arrays.asList("Wi-Fi - faster"), Changelog.lines("- Wi-Fi - faster"));
        eq("a line of marks only is dropped", Arrays.asList("A"), Changelog.lines("A\n- \n*"));

        System.out.println(fails == 0 ? "changelog tests passed=" + runs + " failed=0" : "changelog tests failed=" + fails);
        if (fails != 0) System.exit(1);
    }
}
