// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.hal;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;

/**
 * Which image may talk to the vendor of which projector, and on which stock firmware. The hashes are the answers of the firmwares that somebody has
 * read (vendors/xgimi/hal-tables/gmpf-aidl). On any other one the same numbers may be other calls, so nothing is sent.
 */
final class GmpfModelTest {
    private static final String X50 = "715affd032170b4d256c28c9bbc3c6cbaf5de492", X50_V1254 = "ecadd76e79d0cdf0ad9fd7237cba71c772d83729", X50_V1338 = "dda0c216eced6e8f14cbda50c8d2156a5de168f5",
            TITAN_V1299 = "ad74d059b11cf5c5816cff11e285f8ec3bdc9270", TITAN_V1344 = "5eae3414edfad2e275214353aac2a3de4093d9bd", RS30 = "3a8aa5e6c42eb994e5922a154ac5a0bae146628f",
            DANGBEI = "65c79e5ebae59914709428f41095202c27f40fef",
            RS30_ULTRA = "09e5998d368df12cc6f1662b8a6f3d8a54a5775b", RS30_OLD = "c7654bc598ee91a1e750fbc0bf84697acb1a3690", RS30_OLD_V1147 = "850a1b32c89dc7a084b5513b54d0883a2d1e7107",
            MIRA = "20a6fcc512dc6f26121c70204d9f90ea90988680", HB = "908de964b7da427ad21df846e629b80ffdc183ab";
    private static final Set<String> HASHES = Set.of(X50, X50_V1254, X50_V1338, TITAN_V1299, TITAN_V1344, RS30, DANGBEI, RS30_ULTRA, RS30_OLD, RS30_OLD_V1147, MIRA, HB, "");
    private static final String[] FIRMWARES = {"v1.1.42", "v1.1.47", "v1.2.5", "v1.2.27", "v1.2.54", "v1.2.64", "v1.2.99", "v1.3.1", "v1.3.38", "v1.3.44", "v6.9.26", "v6.17.12", "v6.17.18", "", null};

    /** The hash that every firmware may answer, then those of one firmware each. */
    private static final Map<String, List<String>> ANSWERS = new TreeMap<>();

    static {
        for (String m : List.of("G0100", "G0111")) ANSWERS.put(m, List.of(X50, X50_V1254 + "v1.2.54", X50_V1338 + "v1.3.38"));
        for (String m : List.of("H0061", "H0062", "H0063")) {
            ANSWERS.put(m, List.of(X50, X50_V1254 + "v1.2.54", TITAN_V1299 + "v1.2.99", X50_V1338 + "v1.3.38", TITAN_V1344 + "v1.3.44"));
        }
        for (String m : List.of("G0155", "G0169", "G0171")) ANSWERS.put(m, List.of(RS30));
        ANSWERS.put("G0153", List.of(DANGBEI));
        for (String m : List.of("G0168", "G0170")) ANSWERS.put(m, List.of(RS30_ULTRA));
        for (String m : List.of("G0114", "G0115", "G0124", "G0125")) ANSWERS.put(m, List.of(RS30_OLD, RS30_OLD_V1147 + "v1.1.47"));
        for (String m : List.of("G0104", "G0109", "G0110")) ANSWERS.put(m, List.of(MIRA));
    }

    @Test
    void aVendorIsToldSomethingOnlyOnAFirmwareThatSomebodyHasRead() {
        Set<String> models = GmpfModel.all().stream().map(m -> m.model).collect(Collectors.toSet());
        assertThat(models).isEqualTo(ANSWERS.keySet());
        ANSWERS.forEach((model, answers) -> {
            for (String firmware : FIRMWARES) {
                for (String hash : HASHES) {
                    boolean known = answers.contains(hash) || firmware != null && !firmware.isEmpty() && answers.contains(hash + firmware);
                    assertWithMessage(model + " " + firmware + " " + hash).that(GmpfModel.ruleOf(model).accepted(hash, firmware)).isEqualTo(known);
                }
            }
        });
    }

    @Test
    void aModelThatNobodyKnowsIsToldNothing() {
        for (String model : new String[] {"G0082", "G0130", "g0111", "", null}) {
            for (String firmware : FIRMWARES) for (String hash : HASHES) assertThat(GmpfModel.ruleOf(model).accepted(hash, firmware)).isFalse();
            assertThat(GmpfModel.ruleOf(model).accepted(null, null)).isFalse();
        }
        assertThat(GmpfModel.ruleOf(" G0155\n").accepted(RS30, "v1.1.42")).isTrue();
    }

    /** The image of a model that runs on another one is a foreign one, also within a family. */
    @Test
    void anImageRunsOnItsOwnModel() {
        List<String> names = new ArrayList<>();
        for (GmpfModel image : GmpfModel.all()) {
            for (GmpfModel unit : GmpfModel.all()) {
                assertThat(GmpfModel.of(image.codename, unit.model, "")).isSameInstanceAs(image == unit ? unit : null);
                assertThat(GmpfModel.of(image.codename, image.model, unit.model)).isSameInstanceAs(image == unit ? unit : null);
            }
            assertThat(GmpfModel.of(" " + image.codename, image.model + "\n", null)).isSameInstanceAs(image);
            assertThat(image.codename).isEqualTo(image.model.toLowerCase());
            names.add(image.codename);
        }
        assertThat(GmpfModel.of("", "", "")).isNull();
        assertThat(GmpfModel.of(null, null, null)).isNull();
        assertThat(names).containsNoDuplicates();
    }

    /** The X50s and the TITANs look for a person in a process of their own, and the eye protection waits until that one runs. */
    @Test
    void whichModelsHaveADetectorOfTheirOwn() {
        List<String> own = List.of("G0100", "G0111", "H0061", "H0062", "H0063");
        for (GmpfModel m : GmpfModel.all()) assertWithMessage(m.model).that(m.detector).isEqualTo(own.contains(m.model) ? "hd_server2" : "");
    }

    @Test
    void theNameOfAnImageSaysItsFamily() {
        for (GmpfModel m : GmpfModel.all()) assertThat(GmpfModel.isFamilyImage(" " + m.codename + "\n")).isTrue();
        for (String other : new String[] {"horse_popular", "g0082", "G0111", "", null}) assertThat(GmpfModel.isFamilyImage(other)).isFalse();
    }
}
