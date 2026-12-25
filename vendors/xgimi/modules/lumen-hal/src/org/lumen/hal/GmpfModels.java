// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// Made of the files model.toml by ./gradlew :image-plan:modelTables -PmodelTablesWrite=true. Do not edit it.
package org.lumen.hal;

import java.util.Arrays;
import java.util.List;

/** The rows of {@link GmpfModel}. */
final class GmpfModels {
    private GmpfModels() {}

    static List<GmpfModel> rows() {
        return Arrays.asList(
                new GmpfModel("g0100", "G0100", GmpfHash.X50_RULE, "hd_server2"),
                new GmpfModel("g0104", "G0104", GmpfHash.MIRA_RULE, ""),
                new GmpfModel("g0109", "G0109", GmpfHash.MIRA_RULE, ""),
                new GmpfModel("g0110", "G0110", GmpfHash.MIRA_RULE, ""),
                new GmpfModel("g0111", "G0111", GmpfHash.X50_RULE, "hd_server2"),
                new GmpfModel("g0114", "G0114", GmpfHash.RS30_OLD_RULE, ""),
                new GmpfModel("g0115", "G0115", GmpfHash.RS30_OLD_RULE, ""),
                new GmpfModel("g0124", "G0124", GmpfHash.RS30_OLD_RULE, ""),
                new GmpfModel("g0125", "G0125", GmpfHash.RS30_OLD_RULE, ""),
                new GmpfModel("g0153", "G0153", GmpfHash.RS30_RULE, ""),
                new GmpfModel("g0155", "G0155", GmpfHash.RS30_RULE, ""),
                new GmpfModel("g0168", "G0168", GmpfHash.RS30_ULTRA_RULE, ""),
                new GmpfModel("g0169", "G0169", GmpfHash.RS30_RULE, ""),
                new GmpfModel("g0170", "G0170", GmpfHash.RS30_ULTRA_RULE, ""),
                new GmpfModel("g0171", "G0171", GmpfHash.RS30_RULE, ""),
                new GmpfModel("h0061", "H0061", GmpfHash.TITAN_RULE, "hd_server2"),
                new GmpfModel("h0062", "H0062", GmpfHash.TITAN_RULE, "hd_server2"),
                new GmpfModel("h0063", "H0063", GmpfHash.TITAN_RULE, "hd_server2")
        );
    }
}
