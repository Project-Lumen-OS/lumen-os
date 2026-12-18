// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import org.lumen.hal.GmpfModel;
import org.lumen.menu.FeatureId;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.lumen.x50.projector.X50MenuTokens.IRIS_ATHENA3;
import static org.lumen.x50.projector.X50MenuTokens.IRIS_ATHENA3_ULTRA_MAX;
import static org.lumen.x50.projector.X50MenuTokens.IRIS_DIANA;

/**
 * The light source rows of each X50 family model's own stock: which of the light level, the Boost step, the iris, the
 * dynamic black and its level tuning its stock shows, the iris options in that tree's order, and the picture modes in
 * which its vendor takes no iris but f/2.0. One row per model of the family table
 * (GmpfModel), keyed on ro.boot.xgimi.modelname (exact, trimmed). A model without a row has none of these rows (fail
 * closed): the adapter does not offer, read or send them and Gmpf refuses the calls.
 *
 * Stock evidence per row, files and classes in devices/g0111/stock analysis:
 * - Rows: the model's newsettings tree has root/image/brightness_adjustment, root/image/picture_iris_ring_adjustment_x
 *   and root/image/image_mode_setting/image_dynamic_black_bit_enhancement (res raw settings_tree_product_dianapro and
 *   dianamax, byte-equal, in X50 1.2.64, dianahy, dianahypro and dianahymax, byte-equal, in TITAN 1.2.99, athena35ultramax in
 *   RS30 1.1.42). The vendor config has what they drive (the same light keys in feature.xml, no support_lumens_lvl so
 *   FeatureUtils.getSupportBrightness is true, dlp/dynamicBlack.ini type 2 with use_iris 1) and the gmpf codes are the
 *   same (DisplayManager 6, 7, 152, 172, 174 and GmTvManager 199, 200 in each model's aidl table).
 * - Light level 1..10 (BrightnessCell setMaxProgress(boost ? 11 : 10)). Boost: feature.xml support_brightness_boost 2
 *   on the X50 and TITAN models, 0 on the RS30, where stock never reads DisplayManager 152
 *   (FeatureUtils.getSupportBrightnessBoost() && GmDisplayManager.getLensDispMode() == 1). Version 2 switches without a
 *   dialog: two RIGHT presses at 10 (BrightnessCell.startBoostMode: setLensDispMode(1), then the level 11), two LEFT
 *   presses on Boost (exitBoostMode: setLensDispMode(0), then 10); Sequences.boostSet.
 * - Dynamic black level tuning: image_mode_setting/image_mode_vibrant_correct right under the dynamic black, in the
 *   dianapro, dianamax, dianahypro and dianahymax trees, not in athena35ultramax (VibrantCorrectDialog,
 *   DisplayManager 192 / 193, on every model's table).
 * - Iris: the map of the tree's iris node in picture.json, radios in map order (FullPageTreeDialogKt.toBaseEntityList).
 * - Iris and picture mode on the vendor side: pq database xgimiconfig/MODEL/pq/xgimipq.db settings_interceptor. The
 *   RS30 (G0155 and G0170) refuses aperture_f_num other than 20 in picmode 5, 25 and 40; the X50 and TITAN databases
 *   have no such row.
 * The rules stock newsettings applies on every model (DisplayMutexManager.setDlpLumenLevel, SettingMutexManager.mutex:
 * the same code in all three builds) are IrisRule and Sequences.irisRefusal.
 * Unread: a member of the family registry read only from a Lumen Installer report has no model row of the family table
 * and no row here (its own pq database, which holds the f/2.0 picture modes, is listed there without its bytes): no
 * light row on it, and its menu profile turns them off until a full dump (test/family_gaps.tsv, check adapter).
 */
