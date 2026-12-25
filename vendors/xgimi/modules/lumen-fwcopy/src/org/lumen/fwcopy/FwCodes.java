// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// Made of the files model.toml by ./gradlew :image-plan:modelTables -PmodelTablesWrite=true. Do not edit it.
package org.lumen.fwcopy;

/** Which {@link FwModel} each model code has, layout in the table [installer] of its model. */
final class FwCodes {
    private FwCodes() {}

    /** Its family, null for a model that Lumen OS is not installed on. */
    static String family(String xgimiModel) {
        switch (xgimiModel == null ? "" : xgimiModel) {
            case "G0063": return "rs20";
            case "G0067": return "rs20";
            case "G0070": return "rs20";
            case "G0077": return "rs20";
            case "G0078": return "rs20";
            case "G0079": return "rs20";
            case "G0082": return "z9x";
            case "G0086": return "rs20";
            case "G0087": return "rs20";
            case "G0088": return "rs20";
            case "G0089": return "rs20";
            case "G0100": return "x50";
            case "G0111": return "x50";
            case "G0114": return "rs30";
            case "G0115": return "rs30";
            case "G0118": return "hb";
            case "G0124": return "rs30";
            case "G0125": return "rs30";
            case "G0130": return "hb";
            case "G0148": return "hb";
            case "G0155": return "rs30";
            case "G0168": return "rs30";
            case "G0169": return "rs30";
            case "G0170": return "rs30";
            case "G0171": return "rs30";
            case "H0061": return "x50";
            case "H0062": return "x50";
            case "H0063": return "x50";
            default: return null;
        }
    }
}
