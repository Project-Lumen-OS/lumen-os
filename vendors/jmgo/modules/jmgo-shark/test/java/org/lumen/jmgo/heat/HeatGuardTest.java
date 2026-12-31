// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.jmgo.heat;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.lumen.jmgo.heat.HeatGuard.Fault;
import org.lumen.jmgo.heat.HeatGuard.Limit;
import org.lumen.jmgo.light.DlpBrightness;
import org.lumen.jmgo.light.LightTable;
import org.lumen.jmgo.power.FakeShark;
import org.lumen.jmgo.shark.SharkCall;

/**
 * The guard over the heat with the tables of the line, over a vendor whose sensors, fans and light the test holds: every limit from both sides, a
 * sensor that is dead, a service that is gone, and an app that starts again.
 */
class HeatGuardTest implements HeatGuard.Host {
    private static final int LASER1 = 2, LASER4 = 5, DMD = 0;
    /** An hour after the start of the projector: past the time in which it is more patient. */
    private static final long LATER = 3_600_000;
    private static final String START = "R431G441B437C0", BRIGHTEST = "R1023G950B920C0";

    private final FakeShark hal = new FakeShark();
    private final List<String> heard = new ArrayList<>();
    private String first;
    private DlpBrightness light;
    private HeatGuard guard;
    private long now = LATER;

    @Override public void lowered(Limit why) { heard.add("lowered " + why); }

    @Override public void warn(Fault why, int seconds) { heard.add("warn " + why + " " + seconds); }

    @Override public void calm() { heard.add("calm"); }

    @Override public void turnOff(Fault why) { heard.add("off " + why); }

    static String file(String path) throws IOException { return Files.readString(Path.of(System.getProperty("lumen.root"), path)); }

    private static HeatTable sensors() throws IOException { return HeatTable.parse(file("vendors/jmgo/lines/n5s/hal/heat.tsv")); }

    /** What the converter measures at {@code degrees} or just above them; one more is just under them. */
    static int raw(double degrees, String sensor) throws IOException {
        HeatTable.Sensor s = sensors().sensors.get(sensor);
        int raw = 1023;
        while (DlpHeat.degrees(raw, s) < degrees) raw--;
        return raw;
    }

    /** The app starts: a new guard over the same projector. */
    private void app(String dmd) throws IOException {
        light = new DlpBrightness(hal, LightTable.parse(file("devices/kd21cn/hal/light.tsv")), new DlpBrightness.Boot() {
            @Override public String first() { return first; }

            @Override public boolean keep(String currents) {
                first = currents;
                return true;
            }
        }, ms -> { }, hal.log::add);
        DlpHeat heat = new DlpHeat(hal, sensors());
        guard = new HeatGuard(hal, heat, new DmdHeat(hal, heat, file(dmd)), GuardTable.parse(file("vendors/jmgo/lines/n5s/hal/heat_guard.tsv")), light, this, hal.log::add);
    }

    @BeforeEach
    void aCoolProjectorAtTheLevelOfItsStart() throws IOException {
        hal.currents = START;
        cool();
        app("vendors/jmgo/lines/n5s/hal/dmd.tsv");
    }

    private void cool() throws IOException {
        for (int channel = LASER1; channel <= LASER4; channel++) hal.volts.put(channel, 480);
        hal.volts.put(DMD, 480);
    }

    private void laser(double degrees) throws IOException { hal.volts.put(LASER4, raw(degrees, "laser4")); }

    private void justUnder(double degrees) throws IOException { hal.volts.put(LASER4, raw(degrees, "laser4") + 1); }

    /** One look, and the time goes on to the next. */
    private long look() {
        long next = guard.look(now);
        now += next;
        return next;
    }

    private String level() {
        DlpBrightness.Level l = light.read();
        return l == null ? "none" : l.now + " of " + l.top;
    }

    private List<String> heard() {
        List<String> out = new ArrayList<>(heard);
        heard.clear();
        return out;
    }

