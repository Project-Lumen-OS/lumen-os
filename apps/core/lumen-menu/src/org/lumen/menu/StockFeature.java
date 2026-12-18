// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

/**
 * One value of a stock feature list (the unit's feature.xml text, {@code <feature key="K" value="V"/>} lines), read as the
 * stock settings and SystemUI read it (GmFeatureSupportUtils.getFeatureValue(key, def)): the first line that is not a
 * comment and names the key with a value; {@code def} when the text is null or has no such line. The value is returned as
 * written (no trim); the callers parse it (KeystoneStep: a float step, the auto keystone screen: the pattern words). Plain
 * Java, no Android.
 */
public final class StockFeature {
    private StockFeature() {}

    /** The value of {@code key} in {@code featureXml}, {@code def} when the text is null or has no such line. */
    public static String value(String featureXml, String key, String def) {
        if (featureXml == null) return def;
        String k = "key=\"" + key + "\"";
        for (String line : featureXml.split("\n")) {
            int i = line.indexOf(k);
            if (i < 0 || line.trim().startsWith("<!--")) continue;
            int v = line.indexOf("value=\"", i);
            if (v < 0) continue;
            int e = line.indexOf('"', v + 7);
            if (e < 0) continue;
            return line.substring(v + 7, e);
        }
        return def;
    }
}
