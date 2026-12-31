// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.jmgo.light;

import static com.google.common.truth.Truth.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.lumen.jmgo.light.DlpBrightness.Fit;
import org.lumen.jmgo.power.FakeShark;

/** The light level over a vendor that keeps the currents: never brighter than at the first look of the boot, but for what the guard over the heat opens. */
class DlpBrightnessTest {
    private final FakeShark hal = new FakeShark();
    private final List<Long> pauses = new ArrayList<>();
    private String first;
    private boolean diskFull;

    private DlpBrightness light(LightTable table) {
        return new DlpBrightness(hal, table, new DlpBrightness.Boot() {
            @Override public String first() { return first; }

            @Override public boolean keep(String currents) {
                if (diskFull) return false;
                first = currents;
                return true;
            }
        }, pauses::add, hal.log::add);
    }

    private DlpBrightness light() { return light(LightTableTest.THREE); }

    private static String said(DlpBrightness.Level level) { return level == null ? "none" : level.now + " of " + level.top; }

    @Test
    void theFirstLookIsTheLimitOfTheBoot() {
        hal.currents = "R400G350B380C0\n";
        assertThat(said(light().read())).isEqualTo("2 of 2");
        assertThat(first).isEqualTo("R400G350B380C0");
        assertThat(light().set(3)).isFalse();
        assertThat(hal.calls).isEmpty();
        assertThat(hal.log).containsExactly("light level 3 refused, limit R400G350B380C0");
        assertThat(light().set(0)).isFalse();
        assertThat(hal.calls).isEmpty();
    }

    @Test
    void lowerAndBackToTheLightOfTheStart() {
        hal.currents = "R480G390B450C0";
        assertThat(said(light().read())).isEqualTo("3 of 3");
        assertThat(light().set(2)).isTrue();
        assertThat(hal.currents).isEqualTo("R400G350B380C0");
        // the app starts again: what it had before the user lowered it is still the limit
        assertThat(said(light().read())).isEqualTo("2 of 3");
        assertThat(light().set(3)).isTrue();
        assertThat(hal.currents).isEqualTo("R480G390B450C0");
        assertThat(hal.log).contains("light level 3: R480G390B450C0");
    }

    /** A unit whose own currents are lower than the table for one laser keeps that one down on every level. */
    @Test
    void noLaserGetsMoreThanAtTheStart() {
        hal.currents = "R500G340B460C0";
        assertThat(said(light().read())).isEqualTo("3 of 3");
        assertThat(light().set(2)).isTrue();
        assertThat(hal.currents).isEqualTo("R400G340B380C0");
    }

    /** BaseDisplayPolicy.setBrightnessAnim: 100 % of the range in six steps, 33 ms apart. */
    @Test
    void aLongWayGoesInTheStepsOfTheStock() {
        hal.currents = "R500G400B460C0";
        assertThat(light().set(1)).isTrue();
        assertThat(hal.calls).containsExactly("put 201 R467G384B434C0", "put 201 R434G367B407C0", "put 201 R400G350B380C0", "put 201 R367G334B354C0",
                "put 201 R334G317B327C0", "put 201 R300G300B300C0").inOrder();
        assertThat(pauses).containsExactly(33L, 33L, 33L, 33L, 33L);
    }

    @Test
    void aShortWayIsOneCall() {
        hal.currents = "R340G320B332C0";
        assertThat(said(light().read())).isEqualTo("1 of 1");
        first = "R440G370B412C0";
        hal.currents = "R400G350B380C0";
        assertThat(light().set(2)).isTrue();
        assertThat(hal.calls).containsExactly("put 201 R440G370B412C0");
        assertThat(pauses).isEmpty();
        hal.calls.clear();
        hal.currents = "R399G350B380C0";
        assertThat(light().set(2)).isTrue();
        assertThat(hal.calls).hasSize(1);
        hal.calls.clear();
        hal.currents = "R398G350B380C0";
        assertThat(light().set(2)).isTrue();
        assertThat(hal.calls).containsExactly("put 201 R419G360B396C0", "put 201 R440G370B412C0").inOrder();
    }

    @Test
    void aLightThatNoLevelHoldsIsNotTouched() {
        for (String odd : new String[] {"R299G300B300C0", "R501G400B460C0", "R400G350B380C1", "R400G350B380", "", "off"}) {
            first = null;
            hal.currents = odd;
            assertThat(light().read()).isNull();
            assertThat(first).isNull();
            assertThat(light().set(1)).isFalse();
        }
        hal.currents = null;
        assertThat(light().read()).isNull();
        assertThat(hal.calls).isEmpty();
        assertThat(hal.log).contains("light level 1 refused, limit unknown");
    }

    @Test
    void aStoredLimitThatIsNoneOfThisTableStopsEverything() {
        hal.currents = "R400G350B380C0";
        first = "R1023G950B920C0";
        assertThat(light().read()).isNull();
        assertThat(light().set(1)).isFalse();
        assertThat(hal.calls).isEmpty();
    }

