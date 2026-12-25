// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.system;

import static com.google.common.truth.Truth.assertWithMessage;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

/**
 * The preferences that an app saved under a name of an older image: the table that the images carry, an old file moved to its new name
 * with the user's values, a backup taken as the file, an old file before a new one, nothing to move at the second start.
 */
@RunWith(RobolectricTestRunner.class)
public final class LegacyPrefsTest {
    private static void check(boolean ok, String what) {
        assertWithMessage(what).that(ok).isTrue();
    }

    private static void write(File f, String s) throws IOException {
        f.getParentFile().mkdirs();
        try (FileWriter w = new FileWriter(f)) { w.write(s); }
    }

    private static String read(File f) throws IOException {
        return f.exists() ? new String(Files.readAllBytes(f.toPath()), "UTF-8") : null;
    }

    private final File tree = new File(System.getProperty("lumen.gsi")), table = new File(tree, "platform/image/lumen_legacy_names.tsv");
    private final List<String[]> rows = LegacyPrefs.rows(table);

    @Test public void theTableOfTheImagesHasEveryNameThatMoved() throws Exception {
        check(rows.size() >= 20, "the table has the prefs rows of the apps (" + rows.size() + ")");
        int want = 0, have = 0;
        for (String l : Files.readAllLines(new File(tree, "tools/rename/names.tsv").toPath())) {
            String[] f = l.split("\t");
            if (f.length >= 5 && f[0].equals("compat") && f[1].equals("prefs") && f[4].equals("migrate")) {
                want++;
                for (String[] r : rows) if (r[0].equals(f[2]) && r[1].equals(f[3])) { have++; break; }
            }
        }
        check(want > 0 && want == have, "every prefs row of names.tsv is in the table (" + have + "/" + want + ")");
        check(LegacyPrefs.rows(new File(table.getPath() + ".none")).isEmpty(), "no table: no rows");
    }

    @Test public void theFilesMoveOnce() throws Exception {
        File data = Files.createTempDirectory("legacy_prefs").toFile();
        File sp = new File(data, "shared_prefs");
        String[] r0 = rows.get(0), r1 = rows.get(1), r2 = rows.get(2);
        String v0 = "<map><boolean name=\"auto\" value=\"true\" /></map>";
        write(new File(sp, r0[0] + ".xml"), v0);
        write(new File(sp, r1[0] + ".xml"), "<map>torn</map>");
        write(new File(sp, r1[0] + ".xml.bak"), "<map>backup</map>");
        write(new File(sp, r2[0] + ".xml"), "<map>old</map>");
        write(new File(sp, r2[1] + ".xml"), "<map>new</map>");
        write(new File(sp, r2[1] + ".xml.bak"), "<map>new backup</map>");
        write(new File(sp, "other.xml"), "<map>other</map>");
        int n = LegacyPrefs.move(data, rows);
        check(n == 3, "three files moved, got " + n);
        check(v0.equals(read(new File(sp, r0[1] + ".xml"))), r0[0] + " -> " + r0[1] + " with the user's values");
        check(!new File(sp, r0[0] + ".xml").exists(), r0[0] + ".xml is gone");
        check("<map>backup</map>".equals(read(new File(sp, r1[1] + ".xml"))), "the backup of " + r1[0] + " is its file");
        check(!new File(sp, r1[0] + ".xml.bak").exists(), "no old backup left");
        check("<map>old</map>".equals(read(new File(sp, r2[1] + ".xml"))), "an old file beats a new one");
        check(!new File(sp, r2[1] + ".xml.bak").exists(), "the new file's backup goes with it");
        check("<map>other</map>".equals(read(new File(sp, "other.xml"))), "a file of no row stays");
        check(LegacyPrefs.move(data, rows) == 0, "the second start moves nothing");
        check(LegacyPrefs.move(null, rows) == 0, "no storage: nothing");
    }
}
