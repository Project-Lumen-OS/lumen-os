// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.menu.FeatureId;

import java.util.AbstractMap;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The picture tables of the unit's model: model data, never code. Each stock settings tree has its own picture modes,
 * user mode bases and colour temperatures with its own vendor values (value 1 is "standard" on one tree and "movie" on
 * another), and the vendor keeps what it is sent in the user's stock settings, so the menu offers and sends only the
 * values of the model's own tree.
 *
 * The model's file devices/<code>/hal/picture_modes.tsv reaches the app as the asset ASSET (the line recipe's
 * {device}/hal/picture_modes.tsv); one row per option, in the stock tree's order:
 *
 *   feature<TAB>token<TAB>vendor value<TAB>stock node      # '#' starts a comment line
 *
 * feature is one of FEATURES (picture.mode, picture.custom_base, picture.color_temp), token an option of the model's
 * menu profile, the vendor value the one the stock node sends (newsettings node data: the "other" field of a picture
 * mode, the "map" keys of a base or colour list). A model without the file shows none of these options. Plain Java,
 * host tested by test/menu/run.sh (PictureTablesTest); the app passes the asset text to load() at start.
 */
public final class PictureTables {
    private PictureTables() {}

    /** The asset of the model's tables. */
    public static final String ASSET = "lumen_hal/picture_modes.tsv";
    /** The features a table gives, in the order the file lists them. */
    static final List<FeatureId> FEATURES = Collections.unmodifiableList(Arrays.asList(
            FeatureId.PICTURE_MODE, FeatureId.PICTURE_CUSTOM_BASE, FeatureId.PICTURE_COLOR_TEMP));

    private static volatile Map<FeatureId, Map<String, Integer>> rows = Collections.emptyMap();

    /** The rows of FEATURE as read last (token to vendor value, file order); empty before load() or without rows. */
    static Map<String, Integer> rows(FeatureId feature) {
        Map<String, Integer> m = rows.get(feature);
        return m == null ? Collections.<String, Integer>emptyMap() : m;
    }

    /** The rows of FEATURE as a live view: every read sees the rows of the last load() (the menu's option tables). */
    static Map<String, Integer> view(FeatureId feature) {
        return new AbstractMap<String, Integer>() {
            @Override public Set<Map.Entry<String, Integer>> entrySet() { return rows(feature).entrySet(); }
        };
    }

    /**
     * Reads the model's tables and puts them in place. A row that is not three or four columns, a feature outside
     * FEATURES, a token that is not a lower case word, a value that is not a number from 0, a token or a value twice in
     * one feature: IllegalArgumentException, and the tables read before stay.
     */
    public static void load(String text) {
        Map<FeatureId, Map<String, Integer>> out = new LinkedHashMap<>();
        for (FeatureId f : FEATURES) out.put(f, new LinkedHashMap<>());
        String[] lines = text.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            if (line.trim().isEmpty() || line.startsWith("#")) continue;
            String at = ASSET + ":" + (i + 1) + ": ";
            String[] w = line.split("\t", -1);
            if (w.length < 3 || w.length > 4) throw new IllegalArgumentException(at + "not feature, token, value [, node]");
            Map<String, Integer> m = null;
            for (FeatureId f : FEATURES) if (f.id.equals(w[0])) m = out.get(f);
            if (m == null) throw new IllegalArgumentException(at + "no picture table " + w[0]);
            if (!w[1].matches("[a-z][a-z0-9_]*")) throw new IllegalArgumentException(at + "token " + w[1]);
            if (!w[2].matches("[0-9]{1,4}")) throw new IllegalArgumentException(at + "value " + w[2]);
            Integer v = Integer.valueOf(w[2]);
            if (m.containsValue(v)) throw new IllegalArgumentException(at + "value " + v + " twice in " + w[0]);
            if (m.put(w[1], v) != null) throw new IllegalArgumentException(at + "token " + w[1] + " twice in " + w[0]);
        }
        for (FeatureId f : FEATURES) out.put(f, Collections.unmodifiableMap(out.get(f)));
        rows = Collections.unmodifiableMap(out);
    }
}