    @Test
    void aGoodLookOpensAllLevelsAndLeavesTheFansAsTheyWere() {
        assertThat(level()).isEqualTo("3 of 3");
        assertThat(guard.open()).isFalse();
        assertThat(look()).isEqualTo(10_000);
        assertThat(level()).isEqualTo("3 of 10");
        assertThat(guard.limit()).isEqualTo(Limit.NONE);
        assertThat(guard.open()).isTrue();
        assertThat(guard.irisClosed()).isFalse();
        assertThat(hal.duty).isEqualTo(new int[] {50, 50});
        assertThat(light.set(10)).isTrue();
        assertThat(look()).isEqualTo(10_000);
        assertThat(level()).isEqualTo("10 of 10");
        assertThat(hal.calls.stream().filter(c -> c.startsWith("put 230"))).hasSize(1);
        assertThat(heard).isEmpty();
    }

    /** Each step of the table on the way up, and one degree lower on the way down. */
    @Test
    void theFansFollowTheHottestLaser() throws IOException {
        double[] steps = {54.5, 55.5, 56.5, 57.5};
        int[][] duty = {{50, 50}, {50, 50}, {55, 60}, {70, 75}, {95, 100}};
        for (int i = 0; i < steps.length; i++) {
            justUnder(steps[i]);
            look();
            assertWithMessage("just under %s", steps[i]).that(hal.duty).isEqualTo(duty[i]);
            laser(steps[i]);
            assertThat(look()).isEqualTo(2_000);
            assertWithMessage("at %s", steps[i]).that(hal.duty).isEqualTo(duty[i + 1]);
        }
        for (int i = steps.length - 1; i > 0; i--) {
            laser(steps[i - 1] + 0.1);
            look();
            assertWithMessage("cooling, still %s", steps[i - 1] + 0.1).that(hal.duty).isEqualTo(duty[i + 1]);
            justUnder(steps[i - 1] + 0.1);
            look();
            assertWithMessage("cooler than %s", steps[i - 1] + 0.1).that(hal.duty).isEqualTo(duty[i]);
        }
        cool();
        look();
        assertThat(hal.duty).isEqualTo(new int[] {50, 50});
        assertThat(heard).isEmpty();
        assertThat(guard.limit()).isEqualTo(Limit.NONE);
    }

    /** TemperaturePIDControl sends it every two seconds: a speed that the fans have lost would stay lost. */
    @Test
    void aFasterStepIsSentWithEachLook() throws IOException {
        laser(57.5);
        for (int i = 0; i < 3; i++) look();
        assertThat(hal.calls.stream().filter(c -> c.equals("put 230 [95, 100]"))).hasSize(3);
        cool();
        for (int i = 0; i < 3; i++) look();
        assertThat(hal.calls.stream().filter(c -> c.equals("put 230 [50, 50]"))).hasSize(1);
    }

    @Test
    void theHottestOfTheFourCounts() throws IOException {
        for (int channel = LASER1; channel <= LASER4; channel++) {
            cool();
            hal.volts.put(channel, raw(57.5, "laser1"));
            look();
            assertWithMessage("channel %s", channel).that(hal.duty).isEqualTo(new int[] {95, 100});
        }
    }

    @Test
    void at58DegreesTheLightGoesDownByThreeLevels() throws IOException {
        look();
        light.set(10);
        justUnder(58);
        now += 10_000;
        look();
        assertThat(level()).isEqualTo("10 of 10");
        assertThat(heard()).isEmpty();
        laser(58);
        now += 10_000;
        look();
        assertThat(level()).isEqualTo("7 of 7");
        assertThat(guard.limit()).isEqualTo(Limit.HOT);
        assertThat(heard()).containsExactly("lowered HOT");
        assertThat(light.set(8)).isFalse();
        for (int i = 0; i < 4; i++) look();                        // the fans are looked after every 2 seconds, the light every 10
        assertThat(level()).isEqualTo("7 of 7");
        look();
        assertThat(level()).isEqualTo("4 of 4");
        now += 10_000;
        look();
        assertThat(level()).isEqualTo("1 of 1");
        now += 10_000;
        look();
        assertThat(level()).isEqualTo("1 of 1");
        assertThat(heard()).containsExactly("lowered HOT", "lowered HOT");
    }

