// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import static com.google.common.truth.Truth.assertWithMessage;
import static org.lumen.dsuinstall.Installs.checkOk;
import static org.lumen.dsuinstall.Installs.hb;
import static org.lumen.dsuinstall.Installs.run;
import static org.lumen.dsuinstall.Installs.x50At;
import static org.lumen.dsuinstall.Installs.z9xAt;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

/**
 * The check and the install, line for line and write for write, as test/recorded has them. An install writes to a projector for good, so
 * a change of its order, of a place it writes to or of what it says is read here before it is made. A text that is another one lies in
 * build/gradle/live-installer/recorded after the test. If it should be so, copy it over the recorded one.
 */
@ExtendWith(FreshFolder.class)
final class SequenceTest {
    @Test void anHb() throws Exception { installed("hb", hb()); }

    @Test void aZ9x() throws Exception { installed("z9x", z9xAt("6.15.58")); }

    @Test void anX50() throws Exception { installed("x50", x50At("G0111", "1.3.38")); }

    /** the boot HAL refuses the switch: what is taken back, and in which order */
    @Test
    void aRefusedSwitch() throws Exception {
        Scenario s = hb();
        String id = checkOk(s);
        s.d.failSetActive = true;
        s.d.journal.clear();
        assertWithMessage("rc").that(run(s, "install", id)).isEqualTo(1);
        asRecorded("refused-switch", s);
    }

    private static void installed(String name, Scenario s) throws Exception {
        String id = checkOk(s);
        assertWithMessage("rc of the dry run").that(run(s, "dry", id)).isEqualTo(0);
        assertWithMessage("rc").that(run(s, "install", id)).isEqualTo(0);
        asRecorded(name, s);
    }

    private static void asRecorded(String name, Scenario s) throws Exception {
        List<String> got = new ArrayList<>();
        for (String l : s.d.journal) got.add(l.replace(s.d.root.getPath(), "ROOT"));
        Path want = Path.of(System.getProperty("installer.recorded"), name + ".txt"), changed = Path.of(System.getProperty("lumen.recorded"), name + ".txt");
        Files.deleteIfExists(changed);
        if (!got.equals(Files.readAllLines(want))) {
            Files.createDirectories(changed.getParent());
            Files.write(changed, got);
        }
        assertWithMessage("%s; the new text is %s", want, changed).that(got).containsExactlyElementsIn(Files.readAllLines(want)).inOrder();
    }
}
