// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.irislight;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.lumen.projector.parts.irislight.LaserTables.currents;
import static org.lumen.projector.parts.irislight.LaserTables.file;
import static org.lumen.projector.parts.irislight.LaserTables.name;
import static org.lumen.projector.parts.irislight.LaserTables.table;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * How far a unit may lower its light at f/5.5 and f/7, out of its own laser tables: never above the light that the stock has there, in any
 * zoom, mode or white. Whatever is missing or looks different keeps the lock of the stock.
 */
public final class UnitLaserTablesTest {
    private static final int F5_5 = IrisLight.F5_5, F7 = IrisLight.F7;

    @TempDir Path dir;

    private int[] tops() {
        UnitLaserTables u = UnitLaserTables.read(dir.toFile());
        return u == null ? null : new int[] {IrisLight.cap(u.at(F5_5)), IrisLight.cap(u.at(F7))};
    }

    @Test
    void theTopIsTheLastLevelUnderTheStockLight() {
        LaserTables.unit(dir, 8, 7);
        assertThat(tops()).isEqualTo(new int[] {8, 7});
        assertThat(UnitLaserTables.read(dir.toFile()).modes()).containsExactly(0, 16, 24);
        assertThat(UnitLaserTables.read(dir.toFile()).at(40)).isEmpty();
        for (int[][] table : UnitLaserTables.read(dir.toFile()).at(F7)) assertWithMessage("the ten levels of the menu").that(table).hasLength(10);
    }

    /** A mode of the Dangbei S9 Ultra Max has a level behind the last one, as bright as that. Nobody can choose it. */
    @Test
    void theLastLevelMayStandThereTwice() {
        LaserTables.unit(dir, 8, 7);
        int[][] twelve = java.util.Arrays.copyOf(table(7), 12);
        twelve[11] = twelve[10];
        LaserTables.write(dir, name("1200", F7), file(twelve));
        assertThat(tops()).isEqualTo(new int[] {8, 7});
        twelve[11] = currents(900);
        LaserTables.write(dir, name("1200", F7), file(twelve));
        assertThat(tops()).isNull();
    }

    /** The zoom may change at any time, so the darkest segment counts. */
    @Test
    void oneSegmentOfTheZoomIsEnoughToLowerTheTop() {
        LaserTables.unit(dir, 10, 7);
        assertWithMessage("a table that rises to its last level is free up to that").that(tops()).isEqualTo(new int[] {10, 7});
        LaserTables.write(dir, name(LaserTables.ZOOMS[1], F5_5), file(table(5)));
        assertThat(tops()).isEqualTo(new int[] {5, 7});
    }

    @Test
    void everyLaserCountsAndEveryLevelUnderTheTop() {
        for (int laser = 0; laser < 3; laser++) {
            int[][] t = table(10);
            t[4][laser] = 1000;                                        // level 4 is brighter, 5 to 9 are not
            List<int[][]> one = java.util.Collections.singletonList(java.util.Arrays.copyOfRange(t, 1, 11));
            assertThat(IrisLight.cap(one)).isEqualTo(3);
            t[4][laser] = t[10][laser];
            assertWithMessage("as bright as the stock is not brighter").that(IrisLight.cap(one)).isEqualTo(10);
        }
        assertThat(IrisLight.cap(List.of())).isEqualTo(0);
        assertThat(IrisLight.cap(null)).isEqualTo(0);
    }

    /** The RS30 Pro Flagship has a second set of currents, and nobody may be brighter there either. */
    @Test
    void theSecondSetOfLasersCountsToo() {
        LaserTables.unit(dir, 8, 7);
        String good = file(table(7)), level3 = "\"s16R\":160,\"s16G\":161,\"s16B\":162,\"s16C\":0,\"s16R_2nd\":0,\"s16G_2nd\":0,\"s16B_2nd\":0,\"s16C_2nd\":0";
        assertThat(good).contains(level3);
        LaserTables.write(dir, name("1200", F7), good.replaceAll("\"s16R_2nd\":0", "\"s16R_2nd\":120").replaceAll("\"s16C\":0", "\"s16C\":7"));
        assertWithMessage("as bright as the stock at each level").that(tops()).isEqualTo(new int[] {8, 7});
        for (String laser : new String[] {"s16C", "s16R_2nd", "s16G_2nd", "s16B_2nd", "s16C_2nd"}) {
            LaserTables.write(dir, name("1200", F7), good.replace(level3, level3.replace("\"" + laser + "\":0", "\"" + laser + "\":1")));
            assertWithMessage(laser).that(tops()).isEqualTo(new int[] {8, 2});
        }
        LaserTables.write(dir, name("1200", F7), good.replaceAll(",\"s16C\":0,\"s16R_2nd\":0,\"s16G_2nd\":0,\"s16B_2nd\":0,\"s16C_2nd\":0", ""));
        assertWithMessage("no other laser").that(tops()).isEqualTo(new int[] {8, 7});
    }

