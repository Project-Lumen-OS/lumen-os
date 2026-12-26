// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.model;

import org.lumen.menu.FeatureId;
import org.lumen.projector.panel.MenuTokens;
import org.lumen.projector.picture.PicturePageSequences;

import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The light source of a model as its own stock has it: data of the model (hal/stock_rows.tsv, {@link ModelMenu}), under these keys:
 *
 * <ul>
 * <li>light: which of the light level, the Boost step, the iris, the dynamic black and its level tuning the stock shows
 * <li>picture.iris: the iris options, in the order of the stock tree
 * <li>iris_f2_modes: the picture modes (vendor ids) in which the vendor takes no iris but f/2.0
 * <li>lumens_mode.N: the picture modes (vendor ids) for which the vendor takes its laser table N. A model with these rows offers "Allow
 *     lowering brightness at F5.5 and F7" where the tables of the unit can be read (UnitLaserTables)
 * </ul>
 *
 * A model without the row light has no light row at all: the adapter does not offer, read or send them, and Gmpf refuses the calls.
 * Nothing is guessed for a model whose stock nobody has read. The rules that the stock settings app applies on every model are IrisRule
 * and PicturePageSequences.irisRefusal.
 */
public final class StockLight {
    private static final List<FeatureId> KNOWN = Arrays.asList(FeatureId.LAMP, FeatureId.BOOST, FeatureId.PICTURE_IRIS,
            FeatureId.PICTURE_DYNAMIC_BLACK, FeatureId.PICTURE_BLACK_TUNING);

    private final List<FeatureId> rows;
    /** The stock has the Boost step: it reads DisplayManager 152 before the light level and switches by 151. */
    public final boolean boost;
    private final List<String> iris;
    private final Set<Integer> irisF2Modes;
    /** Picture mode to lumens mode. */
    private final Map<Integer, Integer> lumensModes = new LinkedHashMap<>();

    private StockLight(ModelMenu.Facts facts) {
        this.rows = facts.features("light");
        if (!KNOWN.containsAll(rows)) throw facts.wrong("light " + rows);
        this.boost = has(FeatureId.BOOST);
        if (boost && !has(FeatureId.LAMP)) throw facts.wrong("Boost without the light level");
        if (has(FeatureId.PICTURE_BLACK_TUNING) && !has(FeatureId.PICTURE_DYNAMIC_BLACK)) throw facts.wrong("black level tuning without the dynamic black");
        this.iris = facts.words("picture.iris", Arrays.asList(MenuTokens.IRIS_TOKENS));
        if (has(FeatureId.PICTURE_IRIS) == iris.isEmpty()) throw facts.wrong("iris options without the iris row or the other way round");
        this.irisF2Modes = new HashSet<>(facts.numbers("iris_f2_modes"));
        for (int lumens : facts.numbered("lumens_mode.")) {
            for (int picture : facts.numbers("lumens_mode." + lumens)) {
                if (lumensModes.put(picture, lumens) != null) throw facts.wrong("picture mode " + picture + " in two lumens modes");
            }
        }
        if (!lumensModes.isEmpty() && !narrowIris()) throw facts.wrong("lumens modes without the stops f/5.5 and f/7");
    }

    public static StockLight of(ModelMenu.Facts facts) {
        StockLight l = new StockLight(facts);
        return l.rows.isEmpty() ? null : l;
    }

    /** The light rows of the model ro.boot.xgimi.modelname names, null for a model without them and for any other code. */
    public static StockLight of(String bootModel) {
        ModelMenu m = ModelMenu.known(bootModel);
        return m == null ? null : m.light;
    }

    /** Whether this model's stock shows {@code row}. */
    public static boolean has(String bootModel, FeatureId row) {
        StockLight l = of(bootModel);
        return l != null && l.has(row);
    }

    /** Whether this model's stock has the Boost step; false for a model without light rows. */
    public static boolean boost(String bootModel) {
        StockLight l = of(bootModel);
        return l != null && l.boost;
    }

    /** The rows this model's stock shows, in its tree order. */
    public List<FeatureId> rows() { return rows; }

    public boolean has(FeatureId row) { return rows.contains(row); }

    /** The iris options in the order of this model's tree. */
    public List<String> irisTokens() { return iris; }

    /** The iris has f/5.5 and f/7, the stops at which the vendor forces the light level 10. */
    private boolean narrowIris() { return iris.contains(MenuTokens.irisToken(PicturePageSequences.IRIS_F5_5)) && iris.contains(MenuTokens.irisToken(PicturePageSequences.IRIS_F7)); }

    /** Whether the light level at f/5.5 and f/7 can be given back to the user, on a unit whose laser tables can be read. */
    public boolean narrowLight() { return !lumensModes.isEmpty(); }

    /** The vendor's laser table (EN_LUMENS) in a picture mode, -1 for a mode whose table is not known. */
    public int lumensMode(int pictureMode) { return lumensModes.getOrDefault(pictureMode, -1); }

    /** Whether the vendor takes only f/2.0 in this picture mode. */
    public boolean irisOnlyF2(int pictureMode) { return irisF2Modes.contains(pictureMode); }
}