    /** The levels come back when the laser has left the table of the fans, the light when the user chooses it. */
    @Test
    void theHoldEndsWithTheCoolLaserAndTheLightStays() throws IOException {
        look();
        light.set(10);
        laser(58);
        now += 10_000;
        look();
        laser(54.5);
        look();
        assertThat(level()).isEqualTo("7 of 7");
        justUnder(54.5);
        look();
        assertThat(level()).isEqualTo("7 of 10");
        assertThat(guard.limit()).isEqualTo(Limit.NONE);
        assertThat(light.set(10)).isTrue();
        assertThat(heard()).containsExactly("lowered HOT");
    }

    @Test
    void at58AndAHalfTheProjectorTurnsOff() throws IOException {
        look();
        justUnder(58.5);
        for (int i = 0; i < 40; i++) look();
        assertThat(heard()).containsExactly("lowered HOT");         // from 3 to 1, and no further
        laser(58.5);
        guard.look(now += 10_000);
        guard.look(now += 5_000);
        assertThat(heard()).isEmpty();
        guard.look(now += 5_000);
        assertThat(heard()).containsExactly("warn HOT 12");
        long warned = now;
        while (now < warned + 12_000) {
            assertThat(heard()).isEmpty();
            look();
        }
        assertThat(now).isEqualTo(warned + 12_000);
        look();
        assertThat(heard()).containsExactly("off HOT");
        cool();
        guard.look(now += 5_000);
        assertWithMessage("a projector that is still there").that(heard()).containsExactly("off HOT");
    }

    @Test
    void aLaserThatCoolsDownInTimeStopsTheEnd() throws IOException {
        laser(58.5);
        for (int i = 0; i < 3; i++) guard.look(now += 5_000);
        assertThat(heard()).containsExactly("lowered HOT", "warn HOT 12").inOrder();
        justUnder(58.5);
        guard.look(now += 5_000);
        assertThat(heard()).containsExactly("calm");
        guard.look(now += 20_000);
        assertThat(heard()).isEmpty();
        // it counts from the beginning
        laser(58.5);
        for (int i = 0; i < 2; i++) guard.look(now += 10_000);
        assertThat(heard()).isEmpty();
        guard.look(now += 5_000);
        assertThat(heard()).containsExactly("warn HOT 12");
    }

    /** AlarmUIController counts each fault by itself and takes it back only for a look that has read everything: a sensor that drops out hides no heat. */
    @Test
    void aLookThatCannotReadEverythingTakesNothingBack() throws IOException {
        look();
        now += 10_000;
        for (int i = 0; i < 5; i++) {
            if (i % 2 == 0) laser(58.5); else hal.volts.remove(LASER4);
            assertWithMessage("look %s", i).that(heard()).doesNotContain("warn HOT 12");
            guard.look(now += 5_000);
        }
        assertThat(heard()).containsExactly("warn HOT 12");
        long warned = now;
        hal.volts.remove(LASER4);
        while (now < warned + 12_000) look();
        assertThat(now).isEqualTo(warned + 12_000);
        assertThat(heard()).doesNotContain("calm");
        look();
        assertThat(heard()).containsExactly("off HOT");
    }

    /** The one that ends first is the one that the user hears of, and the other one loses no time by it. */
    @Test
    void twoFaultsCountDownEachByItself() throws IOException {
        look();
        hal.tachometer = new int[] {0, 1467};
        guard.look(now += 10_000);
        laser(58.5);
        guard.look(now += 5_000);
        guard.look(now += 5_000);
        assertThat(heard()).containsExactly("lowered HOT", "warn FAN 12").inOrder();
        guard.look(now += 5_000);
        long hot = now;
        assertThat(heard()).isEmpty();
        hal.tachometer = new int[] {1443, 1467};
        guard.look(now += 5_000);
        assertThat(heard()).containsExactly("calm", "warn HOT 7").inOrder();
        while (now < hot + 12_000) look();
        assertThat(now).isEqualTo(hot + 12_000);
        assertThat(heard()).isEmpty();
        look();
        assertThat(heard()).containsExactly("off HOT");
    }

