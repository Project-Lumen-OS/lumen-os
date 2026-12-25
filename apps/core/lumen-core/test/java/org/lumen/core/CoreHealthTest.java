// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import static com.google.common.truth.Truth.assertThat;

import org.junit.jupiter.api.Test;

/** What Core and the image's watchdog say to each other, and a Core that crashes again and again. */
public class CoreHealthTest {
    @Test
    public void aSettledCoreClearsOnlyItsOwnBoots() {
        String line = CoreHealth.line("org.lumen.projector", 12);
        assertThat(line).isEqualTo("org.lumen.projector 12");
        assertThat(CoreHealth.counts("org.lumen.projector 12 3", line)).isTrue();
        assertThat(CoreHealth.counts("org.lumen.projector 123 3", line)).isFalse();
        assertThat(CoreHealth.counts("org.lumen.x50.projector 12 3", line)).isFalse();
        assertThat(CoreHealth.counts("", line)).isFalse();
        assertThat(CoreHealth.counts(null, line)).isFalse();
        assertThat(CoreHealth.counts(" 3", CoreHealth.line("org.lumen.projector", 0))).isFalse();
        assertThat(CoreHealth.line("org.lumen.projector", 1)).isEqualTo("org.lumen.projector 1");   // the first version of all
    }

    @Test
    public void aCoreKnowsTheVerdictAboutItself() {
        String line = "org.lumen.projector 12";
        assertThat(CoreHealth.rolledBack("rolled-back org.lumen.projector 12 crash-loop", line)).isTrue();
        for (String other : new String[] {null, "", "watching org.lumen.projector 12", "good org.lumen.projector 12", "rolled-back org.lumen.projector 123 no-health",
                "rolled-back org.lumen.x50.projector 12 no-health", "failed org.lumen.projector 12 no-health", "image"}) {
            assertThat(CoreHealth.rolledBack(other, line)).isFalse();
        }
        assertThat(CoreHealth.judged("good org.lumen.projector 12", line)).isTrue();
        assertThat(CoreHealth.judged("failed org.lumen.projector 12 no-health", line)).isTrue();
        for (String other : new String[] {null, "", "watching org.lumen.projector 12", "good org.lumen.projector 123", "good org.lumen.projector 1", "rolled-back org.lumen.projector 12 no-health"}) {
            assertThat(CoreHealth.judged(other, line)).isFalse();
        }
        assertThat(CoreHealth.starts("org.lumen.projector 12 3", line)).isEqualTo(3);
        for (String none : new String[] {null, "", "org.lumen.projector 123 3", "org.lumen.projector 12 x", "org.lumen.projector 12 -4"}) {
            assertThat(CoreHealth.starts(none, line)).isEqualTo(0);
        }
        assertThat(CoreHealth.quiet(4, "watching " + line, line, true)).isFalse();
        assertThat(CoreHealth.quiet(5, "watching " + line, line, true)).isTrue();
        assertThat(CoreHealth.quiet(5, "", line, false)).isTrue();         // it crashes before the watchdog has begun
        assertThat(CoreHealth.quiet(5, null, line, false)).isTrue();
        assertThat(CoreHealth.quiet(5, "good " + line, line, false)).isFalse();
        assertThat(CoreHealth.quiet(50, "", line, true)).isFalse();        // an image without a watchdog
        assertThat(CoreHealth.quiet(50, "image", line, true)).isFalse();
        assertThat(CoreHealth.quiet(5, "watching " + line + "3", line, true)).isFalse();
        assertThat(CoreHealth.quiet(5, "good " + line, line, true)).isFalse();   // much later in a good boot
        assertThat(CoreHealth.quiet(9, "failed " + line + " crash-loop", line, true)).isFalse();
        assertThat(CoreHealth.condemned(line + " crash-loop", line)).isTrue();
        for (String no : new String[] {null, "", line, line + "3 crash-loop", "org.lumen.x50.projector 12 no-health"}) assertThat(CoreHealth.condemned(no, line)).isFalse();
    }

    /** Android's own services restart in a long uptime, and the watchdog runs again and counts from nothing. */
    @Test
    public void aGoodCoreIsNotCountedOverWeeks() {
        String line = "org.lumen.projector 12", count = "", watching = "watching " + line, good = "good " + line;
        for (int week = 0; week < 10; week++) {
            // one start that the watchdog sees, one crash in its window, the verdict (Core sets its count to 0), one start after it
            for (String said : new String[] {watching, watching, good}) {
                int start = CoreHealth.start(count, said, line);
                assertThat(CoreHealth.quiet(start, said, line, true)).isFalse();
                count = line + " " + start;
                if (said.equals(good)) count = line + " 0";
            }
        }
        assertThat(CoreHealth.start(line + " 4", good, line)).isEqualTo(1);          // nobody was alive at the verdict
        assertThat(CoreHealth.start(line + " 4", watching, line)).isEqualTo(5);
        assertThat(CoreHealth.start(line + " 0", watching, line)).isEqualTo(1);
    }

    @Test
    public void onlyTheUserProvesThatCoreWorks() {
        assertThat(CoreHealth.proves("1userrequested", false)).isTrue();
        for (String settled : new String[] {"0", "0userrequested", "1lumen-ota"}) {
            assertThat(CoreHealth.proves(settled, true)).isTrue();
            assertThat(CoreHealth.proves(settled, false)).isFalse();
        }
        for (String never : new String[] {null, "", "1", "1lumen-core-rescue", "1recovery", "userrequested"}) {
            assertThat(CoreHealth.proves(never, true)).isFalse();
        }
    }

    /**
     * The watchdog of the images until 2026-12-19 (looks every 2 s, takes the update away at the fifth process and brings
     * nothing up again) and a Core that crashes some time after each start, in steps of 100 ms: whenever it crashes, a
     * process is alive when the verdict comes, and it is a quiet one.
     */
    @Test
    public void aCrashingCoreIsAliveWhenItIsTakenBack() {
        String line = "org.lumen.projector 12";
        for (int crash : new int[] {100, 300, 1_000, 2_000, 5_000, 20_000, 60_000}) {
            for (int boot : new int[] {0, 1_500, 30_000}) {
                int start = 0, born = 0, dead = -1, seen = -1, count = 0;
                boolean quiet = false, met = false;
                int pid = 0, takenAt = -1;
                for (int t = 0; t < 600_000 && takenAt < 0; t += 100) {
                    if (pid == 0 && t >= dead + 300) {                 // Android starts it again
                        pid = ++start;
                        born = t;
                        quiet = CoreHealth.quiet(start, t < boot ? "" : "watching " + line, line, t >= boot);
                    }
                    if (pid != 0 && t - born >= (quiet ? 10_000 : crash)) {
                        pid = 0;
                        dead = t;
                    }
                    if (t >= boot && (t - boot) % 2_000 == 0 && pid != 0 && pid != seen) {
                        seen = pid;
                        if (++count > 4) takenAt = t;
                    }
                }
                assertThat(takenAt).isAtLeast(0);
                // the reason stands there before the uninstall begins, and a quiet process does not end while it does
                met = pid != 0 && quiet;
                assertThat(met).isTrue();
            }
        }
    }
}
