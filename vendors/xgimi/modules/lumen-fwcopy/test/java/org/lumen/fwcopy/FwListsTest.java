// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.fwcopy;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.lumen.models.Model;
import org.lumen.models.Models;

/** The lists that an image carries for update_engine and for the updater are those of the model, wherever they are written down. */
final class FwListsTest {
    private static final Path TREE = Path.of(System.getProperty("lumen.root"));

    /** KEY=VALUE rows; a line that adds one to those of the stock begins with a plus. A key that stands twice has both values, which no list is. */
    private static Properties properties(String text) {
        Properties p = new Properties();
        for (String line : text.split("\n")) {
            String[] kv = line.strip().replaceFirst("^\\+", "").split("=", 2);
            if (kv.length == 2 && !line.startsWith("#")) p.merge(kv[0], kv[1].strip(), (one, two) -> one + " and " + two);
        }
        return p;
    }

    @ParameterizedTest
    @CsvSource({"G0082, release/ota/image/ota_props.txt", "G0130, vendors/xgimi/lines/hb/image/hb_ota_props.txt", "G0111, vendors/xgimi/lines/x50/image/x50_prop.txt"})
    void theImageSaysTheListOfItsModel(String model, String file) throws IOException {
        Properties p = properties(Files.readString(TREE.resolve(file)));
        assertThat(FwSet.checkUpdateList(model, p.getProperty("ro.product.ab_ota_partitions"))).isNull();
        assertThat(FwSet.checkLastList(model, p.getProperty("ro.lumen.ota.last_copy"))).isNull();
    }

    /** What an update of a model copies from the running half. */
    @Test
    void theUpdateOfEveryModelSaysItToo() {
        int asked = 0;
        for (Model model : Models.Companion.of(TREE).getAll()) {
            Map<String, String> ota = model.table(Model.OTA);
            if (!ota.containsKey("ab_ota_partitions")) continue;
            for (String code : model.getCodes()) {
                assertWithMessage(code).that(FwSet.checkUpdateList(code, ota.get("ab_ota_partitions").replaceAll("[ ,]+", ","))).isNull();
                assertWithMessage(code).that(FwSet.checkLastList(code, ota.getOrDefault("last_copy", ""))).isNull();
            }
            asked++;
        }
        assertThat(asked).isAtLeast(25);
    }

    /** What an image is held to before it is released. */
    @Test
    void theChecksOfTheImagesSayItToo() throws IOException {
        assertThat(rows("vendors/xgimi/lines/hb/image/verify.tsv")).contains("ro.product.ab_ota_partitions=" + FwSet.updateList(FwModel.HB));
        assertThat(rows("vendors/xgimi/lines/x50/image/verify.tsv")).contains("ro.product.ab_ota_partitions=" + FwSet.updateList(FwModel.X50));
        // The Z9X says it among the words of its image.
        assertThat(Models.Companion.of(TREE).get("g0082").image("word.AB_OTA")).isEqualTo(FwSet.updateList(FwModel.Z9X));
    }

    /** The cells of a table. */
    private static List<String> rows(String table) throws IOException {
        List<String> cells = new ArrayList<>();
        for (String line : Files.readAllLines(TREE.resolve(table))) if (!line.startsWith("#")) cells.addAll(List.of(line.split("\t")));
        return cells;
    }
}