    /** In the first three minutes the stock asks nine times. */
    @Test
    void afterTheStartItTakesNineLooks() throws IOException {
        now = 20_000;
        laser(58.5);
        for (int i = 0; i < 8; i++) guard.look(now += 5_000);
        assertThat(heard()).containsExactly("lowered HOT");
        guard.look(now += 5_000);
        assertThat(heard()).containsExactly("warn HOT 12");
    }

    @Test
    void theDmdHasOnlyAnEnd() throws IOException {
        look();
        light.set(10);
        hal.volts.put(DMD, raw(55, "dmd") + 1);
        for (int i = 0; i < 5; i++) guard.look(now += 10_000);
        assertThat(heard()).isEmpty();
        assertThat(level()).isEqualTo("10 of 10");
        hal.volts.put(DMD, raw(55, "dmd"));
        for (int i = 0; i < 3; i++) guard.look(now += 10_000);
        assertThat(heard()).containsExactly("warn HOT 12");
        assertThat(level()).isEqualTo("10 of 10");
    }

    /** The KD11CN with a light engine of 6.0.0 or later: its own temperature counts, and not the thermistor. */
    @Test
    void aNewerLightEngineSpeaksForItsDmd() throws IOException {
        hal.version = "6.0.0";
        hal.volts.put(DMD, raw(70, "dmd"));
        app("devices/kd11cn/hal/dmd.tsv");
        hal.function = new int[] {72, 0};
        look();
        light.set(10);
        guard.look(now += 10_000);
        assertThat(level()).isEqualTo("10 of 10");
        hal.function = new int[] {73, 0};
        guard.look(now += 10_000);
        assertThat(level()).isEqualTo("7 of 7");
        hal.function = new int[] {74, 0};
        for (int i = 0; i < 4; i++) guard.look(now += 10_000);
        assertThat(heard()).containsExactly("lowered HOT", "lowered HOT", "lowered HOT");
        hal.function = new int[] {75, 0};
        for (int i = 0; i < 3; i++) guard.look(now += 10_000);
        assertThat(heard()).containsExactly("warn HOT 12");
    }

    @Test
    void anOlderLightEngineOfTheSameModelHasTheThermistor() throws IOException {
        hal.version = "5.9.9";
        app("devices/kd11cn/hal/dmd.tsv");
        hal.function = new int[] {90, 0};
        look();
        assertThat(guard.limit()).isEqualTo(Limit.NONE);
        hal.volts.put(DMD, raw(55, "dmd"));
        for (int i = 0; i < 3; i++) guard.look(now += 5_000);
        assertThat(heard()).containsExactly("warn HOT 12");
        assertThat(hal.calls).doesNotContain("put 442 [4]");
    }

    /** One of the four says nothing, or something that is no temperature: no higher level at once, and the light of the start after the third look. */
    @Test
    void aDeadSensorTakesTheHigherLevelsAway() throws IOException {
        for (Integer dead : new Integer[] {null, 0, 1024, 1023, 860}) {
            cool();
            guard.look(now += 10_000);
            assertThat(light.set(10)).isTrue();
            if (dead == null) hal.volts.remove(LASER1); else hal.volts.put(LASER1, dead);
            guard.look(now += 10_000);
            assertWithMessage("%s", dead).that(guard.limit()).isEqualTo(Limit.UNREAD);
            assertThat(light.set(4)).isFalse();
            assertThat(hal.currents).isEqualTo(BRIGHTEST);
            guard.look(now += 5_000);
            assertThat(hal.currents).isEqualTo(BRIGHTEST);
            assertThat(heard()).isEmpty();
            guard.look(now += 5_000);
            assertThat(hal.currents).isEqualTo(START);
            assertThat(level()).isEqualTo("3 of 3");
            assertThat(heard()).containsExactly("lowered UNREAD");
            guard.look(now += 5_000);
            assertThat(heard()).isEmpty();
        }
        cool();
        guard.look(now += 5_000);
        assertThat(level()).isEqualTo("3 of 10");
        assertThat(hal.currents).isEqualTo(START);
    }

