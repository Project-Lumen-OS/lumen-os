// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.fwcopy;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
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
    private static final Path TREE = Path.of(System.getProperty("lumen.gsi"));

    private static String python(String... command) throws Exception {
        List<String> all = new ArrayList<>(List.of("python3", "-B"));
        all.addAll(List.of(command));
        Process p = new ProcessBuilder(all).directory(TREE.toFile()).redirectErrorStream(true).start();
        String said = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertWithMessage(said).that(p.waitFor()).isEqualTo(0);
        return said;
    }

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

    /** What the program that makes an update takes for each model. */
    @ParameterizedTest
    @CsvSource({"G0130, g0130", "G0111, g0111", "G0100, g0100", "H0061, h0061", "H0062, h0062", "H0063, h0063"})
    void theUpdateOfAModelSaysItToo(String model, String device) {
        Map<String, String> ota = Models.Companion.of(TREE).get(device).table(Model.OTA);
        assertThat(FwSet.checkUpdateList(model, ota.get("ab_ota_partitions").replaceAll("[ ,]+", ","))).isNull();
        assertThat(FwSet.checkLastList(model, ota.getOrDefault("last_copy", ""))).isNull();
    }

    /** What an image is held to before it is released. */
    @Test
    void theChecksOfTheImagesSayItToo() throws IOException {
        assertThat(rows("vendors/xgimi/lines/hb/image/verify.tsv")).contains("ro.product.ab_ota_partitions=" + FwSet.updateList(FwModel.HB));
        assertThat(rows("vendors/xgimi/lines/x50/image/verify.tsv")).contains("ro.product.ab_ota_partitions=" + FwSet.updateList(FwModel.X50));
        assertThat(rows("image-plan/layer/models.tsv")).contains(FwSet.updateList(FwModel.Z9X));
    }

    /** The cells of a table. */
    private static List<String> rows(String table) throws IOException {
        List<String> cells = new ArrayList<>();
        for (String line : Files.readAllLines(TREE.resolve(table))) if (!line.startsWith("#")) cells.addAll(List.of(line.split("\t")));
        return cells;
    }

    /** The tools for an update are in Python and read the rows of this module for themselves. */
    @Test
    void theToolsReadTheSameRows() throws Exception {
        String said = python("-c", "import sys; sys.path.insert(0, 'release/ota'); import fwset\n"
                + "for f in fwset.load()[0]: print(f, ','.join(fwset.update_list(f)), ','.join(fwset.last_list(f)), sep='\\t')\n"
                + "print(','.join(fwset.load()[1]), ','.join(fwset.load()[2]), sep='\\t')");
        List<String> rows = new ArrayList<>();
        for (FwModel m : FwModel.ALL) rows.add(m.family + "\t" + FwSet.updateList(m) + "\t" + FwSet.lastList(m));
        rows.add(String.join(",", FwSet.NEVER) + "," + String.join(",", FwSet.POST_ONLY) + "\t" + String.join(",", FwSet.DYNAMIC));
        assertThat(said.lines().toList()).containsExactlyElementsIn(rows).inOrder();
    }
}