    @Test
    void somebodyElseMadeItBrighterAndTheLimitStays() {
        first = "R400G350B380C0";
        hal.currents = "R500G400B460C0";
        assertThat(said(light().read())).isEqualTo("2 of 2");
        assertThat(light().set(2)).isTrue();
        assertThat(hal.currents).isEqualTo("R400G350B380C0");
    }

    @Test
    void aRefusedCallEndsTheWay() {
        hal.currents = "R500G400B460C0";
        hal.textWrites = 2;
        assertThat(light().set(1)).isFalse();
        assertThat(hal.calls).hasSize(3);
        assertThat(hal.log).contains("light R400G350B380C0 refused by the vendor");
    }

    @Test
    void aVendorThatKeepsSomethingElseIsNoSuccess() {
        hal.currents = "R400G350B380C0";
        first = "R440G370B412C0";
        hal.keeps = "R410G350B380C0";
        assertThat(light().set(2)).isFalse();
        assertThat(hal.log).contains("light level 2: R440G370B412C0 not read back");
    }

    @Test
    void aDeadServiceReadsNothingAndSaysWhy() {
        hal.dead = true;
        assertThat(light().read()).isNull();
        assertThat(hal.log).containsExactly("light not read: not running");
    }

    @Test
    void aWriteThatDiesIsNoSuccess() {
        hal.currents = "R440G370B412C0";
        DlpBrightness light = new DlpBrightness(hal, LightTableTest.THREE, new DlpBrightness.Boot() {
            @Override public String first() { return null; }

            @Override public boolean keep(String currents) { return hal.dead = true; }
        }, pauses::add, hal.log::add);
        assertThat(light.set(1)).isFalse();
        assertThat(hal.log).contains("light R405G353B384C0: not running");
    }

    /** Else the next start of the app would take the lower light for the first one, and the user would not get his own back. */
    @Test
    void withoutTheFirstLightOnTheDiskNoLevelIsWritten() {
        hal.currents = "R440G370B412C0";
        diskFull = true;
        String top = said(light().read());
        assertThat(light().set(1)).isFalse();
        assertThat(hal.currents).isEqualTo("R440G370B412C0");
        assertThat(hal.log).contains("light level 1 not written: the limit R440G370B412C0 is not on the disk");
        diskFull = false;
        assertThat(light().set(1)).isTrue();
        hal.log.clear();
        assertThat(said(light().read())).isEqualTo("1 of " + top.replaceAll(".* ", ""));
    }

    /** Only the guard over the heat opens what is above the light of the start, and its next word closes it again. */
    @Test
    void theGuardOpensTheLevelsAboveTheStart() {
        hal.currents = "R400G350B380C0";
        DlpBrightness light = light();
        light.room(3, light.levels());
        assertThat(said(light.read())).isEqualTo("2 of 3");
        assertThat(light.set(3)).isTrue();
        assertThat(hal.currents).isEqualTo("R500G400B460C0");
        light.room(DlpBrightness.START, light.levels());
        assertThat(said(light.read())).isEqualTo("2 of 2");
        assertThat(light.level()).isEqualTo(3);
        assertThat(light.set(3)).isFalse();
        assertThat(light.fit()).isEqualTo(Fit.LOWERED);
        assertThat(hal.currents).isEqualTo("R400G350B380C0");
        hal.calls.clear();
        assertThat(light.fit()).isEqualTo(Fit.KEPT);
        assertThat(hal.calls).isEmpty();
    }

    /** The guard has to know a light that is still too bright from one that is not. */
    @Test
    void aLightThatDoesNotGoDownIsNoneThatFits() {
        hal.currents = "R500G400B460C0";
        DlpBrightness light = light();
        light.room(3, 1);
        hal.textWrites = 0;
        assertThat(light.fit()).isEqualTo(Fit.FAILED);
        hal.textWrites = 9;
        hal.keeps = "R500G400B460C0";
        assertThat(light.fit()).isEqualTo(Fit.FAILED);
        hal.keeps = null;
        hal.textWrites = Integer.MAX_VALUE;
        hal.deadGet = true;
        assertThat(light.fit()).isEqualTo(Fit.FAILED);
        hal.deadGet = false;
        assertThat(light.fit()).isEqualTo(Fit.LOWERED);
        hal.currents = "R299G300B300C0";                           // darker than the table: the projector's own, and no risk
        hal.calls.clear();
        assertThat(light.fit()).isEqualTo(Fit.KEPT);
        hal.currents = "R501G400B460C0";
        assertThat(light.fit()).isEqualTo(Fit.FAILED);
        assertThat(hal.calls).isEmpty();
        hal.currents = "R400G350B380C0";
        first = "R1023G950B920C0";
        assertThat(light.fit()).isEqualTo(Fit.FAILED);
    }