    /** The light of the start needs no guard, and neither does one that is darker than every level: only the levels above are gone. */
    @Test
    void aDeadSensorEndsNothingWhileTheLightIsNoBrighterThanAtTheStart() throws IOException {
        hal.volts.remove(LASER1);
        for (String own : new String[] {START, "R300G270B260C0"}) {
            hal.currents = own;
            first = null;
            app("vendors/jmgo/lines/n5s/hal/dmd.tsv");
            for (int i = 0; i < 20; i++) guard.look(now += 5_000);
            assertThat(heard()).isEmpty();
            assertThat(hal.currents).isEqualTo(own);
        }
    }

    /** No temperature and too much light, which the vendor does not lower: nobody knows how hot it gets, and it ends as in the stock (NTC_ERROR). */
    @Test
    void aBrightLightThatNobodyCanLowerWithoutATemperatureEnds() throws IOException {
        look();
        light.set(10);
        hal.volts.remove(LASER1);
        hal.textWrites = 0;
        guard.look(now += 10_000);
        guard.look(now += 5_000);
        assertThat(heard()).isEmpty();
        guard.look(now += 5_000);
        assertThat(heard()).containsExactly("warn UNREAD 12");
        hal.textWrites = Integer.MAX_VALUE;
        guard.look(now += 5_000);
        assertThat(heard()).containsExactly("lowered UNREAD", "calm").inOrder();
        assertThat(hal.currents).isEqualTo(START);
        for (int i = 0; i < 5; i++) guard.look(now += 5_000);
        assertThat(heard()).isEmpty();
    }

    /** With every temperature the light may be whatever it is: the heat ends it. */
    @Test
    void aLightThatCannotBeReadEndsNothingWhileTheTemperaturesAreGood() {
        hal.gone.add(SharkCall.DISPLAY_GET_BRIGHTNESS);
        for (int i = 0; i < 9; i++) guard.look(now += 5_000);
        hal.refusesArrays = true;                                  // and the fans take no speed
        guard.stop();
        for (int i = 0; i < 9; i++) guard.look(now += 5_000);
        assertThat(guard.limit()).isEqualTo(Limit.FANS);
        assertThat(heard()).isEmpty();
    }

    /** The performance mode of each model (BRIGHTNESS_VALUE, mode 16), which the stock keeps for the next start. */
    @Test
    void aLightAboveEveryLevelIsBroughtDownAtTheFirstLook() throws IOException {
        for (String[] mode : new String[][] {{"R1023G1023B1023C0", BRIGHTEST}, {"R540G1023B950C0", "R540G950B920C0"}}) {
            hal.currents = mode[0];
            first = null;
            cool();
            hal.volts.remove(LASER1);                              // it waits for no temperature
            app("vendors/jmgo/lines/n5s/hal/dmd.tsv");
            look();
            assertThat(hal.currents).isEqualTo(mode[1]);
            assertThat(level()).isEqualTo("10 of 10");
            cool();
            laser(58);
            guard.look(now += 5_000);
            assertThat(level()).isEqualTo("7 of 7");
            assertThat(heard()).containsExactly("lowered HOT");
        }
    }

    @Test
    void aLightAboveEveryLevelIsAskedForUntilItIsTaken() {
        hal.currents = "R1023G1023B1023C0";
        hal.textWrites = 0;
        look();
        look();
        assertThat(hal.currents).isEqualTo("R1023G1023B1023C0");
        hal.textWrites = Integer.MAX_VALUE;
        look();
        assertThat(hal.currents).isEqualTo(BRIGHTEST);
        // from then on nobody but Lumen writes the light. After a sleep it is asked again
        hal.currents = "R1023G1023B1023C0";
        look();
        assertThat(hal.currents).isEqualTo("R1023G1023B1023C0");
        guard.stop();
        look();
        assertThat(hal.currents).isEqualTo(BRIGHTEST);
    }

