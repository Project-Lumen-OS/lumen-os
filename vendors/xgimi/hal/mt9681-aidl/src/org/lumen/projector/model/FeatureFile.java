// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.model;

import org.lumen.about.XgimiFacts;
import org.lumen.menu.StockFeature;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

/**
 * The stock's own list of what a model can do, feature/feature.xml in its config folder. The stock reads it while it runs, and it differs by firmware under one
 * image, so what depends on it is asked here and is no fact of a table. Plain Java, no vendor call.
 */
public final class FeatureFile {
    private FeatureFile() {}

    /** Its text for {@code model}, null when that is no model code or the file cannot be read. */
    public static String of(String model) {
        if (model == null || !model.matches("[A-Z][0-9]{4}")) return null;
        try {
            return new String(Files.readAllBytes(Paths.get(XgimiFacts.CONFIG_ROOT + model + "/feature/feature.xml")), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }

    /** Whether the switch {@code key} is on in the text {@code xml}: only the exact word "true" (stock Feature.isTrue), no text or no such key is off. */
    public static boolean on(String xml, String key) { return "true".equals(StockFeature.value(xml, key, null)); }
}
