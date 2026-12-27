// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.sensors;

import static com.google.common.truth.Truth.assertThat;

import java.util.EnumSet;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.lumen.signal.SignalText;

/** From the table of a model and the answers of its vendor to the rows on screen. */
public final class SensorSheetTest {
    private static final Set<SensorItem> ALL = EnumSet.allOf(SensorItem.class);
    private static final SignalText.Words WORDS = new SignalText.Words() {
        @Override public String get(String key, Object... args) {
            switch (key) {
                case "degrees": return args[0] + " °C";
                case "percent": return args[0] + " %";
                case "metres": return args[0] + " m";
                default: return key;
            }
        }

        @Override public char decimal() { return ','; }
    };

    private static SensorSheet sheet(SensorValues v, Set<SensorItem> items) { return new SensorSheet(v, items, WORDS); }

    @Test
    void aModelIsAskedForWhatItsTableAndItsReaderHaveInCommon() {
        Set<SensorItem> model = SensorItems.parse("# c\nitem\tcall\tnote\ntemp_system\tIGmpf 438\tx\ntof\tIGmpf 279\tx\ncpu\t-\tno vendor call\nbogus\t-\t-\n");
        assertThat(model).containsExactly(SensorItem.TEMP_SYSTEM, SensorItem.TOF);
        Set<SensorItem> read = SensorItems.read(model, EnumSet.of(SensorItem.TEMP_SYSTEM, SensorItem.MOTION));
        assertThat(read).containsExactly(SensorItem.TEMP_SYSTEM);
        assertThat(SensorItems.shown(read)).containsExactly(SensorItem.TEMP_SYSTEM, SensorItem.TEMP_SOC, SensorItem.CPU, SensorItem.RAM);
        assertThat(SensorItems.read(SensorItems.parse(null), ALL)).isEmpty();
    }

    @Test
    void theFullSheetHasEveryValueAndTheCardTheShortOnes() {
        SensorValues v = new SensorValues();
        v.tempSystem = 41;
        v.tofMm = 2350;
        v.accel = new int[] {10, -20, 1000};
        v.cpuPercent = 23;
        SensorSheet s = sheet(v, ALL);
        assertThat(s.rows.toString()).isEqualTo("[# sec_temp, temp_system = 41 °C, # sec_position, tof = 2,35 m, accel = x 0,01  y −0,02  z 1,00, "
                + "# sec_system, cpu = 23 %]");
        assertThat(s.cardRows.toString()).isEqualTo("[temp_system = 41 °C, cpu = 23 %]");
    }

    @Test
    void theDmdFollowsTheLightSourceInTheFullSheetOnly() {
        SensorValues v = new SensorValues();
        v.tempSystem = 41;
        v.tempLight = 35;
        v.tempDmd = 36;
        assertThat(sheet(v, ALL).rows.toString()).isEqualTo("[# sec_temp, temp_system = 41 °C, temp_light = 35 °C, temp_dmd = 36 °C]");
        assertThat(sheet(v, ALL).cardRows.toString()).doesNotContain("temp_dmd");
        assertThat(sheet(v, EnumSet.of(SensorItem.TEMP_SYSTEM)).rows.toString()).isEqualTo("[# sec_temp, temp_system = 41 °C]");
    }

    @Test
    void aReadThatFailedClearsItsValueAndNoOther() {
        SensorValues v = new SensorValues();
        v.tempSystem = 50;
        v.tempDmd = 40;
        v.merge(new SensorValues(), EnumSet.of(SensorItem.TEMP_SYSTEM));
        assertThat(v.tempSystem).isNull();
        assertThat(v.tempDmd).isEqualTo(40);
    }

    @Test
    void whatNoSensorSaysIsNoValue() {
        assertThat(SensorValues.temp(0)).isNull();
        assertThat(SensorValues.temp(151)).isNull();
        assertThat(SensorValues.temp(47.4)).isEqualTo(47);
        assertThat(SensorValues.tof(0)).isNull();
        assertThat(SensorValues.tof(25_000)).isNull();
        assertThat(SensorValues.tof(1200)).isEqualTo(1200);
    }

    @Test
    void theLoadIsTheShareBetweenTwoLooks() {
        SystemStats s = new SystemStats();
        assertThat(s.cpu("cpu  100 0 100 800 0 0 0 0 0 0")).isNull();
        assertThat(s.cpu("cpu  150 0 150 900 0 0 0 0 0 0")).isEqualTo(50);
    }
}