    @Test
    void oneBadLookIsForgotten() {
        look();
        light.set(10);
        hal.dead = true;
        assertThat(guard.look(now += 10_000)).isEqualTo(5_000);
        guard.look(now += 5_000);
        hal.dead = false;
        guard.look(now += 5_000);
        assertThat(level()).isEqualTo("10 of 10");
        hal.dead = true;
        for (int i = 0; i < 2; i++) guard.look(now += 10_000);
        hal.dead = false;
        guard.look(now += 5_000);
        assertThat(level()).isEqualTo("10 of 10");
        assertThat(heard()).isEmpty();
    }

    /** The three that still speak are heard. */
    @Test
    void heatCountsAlsoBesideADeadSensor() throws IOException {
        look();
        light.set(10);
        hal.volts.remove(LASER1);
        laser(58.5);
        for (int i = 0; i < 3; i++) guard.look(now += 10_000);
        assertThat(heard()).contains("warn HOT 12");
        assertThat(hal.duty).isEqualTo(new int[] {95, 100});
        assertThat(light.level()).isEqualTo(1);
    }

    /** Our choice, the middle of the table: the stock would go to its slowest step. */
    @Test
    void withoutAnyTemperatureTheFansTurnFasterThanAtTheStart() throws IOException {
        for (int channel = LASER1; channel <= LASER4; channel++) hal.volts.remove(channel);
        assertThat(look()).isEqualTo(5_000);
        assertThat(hal.duty).isEqualTo(new int[] {70, 75});
        cool();
        look();
        assertThat(hal.duty).isEqualTo(new int[] {50, 50});
    }

    /** The lasers stay as bright as they were, and the only one who can still turn them off is Android. */
    @Test
    void aDeadServiceEndsAfterThreeLooks() {
        look();
        light.set(10);
        hal.dead = true;
        guard.look(now += 10_000);
        guard.look(now += 5_000);
        assertThat(heard()).isEmpty();
        guard.look(now += 5_000);
        assertThat(heard()).containsExactly("warn UNREAD 12");
        long warned = now;
        while (now < warned + 12_000) look();
        assertThat(now).isEqualTo(warned + 12_000);
        assertThat(heard()).isEmpty();
        look();
        assertThat(heard()).containsExactly("off UNREAD");
    }

    /** Right after the start the service may still be on its way. */
    @Test
    void aServiceThatComesLateEndsNothing() {
        now = 20_000;
        hal.dead = true;
        for (int i = 0; i < 8; i++) guard.look(now += 5_000);
        assertThat(heard()).isEmpty();
        hal.dead = false;
        guard.look(now += 5_000);
        assertThat(level()).isEqualTo("3 of 10");
        assertThat(heard()).isEmpty();
        hal.dead = true;
        now += 5_000;                                              // the next one that counts is ten seconds behind a good one
        for (int i = 0; i < 9; i++) guard.look(now += 5_000);
        assertThat(heard()).containsExactly("warn UNREAD 12");
    }

    @Test
    void aServiceThatStartsAgainStopsTheEnd() {
        look();
        light.set(10);
        hal.dead = true;
        for (int i = 0; i < 4; i++) guard.look(now += 5_000);
        assertThat(heard()).containsExactly("warn UNREAD 12");
        hal.dead = false;
        guard.look(now += 5_000);
        assertThat(heard()).containsExactly("calm");
        assertThat(level()).isEqualTo("10 of 10");
    }

    @Test
    void fansThatTakeNoSpeedOpenNothing() {
        hal.refusesArrays = true;
        look();
        assertThat(guard.limit()).isEqualTo(Limit.FANS);
        assertThat(guard.open()).isFalse();
        assertThat(level()).isEqualTo("3 of 3");
        hal.refusesArrays = false;
        look();
        assertThat(level()).isEqualTo("3 of 10");
        for (SharkCall fans : new SharkCall[] {SharkCall.FAN_SET_DUTY, SharkCall.FAN_GET_TACHOMETER}) {
            guard.stop();
            hal.gone.add(fans);
            look();
            assertWithMessage("%s", fans).that(level()).isEqualTo("3 of 3");
            hal.gone.clear();
            look();
            assertThat(level()).isEqualTo("3 of 10");
        }
    }

