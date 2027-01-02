// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// Made of the files model.toml by ./gradlew :image-plan:modelTables -PmodelTablesWrite=true. Do not edit it.
package org.lumen.xgimi.phone;

/** What the stock phone remote (com.xgimi.vcontrol) of one XGIMI model told the phone. */
public final class VcontrolModels {
    /** Stock Build.DEVICE, sent as "device". */
    public final String device;
    /** Stock vcontrol versionCode, sent as "versioncode" in the connect reply. */
    public final int versionCode;
    public final String versionName;
    /** The model has autofocus (its menu profile has focus.af_now). */
    public final boolean autofocus;

    VcontrolModels(String device, int versionCode, String versionName, boolean autofocus) {
        this.device = device;
        this.versionCode = versionCode;
        this.versionName = versionName;
        this.autofocus = autofocus;
    }

    /** The row of an XGIMI model code; null when its stock has no phone remote or Lumen does not know it. */
    public static VcontrolModels of(String xgimiModel) {
        switch (xgimiModel == null ? "" : xgimiModel.trim()) {
            case "G0058": return new VcontrolModels("dragon_healthy", 20500319, "v2.5.3.19", true);
            case "G0063": return new VcontrolModels("horse_popular", 20500320, "v2.5.3.20", true);
            case "G0066": return new VcontrolModels("dragon_healthy", 20500319, "v2.5.3.19", true);
            case "G0067": return new VcontrolModels("horse_popular", 20500320, "v2.5.3.20", true);
            case "G0070": return new VcontrolModels("horse_popular", 20500502, "v2.5.5.2", true);
            case "G0077": return new VcontrolModels("horse_popular", 20500320, "v2.5.3.20", true);
            case "G0078": return new VcontrolModels("horse_popular", 20500320, "v2.5.3.20", true);
            case "G0079": return new VcontrolModels("horse_popular", 20500320, "v2.5.3.20", true);
            case "G0080": return new VcontrolModels("dragon_healthy", 2050020, "v2.5.2.0", true);
            case "G0082": return new VcontrolModels("horse_popular", 20500320, "v2.5.3.20", true);
            case "G0086": return new VcontrolModels("horse_popular", 20500320, "v2.5.3.20", true);
            case "G0087": return new VcontrolModels("horse_popular", 20500320, "v2.5.3.20", true);
            case "G0088": return new VcontrolModels("horse_popular", 20500320, "v2.5.3.20", true);
            case "G0089": return new VcontrolModels("horse_popular", 20500320, "v2.5.3.20", true);
            case "G0100": return new VcontrolModels("horse_popular", 20500408, "v2.5.4.8", true);
            case "G0104": return new VcontrolModels("horse_popular", 20500408, "v2.5.4.8", true);
            case "G0109": return new VcontrolModels("horse_popular", 20500408, "v2.5.4.8", true);
            case "G0110": return new VcontrolModels("horse_popular", 20500408, "v2.5.4.8", true);
            case "G0111": return new VcontrolModels("horse_popular", 20500408, "v2.5.4.8", true);
            case "G0113": return new VcontrolModels("goat_elegant", 20500501, "v2.5.5.1", true);
            case "G0114": return new VcontrolModels("horse_popular", 20500408, "v2.5.4.8", true);
            case "G0115": return new VcontrolModels("horse_popular", 20500408, "v2.5.4.8", true);
            case "G0118": return new VcontrolModels("goat_elegant", 20500502, "v2.5.5.2", true);
            case "G0124": return new VcontrolModels("horse_popular", 20500408, "v2.5.4.8", true);
            case "G0125": return new VcontrolModels("horse_popular", 20500408, "v2.5.4.8", true);
            case "G0130": return new VcontrolModels("goat_elegant", 20500406, "v2.5.4.6", true);
            case "G0147": return new VcontrolModels("goat_elegant", 20500501, "v2.5.5.1", true);
            case "G0148": return new VcontrolModels("goat_elegant", 20500502, "v2.5.5.2", true);
            case "G0153": return new VcontrolModels("horse_popular", 20600007, "v2.6.0.7_db", true);
            case "G0155": return new VcontrolModels("horse_popular", 20500502, "v2.5.5.2", true);
            case "G0168": return new VcontrolModels("horse_popular", 20500502, "v2.5.5.2", true);
            case "G0169": return new VcontrolModels("horse_popular", 20500502, "v2.5.5.2", true);
            case "G0170": return new VcontrolModels("horse_popular", 20500502, "v2.5.5.2", true);
            case "G0171": return new VcontrolModels("horse_popular", 20500502, "v2.5.5.2", true);
            case "H0061": return new VcontrolModels("horse_popular", 20500408, "v2.5.4.8", true);
            case "H0062": return new VcontrolModels("horse_popular", 20500408, "v2.5.4.8", true);
            case "H0063": return new VcontrolModels("horse_popular", 20500408, "v2.5.4.8", true);
            default: return null;
        }
    }
}
