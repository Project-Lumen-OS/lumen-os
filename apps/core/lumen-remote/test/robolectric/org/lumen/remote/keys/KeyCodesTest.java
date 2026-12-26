// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.remote.keys;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import android.view.KeyEvent;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

/** The numbers in the table of the keys, which a program writes, are those of Android for the names in the tables of the remotes. */
@RunWith(RobolectricTestRunner.class)
public final class KeyCodesTest {
    private static final Path REMOTES = Path.of(System.getProperty("lumen.root"), "vendors/xgimi/remotes");

    /** The number of a key in Android, 0 for the - of a table. */
    private static int android(String name) {
        if (name.equals("-")) return 0;
        int code = KeyEvent.keyCodeFromString("KEYCODE_" + name);
        assertWithMessage("Android has KEYCODE_" + name).that(code).isNotEqualTo(KeyEvent.KEYCODE_UNKNOWN);
        return code;
    }

    /** The key names in column [at] of a table, below its head. */
    private static List<Integer> column(String table, int at) throws IOException {
        List<Integer> out = new ArrayList<>();
        boolean head = true;
        for (String line : Files.readAllLines(REMOTES.resolve(table))) {
            if (line.isEmpty() || line.startsWith("#")) continue;
            if (!head) out.add(android(line.split("\t")[at]));
            head = false;
        }
        return out;
    }

    @Test public void theKeysThatMayChange() {
        List<Integer> want = new ArrayList<>(), have = new ArrayList<>();
        for (String label : KeyTable.LABELS) want.add(android(label));
        for (int code : KeyTable.CODES) have.add(code);
        assertThat(have).isEqualTo(want);
    }

    @Test public void theKeysThatNeverChangeAndTheOnesThatAnActionPresses() throws IOException {
        List<Integer> fixed = new ArrayList<>(), pressed = new ArrayList<>();
        for (int code : KeyTable.FIXED) fixed.add(code);
        for (int code : KeyTable.ACTION_CODES) pressed.add(code);
        assertThat(fixed).isEqualTo(column("fixed_keys.tsv", 0));
        assertThat(pressed).isEqualTo(column("key_actions.tsv", 1));
    }
}
