// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.picture;

import org.lumen.menu.FeatureId;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;

/**
 * The picture modes, user mode bases and colour temperatures of the model: data, never code. Each stock settings tree has
 * its own list with its own vendor values (value 1 is Standard on one tree and Movie on another), and the vendor keeps
 * what it is sent in the user's stock settings, so the menu offers, sends and names only the values of the model's own
 * tree.
 *
 * <p>The file hal/picture_modes.tsv of the model, or of its line, is the asset {@link #ASSET} of the projector app, one row
 * per option in the order of the stock tree:
 *
 * <pre>feature TAB token TAB vendor value TAB stock node      # '#' starts a comment line</pre>
 *
 * feature is one of {@link #FEATURES}, token an option of the model's menu profile, and the vendor value the one that the
 * stock node sends. Plain Java, immutable.
 */
public final class PictureModes {
    public static final String ASSET = "lumen_hal/picture_modes.tsv";
    /** The features a table may give. */
    private static final List<FeatureId> FEATURES = Collections.unmodifiableList(Arrays.asList(
            FeatureId.PICTURE_MODE, FeatureId.PICTURE_CUSTOM_BASE, FeatureId.PICTURE_COLOR_TEMP));

    private static volatile PictureModes sModel = parse("");

    private final Map<FeatureId, Map<String, Integer>> rows;

    private PictureModes(Map<FeatureId, Map<String, Integer>> rows) { this.rows = rows; }

    /** The table of this model; without rows until the app's start has given it. */
    public static PictureModes model() { return sModel; }

    /**
     * The app's start: {@code asset} opens {@link #ASSET}, the model's table from now on. Without it no picture mode could be
     * named or chosen, so a missing or broken one throws and never passes in silence.
     */
    public static void load(Callable<InputStream> asset) {
        try (InputStream in = asset.call()) {
            sModel = parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new IllegalStateException(ASSET + " cannot be read: no picture mode can be named or chosen", e);
        }
    }

    /**
     * Reads a table. IllegalArgumentException for a row that is not three or four columns, a feature outside
     * {@link #FEATURES}, a token that is no lower case word, a value that is no number from 0, and a token or a value twice
     * in one feature.
     */
    public static PictureModes parse(String text) {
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
        return new PictureModes(out);
    }

    /** The options of {@code feature} in the stock order; empty for a feature this model's table has no rows of. */
    public List<String> tokens(FeatureId feature) { return new ArrayList<>(of(feature).keySet()); }

    /** The vendor values of {@code feature}: all that may be sent for it on this model. */
    public int[] wires(FeatureId feature) { return of(feature).values().stream().mapToInt(Integer::intValue).toArray(); }

    /** The vendor value of an option, null for a token that this model does not have. */
    public Integer wire(FeatureId feature, String token) { return token == null ? null : of(feature).get(token); }

    /** The option of a vendor value, null for a value that this model's tree does not name, and for none read. */
    public String token(FeatureId feature, Integer wire) {
        if (wire == null) return null;
        for (Map.Entry<String, Integer> e : of(feature).entrySet()) if (e.getValue().equals(wire)) return e.getKey();
        return null;
    }

    /** The picture mode of a vendor id ({@code PictureNow.of} asks here), null when the list has no such mode. */
    public String mode(int id) { return token(FeatureId.PICTURE_MODE, id); }

    private Map<String, Integer> of(FeatureId feature) {
        Map<String, Integer> m = rows.get(feature);
        return m == null ? Collections.emptyMap() : m;
    }
}
