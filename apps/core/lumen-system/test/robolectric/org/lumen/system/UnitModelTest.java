// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.system;

import static com.google.common.truth.Truth.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.shadows.ShadowSystemProperties;

@RunWith(RobolectricTestRunner.class)
public final class UnitModelTest {
    private static String of(Map<String, String> props) { return UnitModel.code(p -> props.getOrDefault(p, "")); }

    /** A new maker is a line in its vendor.conf and one in the class. */
    @Test public void everyMakerIsAsked() throws IOException {
        List<String> props = new ArrayList<>();
        try (Stream<Path> makers = Files.list(Path.of(System.getProperty("lumen.root"), "vendors"))) {
            for (Path conf : makers.map(m -> m.resolve("vendor.conf")).filter(Files::isRegularFile).sorted().toList()) {
                Files.readAllLines(conf).stream().filter(l -> l.startsWith("model_prop=")).forEach(l -> props.add(l.substring("model_prop=".length()).trim()));
            }
        }
        assertThat(props).isNotEmpty();
        assertThat(UnitModel.PROPS).asList().containsExactlyElementsIn(props);
    }

    @Test public void theCodeAsTheBootLoaderSaysIt() {
        assertThat(of(Map.of("ro.boot.xgimi.modelname", "G0111"))).isEqualTo("G0111");
        assertThat(of(Map.of("ro.boot.jmgo.device", " KD11CN "))).isEqualTo("KD11CN");
        assertThat(of(Map.of("ro.boot.jmgo.device", " ", "ro.boot.xgimi.modelname", "G0082"))).isEqualTo("G0082");
        assertThat(of(Map.of())).isEmpty();
        assertThat(UnitModel.code(p -> null)).isEmpty();
        ShadowSystemProperties.override("ro.boot.xgimi.modelname", "G0171");
        assertThat(UnitModel.code()).isEqualTo("G0171");
    }
}