    @Test
    void aFirstLevelAboveTheStockLightLeavesNothing() {
        LaserTables.unit(dir, 8, 7);
        int[][] t = table(7);
        t[1] = currents(900);
        LaserTables.write(dir, name("0", F7), file(t));
        assertThat(tops()).isEqualTo(new int[] {8, 0});
    }

    /** The RS30 Flagships name a stop by its share of the light. */
    @Test
    void aStopMayBeNamedByItsPerMille() throws IOException {
        LaserTables.unit(dir, 8, 7);
        for (String zoom : LaserTables.ZOOMS) {
            for (int iris : new int[] {F5_5, F7}) Files.move(dir.resolve(name(zoom, iris)), dir.resolve(LaserTables.perMille(zoom, iris)));
        }
        assertThat(tops()).isEqualTo(new int[] {8, 7});
        Files.delete(dir.resolve(LaserTables.perMille("1500", F7)));
        assertThat(tops()).isNull();
    }

    @Test
    void anIncompleteCopyIsNone() throws IOException {
        assertThat(UnitLaserTables.read(null)).isNull();
        assertThat(UnitLaserTables.read(dir.resolve("none").toFile())).isNull();
        for (String gone : new String[] {UnitLaserTables.DONE, UnitLaserTables.APERTURE, name("0", F5_5), name("1200", F7), name("1500", F5_5)}) {
            LaserTables.unit(dir, 8, 7);
            Files.delete(dir.resolve(gone));
            assertWithMessage(gone).that(tops()).isNull();
        }
    }

    @Test
    void anApertureThatDoesNotNameTheStopsIsNone() {
        LaserTables.unit(dir, 8, 7);
        for (String ini : new String[] {"", "aperturePerMillCurve = {1000, 800, 600, 400, 200};\n",
                "aperturePerMillCurve = {1000, 300};\napertureOnZoomRatio_1 = 0;\napertureStepIris1CurveZoomSeg_1 = {34, 4};\napertureStepIris2CurveZoomSeg_1 = {0, 39};\n"}) {
            LaserTables.write(dir, UnitLaserTables.APERTURE, ini);
            assertWithMessage(ini).that(tops()).isNull();
        }
    }

    /** An update of the vendor may replace a current of these tables. One for its other lens does not matter. */
    @Test
    void aCurrentOfAnUpdateForThisLensIsNoTableOfTheUnit() {
        LaserTables.unit(dir, 8, 7);
        LaserTables.write(dir, UnitLaserTables.OTA, "[{\"key\": \"EN_LENS_FIVE_SEG+EN_LUMENS_MOVIE\"}]");
        assertThat(tops()).isEqualTo(new int[] {8, 7});
        LaserTables.write(dir, UnitLaserTables.OTA, "[{\"key\": \"EN_LENS_THREE_SEG+EN_LUMENS_MOVIE\"}]");
        assertThat(tops()).isNull();
    }

    /** The three zoom segments with these iris steps for each stop of {@code perMille}. */
    private void aperture(String perMille, String iris1, String iris2) {
        StringBuilder b = new StringBuilder("aperturePerMillCurve = {" + perMille + "};\n");
        for (int i = 0; i < LaserTables.ZOOMS.length; i++) {
            b.append("apertureOnZoomRatio_" + (i + 1) + " = " + Integer.parseInt(LaserTables.ZOOMS[i]) / 1000.0 + ";\n");
            b.append("apertureStepIris1CurveZoomSeg_" + (i + 1) + " = {" + iris1 + "};\napertureStepIris2CurveZoomSeg_" + (i + 1) + " = {" + iris2 + "};\n");
        }
        LaserTables.write(dir, UnitLaserTables.APERTURE, b.toString());
    }