enum StockLight {
    /** X50 Ultra, Ultra Max and the TITAN Noir models: the diana iris, Boost, dynamic black and its level tuning. */
    X50(IRIS_DIANA, new int[0], new FeatureId[]{FeatureId.LAMP, FeatureId.BOOST, FeatureId.PICTURE_IRIS,
            FeatureId.PICTURE_DYNAMIC_BLACK, FeatureId.PICTURE_BLACK_TUNING}, GmpfModel.X50_ULTRA, GmpfModel.X50_ULTRA_MAX,
            GmpfModel.TITAN_NOIR, GmpfModel.TITAN_NOIR_PRO, GmpfModel.TITAN_NOIR_MAX),
    /**
     * The RS30 iris of picture_iris_ring_adjustment_athena3ultramax (RS30 Ultra Max G0155, the old line's Ultra Max
     * G0115, the RS30 Pro Flagship G0171 and the RS30 Ultra Flagship G0169 with the same tree): its pq database refuses
     * any iris but f/2.0 in picture modes 5, 25 and 40, no Boost step in Lumen.
     */
    RS30_IRIS(IRIS_ATHENA3_ULTRA_MAX, new int[]{5, 25, 40}, new FeatureId[]{FeatureId.LAMP, FeatureId.PICTURE_IRIS,
            FeatureId.PICTURE_DYNAMIC_BLACK}, GmpfModel.rs30Flagship(GmpfModel.RS30_ULTRA_MAX_G0115)),
    /**
     * The single iris of picture_iris_ring_adjustment_athena3 (RS30 Ultra G0170 athena35ultrahl and RS30 Pro Highlight
     * G0168 athena35pro of the same build, the old line's Pro, Pro Max and Ultra athena3pro / athena3promax /
     * athena3ultra): the same refusal in modes 5, 25 and 40 (pq settings_interceptor aperture_f_num / picmode, row 5 of
     * the G0170 and the G0168 database), no Boost step in Lumen (G0170 and G0168 feature.xml support_brightness_boost
     * 0, the old line 2: open). The G0168 database is its own file (sha256 ffaa1ff2): it lacks the G0170 row 7
     * (picmode 5 / 25 / 40 refused while the iris is not f/2.0), a rule on the picture mode that Lumen reads on no
     * model; its other rows that differ (lumens_mode 91 / 92 / 210, the lens_mode links) drive the vendor's own light
     * mode, no Lumen row.
     */
    RS30_SINGLE_IRIS(IRIS_ATHENA3, new int[]{5, 25, 40}, new FeatureId[]{FeatureId.LAMP, FeatureId.PICTURE_IRIS,
            FeatureId.PICTURE_DYNAMIC_BLACK}, GmpfModel.byModel("G0170", "G0125", "G0124", "G0114", "G0168")),
    /**
     * MIRA 4K and 4K Pro (bollywood, bollywoodpro v1.3.1): the light level, the dynamic black and its level tuning
     * (image_dynamic_black_bit_enhancement, image_mode_vibrant_correct), no iris node, no Boost (support_brightness_boost 0).
     */
    MIRA(new String[0], new int[0], new FeatureId[]{FeatureId.LAMP, FeatureId.PICTURE_DYNAMIC_BLACK,
            FeatureId.PICTURE_BLACK_TUNING}, GmpfModel.MIRA_4K, GmpfModel.MIRA_4K_PRO),
    /**
     * AURA 3 Max (oscar v1.3.1): the light level and the iris of picture_iris_ring_adjustment (20, 30, 40, 55, 70, 0:
     * the athena3ultramax order), no Boost; its dynamic black is a four step list (image_mode_set_dynamic_state), not the
     * family switch: not offered, open. The f/2.0 picture modes of its pq database are not read yet: none.
     */
    AURA_3(IRIS_ATHENA3_ULTRA_MAX, new int[0], new FeatureId[]{FeatureId.LAMP, FeatureId.PICTURE_IRIS}, GmpfModel.AURA_3_MAX);

    /** The models whose stock has these light rows (each model in one row only). */
    final List<GmpfModel> models;
    /** Stock has the Boost step (reads DisplayManager 152 before the level, switches it by 151): the BOOST row. */
    final boolean boost;
    private final List<FeatureId> rows;
    private final List<String> iris;
    /** Picture modes in which the vendor takes no iris but f/2.0 (pq settings_interceptor aperture_f_num / picmode). */
    private final int[] irisF2Modes;

    StockLight(String[] iris, int[] irisF2Modes, FeatureId[] rows, GmpfModel... models) {
        this.models = Collections.unmodifiableList(Arrays.asList(models.clone()));
        this.rows = Collections.unmodifiableList(Arrays.asList(rows.clone()));
        this.boost = this.rows.contains(FeatureId.BOOST);
        if (boost && !this.rows.contains(FeatureId.LAMP)) throw new IllegalArgumentException(name() + ": Boost without the light level");
        if (this.rows.contains(FeatureId.PICTURE_BLACK_TUNING) && !this.rows.contains(FeatureId.PICTURE_DYNAMIC_BLACK)) {
            throw new IllegalArgumentException(name() + ": black level tuning without the dynamic black");
        }
        this.iris = Collections.unmodifiableList(Arrays.asList(iris.clone()));
        this.irisF2Modes = irisF2Modes.clone();
        if (this.rows.contains(FeatureId.PICTURE_IRIS) == this.iris.isEmpty()) {
            throw new IllegalArgumentException(name() + ": iris options without the iris row or the other way round");
        }
        for (String t : this.iris) {
            if (X50MenuTokens.irisValue(t) < 0) throw new IllegalArgumentException(name() + ": iris " + t + " has no value");
        }
    }

    /** The row of the model ro.boot.xgimi.modelname names, null for any other (no light rows at all). */
    static StockLight of(String bootModel) {
        String b = bootModel == null ? "" : bootModel.trim();
        for (StockLight l : values()) for (GmpfModel g : l.models) if (g.model.equals(b)) return l;
        return null;
    }

    /** Whether this model's stock shows {@code row} (light level, Boost, iris, dynamic black or its level tuning). */
    static boolean has(String bootModel, FeatureId row) {
        StockLight l = of(bootModel);
        return l != null && l.rows.contains(row);
    }

    /** Whether this model's stock has the Boost step (reads it before the light level); false for a model without a row. */
    static boolean boost(String bootModel) {
        StockLight l = of(bootModel);
        return l != null && l.boost;
    }

    /** The rows this model's stock shows, in its tree order. */
    List<FeatureId> rows() { return rows; }

    boolean has(FeatureId row) { return rows.contains(row); }

    /** The iris options in the order of this model's tree node. */
    List<String> irisTokens() { return iris; }

    /**
     * The iris has f/5.5 and f/7, where the vendor forces the light level 10 (pq settings_t_chain aperture_f_num 55 / 70
     * -> lumens_level 10): the stops of the option "Allow lowering brightness at F5.5 and F7" (IrisLight).
     */
    boolean narrowIris() {
        boolean f55 = false, f7 = false;
        for (String t : iris) {
            int v = X50MenuTokens.irisValue(t);
            f55 |= v == IrisLight.F5_5;
            f7 |= v == IrisLight.F7;
        }
        return f55 && f7;
    }

    /** Whether the vendor takes only f/2.0 in this picture mode. */
    boolean irisOnlyF2(int pictureMode) {
        for (int m : irisF2Modes) if (m == pictureMode) return true;
        return false;
    }
}
