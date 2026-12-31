// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.jmgo.heat;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.lumen.jmgo.power.FakeShark;

/** The temperatures of a JMGO projector: the voltages of the vendor, and the degrees that its stock makes of them. */
class DlpHeatTest {
    private final FakeShark shark = new FakeShark();

    private static HeatTable model() throws IOException { return HeatTable.parse(Files.readString(Path.of(System.getProperty("jmgo.heat")))); }

    @Test
    void theHalfOfTheVoltageIs25Degrees() throws IOException {
        for (int channel : new int[] {0, 2, 3, 4, 5, 9}) shark.volts.put(channel, 512);
        Map<String, Double> now = new DlpHeat(shark, model()).read();
        assertThat(now.keySet()).containsExactly("laser1", "laser2", "laser3", "laser4", "lens", "dmd").inOrder();
        now.values().forEach(c -> assertThat(c).isWithin(0.001).of(25.0));
        assertThat(shark.calls).containsExactly("array 530 1c020a00.saradc 2", "array 530 1c020a00.saradc 3", "array 530 1c020a00.saradc 4", "array 530 1c020a00.saradc 5",
                "array 530 1c020a00.saradc 9", "array 530 1c020a00.saradc 0").inOrder();
    }

    /** By the formula of the stock: the resistance falls with the heat. 58 degrees is where the stock dims the light. */
    @Test
    void theWarmerTheLowerTheVoltage() throws IOException {
        HeatTable.Sensor laser = model().sensors.get("laser1");
        double last = 200;
        for (int raw : new int[] {100, 250, 400, 512, 700, 900}) {
            double c = DlpHeat.degrees(raw, laser);
            assertWithMessage("" + raw).that(c).isLessThan(last);
            last = c;
        }
        assertThat(DlpHeat.degrees(250, laser)).isWithin(0.1).of(57.7);
    }

    @Test
    void theHottestLaserCountsAndTheLensIsNone() throws IOException {
        DlpHeat heat = new DlpHeat(shark, model());
        shark.volts.putAll(Map.of(2, 500, 3, 300, 4, 512, 5, 480, 9, 100));
        assertThat(heat.laser()).isEqualTo(heat.read().get("laser2"));
        shark.volts.clear();
        assertThat(heat.laser()).isNull();
    }

    /** Neither end of the scale is a temperature, and a vendor that is gone has none. */
    @Test
    void aSensorThatDoesNotMeasureHasNoTemperature() throws IOException {
        DlpHeat heat = new DlpHeat(shark, model());
        shark.volts.putAll(Map.of(2, 0, 3, 1024, 4, -1, 5, 512));
        assertThat(heat.read().keySet()).containsExactly("laser4");
        shark.dead = true;
        assertThat(heat.read()).isEmpty();
        assertThat(heat.laser()).isNull();
    }

    /** For the guard: each the mean of five reads, a limit reached is a limit passed, and one bad sensor is not hidden by three good ones. */
    @Test
    void theGuardHearsTheHottestAndWhetherAllAreThere() throws IOException {
        DlpHeat heat = new DlpHeat(shark, model());
        shark.volts.putAll(Map.of(2, 500, 3, 300, 4, 512, 5, 480));
        DlpHeat.Lasers now = heat.lasers(-10);
        assertThat(shark.calls).hasSize(20);
        assertThat(now.all).isTrue();
        assertThat(now.hottest).isWithin(1e-9).of(heat.laser());
        assertThat(now.over(now.hottest)).isTrue();
        assertThat(now.over(now.hottest + 0.01)).isFalse();
        double coldest = heat.mean("laser3");
        assertThat(heat.lasers(coldest).all).isTrue();
        assertThat(heat.lasers(coldest + 0.01).all).isFalse();
        shark.volts.remove(3);
        now = heat.lasers(-10);
        assertThat(now.all).isFalse();
        assertThat(now.hottest).isWithin(1e-9).of(heat.laser());
        shark.volts.clear();
        assertThat(heat.lasers(-10).over(-300)).isFalse();
        assertThat(heat.mean("camera")).isNull();
        assertThat(new DlpHeat(shark, HeatTable.parse("converter\tx\nlens\t0\t10\t3413\t10")).lasers(-10).all).isFalse();
    }

    @Test
    void aTableThatIsNoneIsRefused() {
        for (String bad : new String[] {"", "converter\tx", "laser1\t2\t10\t3413\t10", "converter\tx\nlaser1\t2\t10", "converter\tx\nlaser1\t-1\t10\t3413\t10",
                "converter\tx\nlaser1\t2\t0\t3413\t10", "converter\tx\nlaser1\t2\t10\t0\t10", "converter\tx\nlaser1\t2\t10\t3413\t0", "converter\tx\na\t2\t10\t3413\t10\na\t3\t10\t3413\t10"}) {
            assertThrows(IllegalArgumentException.class, () -> HeatTable.parse(bad), bad);
        }
        assertThat(HeatTable.parse("converter\tx\nlaser1\t0\t10\t3413\t10").sensors.get("laser1").channel).isEqualTo(0);
    }
}