    @Test
    void theStopsStandAnywhereInTheCurve() {
        LaserTables.unit(dir, 8, 7);
        aperture("400, 200, 1000", "3, 0, 30", "21, 31, 0");
        assertThat(tops()).isEqualTo(new int[] {8, 7});
    }

    /** The curves of a unit end before the narrow stops: its files have the other name. */
    @Test
    void aStopWithoutStepsOfTheIrisHasItsPerMilleName() throws IOException {
        LaserTables.unit(dir, 8, 7);
        for (String zoom : LaserTables.ZOOMS) {
            for (int iris : new int[] {F5_5, F7}) Files.move(dir.resolve(name(zoom, iris)), dir.resolve(LaserTables.perMille(zoom, iris)));
        }
        aperture("1000, 800, 600, 400, 200", "30, 12, 7", "0, 5, 9, 21, 31");
        assertThat(tops()).isEqualTo(new int[] {8, 7});
        aperture("1000, 800, 600, 400, 200", "30, 12, 7, 3, 0", "0, 5, 9");
        assertThat(tops()).isEqualTo(new int[] {8, 7});
    }

    private int[] topsWith(String everyFile) {
        LaserTables.unit(dir, 8, 7);
        for (String zoom : LaserTables.ZOOMS) for (int iris : new int[] {F5_5, F7}) LaserTables.write(dir, name(zoom, iris), everyFile);
        return tops();
    }

    /** One table more that nobody can read, the same in every file, so no file gives the other away. What it says of the light is not known. */
    @Test
    void anUnknownTableBesideTheGoodOnesIsNotPassedOver() {
        String good = file(table(7));
        assertThat(topsWith(good)).isEqualTo(new int[] {7, 7});
        assertThat(topsWith(good + " ".repeat((1 << 20) - good.length()))).isEqualTo(new int[] {7, 7});
        Map<String, String> bad = new TreeMap<>();
        // from the inside: a kind of white, a mode of the light, a page, a lens
        for (int braces = 5; braces >= 2; braces--) {
            int at = good.length() - braces;
            for (String more : new String[] {"5", "[]", "\"text\""}) bad.put(braces + " " + more, good.substring(0, at) + ",\"31\":" + more + good.substring(at));
        }
        bad.put("a mode without a table", good.substring(0, good.length() - 4) + ",\"31\":{}" + good.substring(good.length() - 4));
        bad.put("no red", good.replace("\"s16R\":120,", "\"s16R\":0,"));
        bad.put("no green", good.replace("\"s16G\":121,", "\"s16G\":0,"));
        bad.put("no blue", good.replace("\"s16B\":122,", "\"s16B\":0,"));
        bad.put("no map at all", "[1]");
        bad.put("an empty map", "{\"electricTablesMap\":{}}");
        bad.forEach((what, text) -> {
            assertWithMessage(what).that(text).isNotEqualTo(good);
            assertWithMessage(what).that(topsWith(text)).isNull();
        });
    }

    @Test
    void aTableOfAnotherShapeIsNone() {
        String good = file(table(7));
        Map<String, String> bad = new TreeMap<>();
        bad.put("ten entries", file(java.util.Arrays.copyOf(table(7), 10)));
        int[][] twelve = java.util.Arrays.copyOf(table(7), 12);
        twelve[11] = currents(300);
        bad.put("twelve entries", file(twelve));
        bad.put("no current", good.replaceFirst("\"s16G\":121", "\"s16G\":0"));
        bad.put("a current as a text", good.replaceFirst("\"s16B\":122", "\"s16B\":\"122\""));
        bad.put("a cyan laser with a text", good.replaceAll("\"s16C\":0", "\"s16C\":\"7\""));
        bad.put("a current that nobody knows", good.replaceAll("\"s16C\":0", "\"s16Y\":0"));
        bad.put("another map", good.replace("electricTablesMap", "otherMap"));
        bad.put("no JSON", good.substring(0, good.length() / 2));
        bad.put("other modes than the rest", good.replace("\"16\":", "\"17\":"));
        bad.put("a megabyte", good + " ".repeat(1 << 20));
        bad.forEach((what, text) -> {
            LaserTables.unit(dir, 8, 7);
            assertWithMessage(what).that(text).isNotEqualTo(good);
            LaserTables.write(dir, name("1200", F7), text);
            assertWithMessage(what).that(tops()).isNull();
        });
    }
}
