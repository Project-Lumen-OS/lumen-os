// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.jmgo.heat;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;

import org.junit.jupiter.api.Test;

/** None of the numbers of the guard can be missing, and none can make it one that never acts. */
class GuardTableTest {
    private static String table() throws IOException { return HeatGuardTest.file("vendors/jmgo/lines/n5s/hal/heat_guard.tsv"); }

    @Test
    void itIsMorePatientRightAfterTheStart() throws IOException {
        GuardTable t = GuardTable.parse(table());
        assertThat(t.count(t.earlyMs - 1)).isEqualTo(t.countEarly);
        assertThat(t.count(t.earlyMs)).isEqualTo(t.count);
        assertThat(t.countEarly).isGreaterThan(t.count);
    }

    @Test
    void aTableWithAHoleIsNone() throws IOException {
        String all = table();
        for (String row : new String[] {"look", "count", "countdown", "nonsense", "laser", "lower", "iris", "floor"}) {
            assertThrows(IllegalArgumentException.class, () -> GuardTable.parse(all.replaceAll("(?m)^" + row + "\t.*\n", "")), row);
            assertThrows(IllegalArgumentException.class, () -> GuardTable.parse(all.replaceAll("(?m)^(" + row + "\t.*)\n", "$1\n$1\n")), row + " twice");
        }
        assertThrows(IllegalArgumentException.class, () -> GuardTable.parse(all.replaceAll("(?m)^fan\t.*\n", "")));
        assertThrows(IllegalArgumentException.class, () -> GuardTable.parse(all + "speed\t1\n"));
        assertThrows(IllegalArgumentException.class, () -> GuardTable.parse(all + "fan\t50\t51\t10\t10\n"));
        assertThrows(IllegalArgumentException.class, () -> GuardTable.parse(all + "fan\t60\t59\t100\t100\n"));
        assertThrows(IllegalArgumentException.class, () -> GuardTable.parse(all.replace("laser\t58\t58.5", "laser\t58\t57")));
        assertThrows(IllegalArgumentException.class, () -> GuardTable.parse(all.replace("look\t10\t5\t2", "look\t10\t0\t2")));
        assertThrows(IllegalArgumentException.class, () -> GuardTable.parse(all.replace("count\t3\t9", "count\t3\t2")));
        assertThrows(IllegalArgumentException.class, () -> GuardTable.parse(all + "fan\t57.6\t58\t100\t100\n"));
    }

    @Test
    void twoNumbersMayBeTheSame() throws IOException {
        String all = table().replace("laser\t58\t58.5", "laser\t58\t58").replace("count\t3\t9", "count\t3\t3") + "fan\t60\t60\t100\t100\n";
        assertThat(GuardTable.parse(all).fans).hasSize(5);
    }
}