    @Test
    void aFanThatStandsStillTurnsTheProjectorOff() {
        look();
        hal.tachometer = new int[] {1443, 0};
        guard.look(now += 10_000);
        assertThat(level()).isEqualTo("3 of 3");
        guard.look(now += 5_000);
        assertThat(heard()).isEmpty();
        guard.look(now += 5_000);
        assertThat(heard()).containsExactly("warn FAN 12");
        long warned = now;
        while (now < warned + 12_000) look();
        assertThat(now).isEqualTo(warned + 12_000);
        assertThat(heard()).isEmpty();
        assertThat(look()).isEqualTo(5_000);
        assertThat(heard()).containsExactly("off FAN");
    }

    /** They turn as they did, which is enough for the light of the start and not for more. */
    @Test
    void fansThatTakeNoSpeedAnyMoreTakeTheHigherLevelsAway() {
        look();
        light.set(10);
        guard.stop();
        hal.refusesArrays = true;
        for (int i = 0; i < 2; i++) guard.look(now += 5_000);
        assertThat(hal.currents).isEqualTo(BRIGHTEST);
        guard.stop();                                              // a sleep: it counts from the beginning
        for (int i = 0; i < 2; i++) guard.look(now += 5_000);
        assertThat(hal.currents).isEqualTo(BRIGHTEST);
        guard.look(now += 5_000);
        assertThat(hal.currents).isEqualTo(START);
        for (int i = 0; i < 9; i++) guard.look(now += 5_000);
        assertThat(heard()).containsExactly("lowered FANS");
    }

    /** GeneralFanPolicy.getFanStatus: fewer numbers than fans, or none, are FAN_ERROR too. */
    @Test
    void fansThatDoNotSayWhetherTheyTurnEndAsOneThatStandsStill() throws IOException {
        for (int[] says : new int[][] {{1443}, {}, null}) {
            hal.tachometer = says;
            if (says == null) hal.gone.add(SharkCall.FAN_GET_TACHOMETER);
            app("vendors/jmgo/lines/n5s/hal/dmd.tsv");
            for (int i = 0; i < 2; i++) guard.look(now += 5_000);
            assertThat(guard.limit()).isEqualTo(Limit.FANS);
            assertThat(heard()).isEmpty();
            guard.look(now += 5_000);
            assertThat(heard()).containsExactly("warn FAN 12");
        }
    }

    /** 44 of 100 is level 5. A start that was brighter than that had an open iris in the stock, and keeps its light. */
    @Test
    void anIrisThatMayBeClosedEndsAtLevelFive() throws IOException {
        hal.pin = "0\n";
        look();
        assertThat(level()).isEqualTo("3 of 5");
        assertThat(guard.limit()).isEqualTo(Limit.IRIS);
        assertThat(guard.irisClosed()).isTrue();
        hal.pin = "";
        app("vendors/jmgo/lines/n5s/hal/dmd.tsv");
        look();
        assertThat(level()).isEqualTo("3 of 5");
        assertThat(guard.irisClosed()).isFalse();
        hal.pin = "1\n";                                           // the vendor shows the pin when the start is complete
        look();
        assertThat(level()).isEqualTo("3 of 10");
        hal.gone.add(SharkCall.GPIO_GET_VALUE);
        app("vendors/jmgo/lines/n5s/hal/dmd.tsv");
        look();
        assertThat(level()).isEqualTo("3 of 5");
        assertThat(guard.irisClosed()).isFalse();
        hal.gone.clear();
        first = "R820G810B780C0";
        hal.pin = "0";
        app("vendors/jmgo/lines/n5s/hal/dmd.tsv");
        look();
        assertThat(level()).isEqualTo("3 of 8");
    }