    /** The performance mode of the stock: more current than any level, and no level of Lumen could lower it. */
    @Test
    void aLightAboveTheTableGoesDownToTheBrightestLevel() {
        hal.currents = "R500G410B460C0";
        diskFull = true;
        assertThat(light().tame()).isTrue();
        assertThat(hal.calls).containsExactly("put 201 R500G400B460C0");
        assertThat(said(light().read())).isEqualTo("3 of 3");
        assertThat(light().set(1)).isFalse();
        diskFull = false;
        assertThat(light().set(1)).isTrue();
        assertThat(first).isEqualTo("R500G400B460C0");
    }

    /** No laser gets more by it. */
    @Test
    void onlyTheLasersThatHaveTooMuchGoDown() {
        hal.currents = "R320G470B470C0";
        assertThat(light().tame()).isTrue();
        assertThat(hal.currents).isEqualTo("R320G400B460C0");
        assertThat(said(light().read())).isEqualTo("3 of 3");
    }

    @Test
    void aLightThatIsNotTooBrightIsNotTouchedByIt() {
        for (String own : new String[] {"R500G400B460C0", "R299G270B260C0", "R340G320B332C0"}) {
            hal.currents = own;
            assertThat(light().tame()).isTrue();
        }
        hal.currents = "off";
        assertThat(light().tame()).isFalse();
        assertThat(hal.calls).isEmpty();
        assertThat(first).isNull();
        hal.currents = "R501G400B460C0";
        hal.textWrites = 0;
        assertThat(light().tame()).isFalse();
    }

    /** The start was brighter than the guard may open: that light stays allowed. */
    @Test
    void theLightOfTheStartIsAlwaysThere() {
        hal.currents = "R500G400B460C0";
        DlpBrightness light = light();
        light.room(2, light.levels());
        assertThat(said(light.read())).isEqualTo("3 of 3");
    }

    @Test
    void aHeldLightGoesNoHigherWhateverIsOpen() {
        hal.currents = "R500G400B460C0";
        DlpBrightness light = light();
        light.room(3, 2);
        assertThat(said(light.read())).isEqualTo("2 of 2");
        assertThat(light.set(3)).isFalse();
        assertThat(light.fit()).isEqualTo(Fit.LOWERED);
        assertThat(hal.currents).isEqualTo("R400G350B380C0");
        light.room(3, light.levels());
        assertThat(said(light.read())).isEqualTo("2 of 3");
    }

    /** Less light may never wait for the disk. */
    @Test
    void downIsNoMatterOfTheDisk() {
        hal.currents = "R500G400B460C0";
        diskFull = true;
        DlpBrightness light = light();
        light.room(3, 1);
        assertThat(light.fit()).isEqualTo(Fit.LOWERED);
        assertThat(hal.currents).isEqualTo("R300G300B300C0");
        light.room(3, light.levels());
        assertThat(light.set(2)).isFalse();
        assertThat(hal.log).contains("light level 2 not written: the limit R500G400B460C0 is not on the disk");
    }

    @Test
    void whatWasLentComesBackAsFarAsItMay() {
        hal.currents = "R400G350B380C0";
        DlpBrightness light = light();
        assertThat(light.set(1)).isTrue();
        assertThat(light.back(3)).isFalse();                       // not yet: nobody has looked at the heat
        assertThat(light.level()).isEqualTo(2);
        assertThat(light.back(2)).isTrue();                        // that much needs nobody
        light.room(3, light.levels());
        assertThat(light.back(3)).isTrue();
        assertThat(light.level()).isEqualTo(3);
        light.room(3, 1);
        assertThat(light.back(3)).isTrue();                        // no more will come
        assertThat(light.level()).isEqualTo(1);
        hal.dead = true;
        assertThat(light.back(1)).isFalse();
        assertThat(light.level()).isEqualTo(0);
    }

    private static LightTable of(String model) throws IOException {
        return LightTable.parse(Files.readString(Path.of(System.getProperty("lumen.root"), "devices", model, "hal/light.tsv")));
    }

    static List<String> models() throws IOException {
        try (Stream<Path> all = Files.list(Path.of(System.getProperty("lumen.root"), "devices"))) {
            return all.filter(folder -> Files.isRegularFile(folder.resolve("hal/light.tsv"))).map(folder -> folder.getFileName().toString()).sorted().collect(Collectors.toList());
        }
    }

    /** The table of each model with this bridge: every level can be read back as itself. */
    @ParameterizedTest @MethodSource("models")
    void theTablesOfTheModels(String model) throws Exception {
        LightTable table = of(model);
        assertThat(table.size()).isEqualTo(10);
        for (int level = 10; level >= 1; level--) {
            assertThat(light(table).set(level)).isTrue();
            assertThat(said(light(table).read())).isEqualTo(level + " of 10");
        }
    }

    /** Two models of one line have levels of their own: what is right for one of them is a wrong current on the other. */
    @Test
    void theDarkestLevelIsThatOfTheModel() throws Exception {
        assertThat(of("kd11cn").at(1)).asList().containsExactly(340, 330, 300, 0).inOrder();
        assertThat(of("kd21cn").at(1)).asList().containsExactly(345, 320, 300, 0).inOrder();
        assertThat(of("kd11cn").at(10)).isEqualTo(of("kd21cn").at(10));
    }
}
