// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.jmgo.heat;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;

import org.junit.jupiter.api.Test;
import org.lumen.jmgo.power.FakeShark;

/** Where the temperature of the DMD comes from, and what is none. */
class DmdHeatTest {
    private static final String BOTH = "thermistor\t0\t-\t55\nengine\t600\t73\t75\n";

    private final FakeShark hal = new FakeShark();

    private DmdHeat dmd(String table) throws IOException {
        return new DmdHeat(hal, new DlpHeat(hal, HeatTable.parse(HeatGuardTest.file("vendors/jmgo/lines/n5s/hal/heat.tsv"))), table);
    }

    @Test
    void theVersionIsReadAsTheStockReadsIt() {
        assertThat(DmdHeat.version("6.0.0\n")).isEqualTo(600);
        assertThat(DmdHeat.version("5.3.6")).isEqualTo(536);
        assertThat(DmdHeat.version("10.1")).isEqualTo(1010);
        assertThat(DmdHeat.version("6.0.12")).isEqualTo(612);
        assertThat(DmdHeat.version("5.12.3")).isEqualTo(623);
        assertThat(DmdHeat.version("6")).isEqualTo(600);
        assertThat(DmdHeat.version("6.0.0.beta")).isEqualTo(600);
        for (String none : new String[] {null, "", "v6.0.0", "6.0.x", "6..1"}) assertThat(DmdHeat.version(none)).isEqualTo(-1);
    }

    /** Two bytes with a sign, the lower one first. */
    @Test
    void theLightEngineSaysItInTwoBytes() throws IOException {
        hal.version = "6.1.0";
        DmdHeat dmd = dmd(BOTH);
        hal.function = new int[] {44, 0, 9, 9};
        assertThat(dmd.read(-10).degrees).isEqualTo(44.0);
        assertThat(hal.calls).containsExactly("put 442 [4]");
        hal.function = new int[] {0xfb, 0xff};
        assertThat(dmd.read(-10).degrees).isEqualTo(-5.0);
        hal.function = new int[] {0x2c, 0x01};
        assertThat(dmd.read(-10).degrees).isEqualTo(300.0);
        assertThat(dmd.read(-10).end).isTrue();
        hal.function = new int[] {0xef, 0xfe};                      // the stock says -273 for none
        assertThat(dmd.read(-10).degrees).isNull();
        hal.function = new int[] {60};                              // the answer to another question
        assertThat(dmd.read(-10).degrees).isNull();
        hal.function = new int[] {44, 0};
        assertThat(dmd.read(44).degrees).isEqualTo(44.0);
        assertThat(dmd.read(44.1).degrees).isNull();
        hal.refusesArrays = true;
        assertThat(dmd.read(-10).degrees).isNull();
        hal.refusesArrays = false;
        hal.dead = true;
        assertThat(dmd.read(-10).degrees).isNull();
    }

    /** Without the version nobody knows which of the two counts. */
    @Test
    void aLightEngineThatDoesNotSayItsVersionHasNoTemperatureYet() throws IOException {
        hal.volts.put(0, 480);
        hal.version = "";
        DmdHeat dmd = dmd(BOTH);
        assertThat(dmd.read(-10).degrees).isNull();
        hal.deadGet = true;
        assertThat(dmd.read(-10).degrees).isNull();
        hal.deadGet = false;
        hal.version = "3.0.4";
        assertThat(dmd.read(-10).degrees).isWithin(1).of(28);
        hal.version = "";
        assertThat(dmd.read(-10).degrees).isNotNull();              // it does not change while the projector runs
        assertThat(dmd("thermistor\t0\t-\t55").read(-10).degrees).isNotNull();
    }

    @Test
    void aTableThatIsNoneIsRefused() {
        for (String bad : new String[] {"", "engine\t600\t73\t75", "thermistor\t0\t55", "camera\t0\t-\t55", "thermistor\t0\t-\t-", BOTH + "engine\t600\t73\t75"}) {
            assertThrows(IllegalArgumentException.class, () -> dmd(bad), bad);
        }
    }
}