    @Test
    void aProjectorThatGoesToSleepHasTheFansOfTheStart() throws IOException {
        laser(58.5);
        for (int i = 0; i < 3; i++) guard.look(now += 5_000);
        assertThat(hal.duty).isEqualTo(new int[] {95, 100});
        heard.clear();
        guard.stop();
        assertThat(heard()).containsExactly("calm");
        assertThat(hal.duty).isEqualTo(new int[] {50, 50});
        assertThat(guard.limit()).isEqualTo(Limit.UNREAD);
        cool();
        hal.calls.clear();
        look();
        assertWithMessage("the kernel may have other fans after a sleep").that(hal.calls).contains("put 230 [50, 50]");
        assertThat(guard.limit()).isEqualTo(Limit.NONE);
        guard.stop();
        assertThat(heard()).isEmpty();
        // nothing of before the sleep is counted after it
        laser(58.5);
        for (int i = 0; i < 2; i++) guard.look(now += 5_000);
        heard.clear();
        guard.stop();
        for (int i = 0; i < 2; i++) guard.look(now += 5_000);
        assertThat(heard()).isEmpty();
        guard.look(now += 5_000);
        assertThat(heard()).containsExactly("warn HOT 12");
    }

    /** The app died while the light was at 8: nothing changes before the guard has looked, and nothing jumps then. */
    @Test
    void aRestartOfTheAppKeepsTheLightAndOpensItAfterTheFirstLook() throws IOException {
        look();
        light.set(8);
        String eight = hal.currents;
        app("vendors/jmgo/lines/n5s/hal/dmd.tsv");
        assertThat(level()).isEqualTo("3 of 3");
        assertThat(light.set(9)).isFalse();
        look();
        assertThat(level()).isEqualTo("8 of 10");
        assertThat(hal.currents).isEqualTo(eight);
        // and with a dead sensor behind the restart it goes down
        hal.volts.remove(LASER1);
        app("vendors/jmgo/lines/n5s/hal/dmd.tsv");
        for (int i = 0; i < 3; i++) guard.look(now += 5_000);
        assertThat(hal.currents).isEqualTo(START);
    }

    @Test
    void theLogSaysWhatWasSeenAndEndsWithTheNews() throws IOException {
        hal.volts.remove(LASER1);
        laser(57);
        for (int i = 0; i < 9; i++) guard.look(now += 5_000);
        List<String> seen = hal.log.stream().filter(l -> l.startsWith("lasers")).toList();
        assertThat(seen).hasSize(3);
        assertThat(seen.get(2)).matches("lasers 57\\.\\d, not all, dmd 28\\.\\d: 3 in a row");
        hal.log.clear();
        cool();
        guard.look(now += 5_000);
        assertThat(hal.log).isEmpty();
        hal.tachometer = new int[] {1443, 0};
        laser(58.5);
        guard.look(now += 10_000);
        hal.refusesArrays = true;
        hal.gone.add(SharkCall.FAN_GET_TACHOMETER);
        guard.look(now += 5_000);
        seen = hal.log.stream().filter(l -> l.startsWith("lasers")).toList();
        assertThat(seen.get(0)).matches("lasers 58\\.\\d, dmd 28\\.\\d, fans \\[1443, 0\\]: HOT 1, FAN 1");
        assertThat(seen.get(1)).matches("lasers 58\\.\\d, dmd 28\\.\\d, fans not set, fans not read: HOT 2, FAN 2");
        hal.dead = true;
        guard.look(now += 5_000);
        assertThat(hal.log.get(hal.log.size() - 1)).isEqualTo("lasers none, not all, dmd none, fans not set, fans not read: HOT 2, UNREAD 1, FAN 3");
    }

    @Test
    void aStepIsThatOfTheTable() throws IOException {
        List<GuardTable.Fans> fans = GuardTable.parse(file("vendors/jmgo/lines/n5s/hal/heat_guard.tsv")).fans;
        assertThat(HeatGuard.step(fans, -1, 20)).isEqualTo(-1);
        assertThat(HeatGuard.step(fans, 3, 20)).isEqualTo(-1);
        assertThat(HeatGuard.step(fans, -1, 90)).isEqualTo(3);
        assertThat(HeatGuard.step(fans, 3, 55)).isEqualTo(1);
        assertThat(HeatGuard.step(fans, 3, 54.55)).isEqualTo(0);
        assertThat(HeatGuard.step(fans, -1, 54.5)).isEqualTo(0);
        assertThat(HeatGuard.step(fans, 3, 54.6)).isEqualTo(1);
    }
}
