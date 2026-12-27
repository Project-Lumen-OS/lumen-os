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

    private final File table = new File(System.getProperty("lumen.root"), "platform/image/lumen_legacy_names.tsv");
    private final List<String[]> rows = LegacyPrefs.rows(table);

    /** Every name moves to one of its own: two old files under one new name would be the settings of one of them lost. */
    @Test public void aNameHasOneFile() {
        check(!rows.isEmpty(), "the images have their table");
        for (int at : new int[] {0, 1}) check(rows.stream().map(r -> r[at]).distinct().count() == rows.size(), "a name twice in column " + at);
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

    /** Android reads a backup over its file. One under the new name that does not go would hide the settings that move there. */
    @Test public void aBackupThatDoesNotGoKeepsTheOldFile() throws Exception {
        File data = Files.createTempDirectory("legacy_prefs").toFile();
        File sp = new File(data, "shared_prefs");
        String[] r = rows.get(0);
        File bak = new File(sp, r[1] + ".xml.bak");
        write(new File(sp, r[0] + ".xml"), "<map>old</map>");
        write(new File(bak, "stays"), "");
        check(LegacyPrefs.move(data, rows) == 0, "nothing moves");
        check("<map>old</map>".equals(read(new File(sp, r[0] + ".xml"))), "the settings are where they were");
        check(new File(bak, "stays").delete(), "now it can go");
        check(LegacyPrefs.move(data, rows) == 1, "the next start moves it");
        check("<map>old</map>".equals(read(new File(sp, r[1] + ".xml"))), "with the user's values");
    }
}
