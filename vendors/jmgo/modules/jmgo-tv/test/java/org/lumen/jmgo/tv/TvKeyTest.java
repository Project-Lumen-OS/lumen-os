// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.jmgo.tv;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

/** The allow list and the numbers of the calls are the data tables of vendors/jmgo/hal-tables/tvapi, row for row. */
class TvKeyTest {
    private static List<String[]> rows(String table) throws IOException {
        List<String[]> out = new ArrayList<>();
        for (String line : Files.readAllLines(Paths.get(System.getProperty(table)), StandardCharsets.UTF_8)) {
            if (!line.isBlank() && !line.startsWith("#")) out.add(line.split("\t"));
        }
        return out;
    }

    @Test
    void everyKeyIsARowOfItsTableWithItsValues() throws IOException {
        List<String> table = new ArrayList<>(), keys = new ArrayList<>();
        for (String[] r : rows("tv.keys")) table.add(r[0] + " " + r[1]);
        for (TvKey k : TvKey.values()) keys.add(k.key + " " + k.text);
        assertThat(keys).containsExactlyElementsIn(table).inOrder();
    }

    @Test
    void everyCallIsARowOfItsTable() throws IOException {
        List<String> table = new ArrayList<>(), calls = new ArrayList<>();
        for (String[] r : rows("tv.transactions")) table.add(String.join(" ", r));
        for (TvWire w : TvWire.values()) calls.add(w.part + " " + w.method + " " + w.code);
        assertThat(calls).containsExactlyElementsIn(table).inOrder();
        assertThat(TvWire.SET.descriptor()).isEqualTo("vendor.mediatek.api.mtktvapi.IMtkTvApiConfig");
    }

    @Test
    void theValuesOfATextAreEachOfThem() {
        assertThat(TvKey.GAMUT.values).containsExactly(1, 3, 6, 7).inOrder();
        assertThat(TvKey.GAMMA.values).containsExactly(1, 2, 3).inOrder();
        assertThat(TvKey.SHARPNESS.values).hasSize(21);
        assertThat(TvKey.DOLBY_SIZE.values).containsAtLeast(60, 70, 300).inOrder();
        assertThat(TvKey.DOLBY_SIZE.values).hasSize(25);
    }

    @Test
    void whatIsNotOnTheListIsNotSent() {
        TvConfig.require(TvKey.SHARPNESS, 20);
        assertThat(assertThrows(IllegalArgumentException.class, () -> TvConfig.require(TvKey.SHARPNESS, 21))).hasMessageThat().isEqualTo("SHARPNESS 21 is none of 0..20");
    }

    /** The two bright modes of the stock (4 and 11) come with more current for the lasers and another fan. */
    @Test
    void noBrightModeCanBeSent() {
        for (int bright : new int[] {4, 11}) {
            assertThat(TvKey.PICTURE_MODE.values).doesNotContain(bright);
            assertThat(TvKey.RESET.values).doesNotContain(bright);
        }
    }

    /** What the factory measured, and what a source is told about the projector. */
    @Test
    void noWhiteBalanceAndNoEdidIsOnTheList() {
        for (TvKey k : TvKey.values()) {
            assertWithMessage("%s", k).that(k.key).doesNotContainMatch("gain_[rgb]$|offset|rgb_gain|wb_cor|edid|factory");
        }
    }

    @Test
    void everyPictureModeOfTheMenuCanBeSent() throws IOException {
        for (String[] r : rows("tv.modes")) {
            TvKey key = r[0].equals("picture.mode") ? TvKey.PICTURE_MODE : TvKey.COLOR_TEMP;
            assertWithMessage(String.join(" ", r)).that(key.values).contains(Integer.valueOf(r[2]));
        }
    }
}
