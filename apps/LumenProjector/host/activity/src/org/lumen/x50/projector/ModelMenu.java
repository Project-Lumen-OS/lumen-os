// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import org.lumen.hal.GmpfModel;
import org.lumen.menu.FeatureId;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * What this app must know of each X50 family model's own stock menu: its picture modes (the picture.mode token of
 * devices/&lt;c&gt;/menu.json and the vendor id, in the stock order), the colour gamut values and colour temperatures of
 * its own tree, and its own stock rows beyond the family ones. Whether the eye row has the vendor modes and where the
 * lens memory list shows are the model's menu layers (eye options, zoom.memory; X50MenuTokens.eyeModes,
 * X50FirmwareRows), not this table. One vendor id
 * names different modes on different stock trees (newsettings res raw/picture: 1 is Standard on one and Movie on
 * another), so the table is per model. Keyed on ro.boot.xgimi.modelname through the X50 family table (GmpfModel): each
 * row names the models it is for, any other model reads as the X50. The light level, the iris and the dynamic black of
 * each model are StockLight's.
 */
enum ModelMenu {
    /**
     * X50 Ultra and Ultra Max: Sequences.PICTURE_MODES; the family picture rows of its stock tree
     * (settings_tree_product_dianapro / dianamax: image_mode_4_color_temp_diana standard / movie / D65, picture_gamut_diana
     * native / BT.2020 / DCI-P3 / BT.709, no Adobe RGB) and their own stock row the RS30 tree does not have: the General
     * page high altitude switch (high_altitude_mode, SystemManager 226 / 227), and the dynamic black page of the XGIMI
     * v1.3.38 tree (dynamic_black_setting, only on that firmware, X50DynamicBlackRows) and its keystone page's colour
     * uniformity adjustment (color_uniformity_adjustment, on every firmware with its calls, X50FirmwareRows).
     */
    X50(new String[]{"ai", "sport", "soft", X50MenuTokens.PM_IMAX, "filmmaker", "isf_day", "isf_night", "color_accuracy", "office"},
            Sequences.PICTURE_MODES, true, Family.with(FeatureId.SETTINGS_HIGH_ALTITUDE,
                    FeatureId.SETTINGS_SERIAL, FeatureId.SERIAL_SWITCH, FeatureId.SERIAL_ID_GROUP,
                    FeatureId.SERIAL_ID_NUMBER, FeatureId.SERIAL_ACK_GROUP, FeatureId.SERIAL_ACK_ALL, FeatureId.SERIAL_MASTER,
                    FeatureId.PICTURE_DB_PAGE, FeatureId.PICTURE_DB_SWITCH, FeatureId.PICTURE_DB_LEVEL,
                    FeatureId.PICTURE_DB_SUBTITLE_TOP, FeatureId.PICTURE_DB_SUBTITLE_BOTTOM, FeatureId.PICTURE_DB_RESET,
                    FeatureId.KEYSTONE_COLOR_UNIFORMITY),
            new String[]{"standard", "movie", "d65"},
            new String[]{"native", "bt2020", "p3", "bt709"}, X50ThreeD.SIX, Family.NONE),
    /**
     * RS30 Ultra Max: Sequences.RS30_PICTURE_MODES; colour temperature with balanced and the gamut with Adobe RGB
     * (settings_tree_product_athena35ultramax: image_mode_4_color_temp_athena35, picture_gamut_athenaultra), and its own
     * stock row the X50 tree does not have:
     * screen displacement with the pan-tilt head (move_only); stock analysis The RS30 Pro
     * Flagship G0171 and the RS30 Ultra Flagship G0169 have the same tree (settings_tree_product_athena35profs and
     * athena35ultrafs = athena35ultramax node for node).
     */
    RS30(new String[]{"ai", "sport", X50MenuTokens.PM_IMAX, "movie", "color_accuracy", "bright", X50MenuTokens.PM_PERFORMANCE},
            Sequences.RS30_PICTURE_MODES, true, Family.with(FeatureId.ZOOM_MOVE),
            new String[]{"standard", "movie", "d65", "balanced"}, new String[]{"native", "bt2020", "adobe", "p3", "bt709"},
            X50ThreeD.FIVE, Family.NONE, GmpfModel.rs30Flagship()),
    /**
     * RS30 Ultra G0170: the RS30 Ultra Max menu (its settings_tree_product_athena35ultrahl is the athena35ultramax tree
     * but three picture nodes); its colour temperature row names the vendor mode 17 warm
     * (image_mode_4_color_temp_athena3), its iris is StockLight's.
     */
    RS30_ULTRA(new String[]{"ai", "sport", X50MenuTokens.PM_IMAX, "movie", "color_accuracy", "bright", X50MenuTokens.PM_PERFORMANCE},
            Sequences.RS30_PICTURE_MODES, true, Family.with(FeatureId.ZOOM_MOVE),
            new String[]{"standard", "movie", "d65", "warm"}, new String[]{"native", "bt2020", "adobe", "p3", "bt709"},
            X50ThreeD.FIVE, Family.NONE, GmpfModel.RS30_ULTRA),
    /**
     * RS30 Pro Highlight G0168: the RS30 Ultra menu above, the same build (its settings_tree_product_athena35pro is the
     * athena35ultrahl tree but the colour temperature and three keystone node names), with the colour temperature row
     * of the RS30 Ultra Max: image_mode_4_color_temp_athena35 names the vendor mode 17 balanced.
     */
    G0168(RS30_ULTRA, new String[]{"standard", "movie", "d65", "balanced"}, GmpfModel.G0168),
    /**
     * RS30 old line (athena3pro, athena3promax, athena3ultra, athena3ultramax, newsettings 6.03.00.58 of v1.1.47): the
     * RS30 picture modes with the same vendor ids, 40 named office (image_mode_office_athena3: only a picture mode, none
     * of the office locks), the colour temperature of image_mode_4_color_temp_athena3 (17 named warm, as the G0170).
     */
    RS30_OLD(new String[]{"ai", "sport", X50MenuTokens.PM_IMAX, "movie", "color_accuracy", "office", X50MenuTokens.PM_PERFORMANCE},
            Sequences.RS30_PICTURE_MODES, true, Family.with(FeatureId.ZOOM_MOVE),
            new String[]{"standard", "movie", "d65", "warm"}, new String[]{"native", "bt2020", "adobe", "p3", "bt709"},
            X50ThreeD.FIVE, Family.NONE, GmpfModel.byModel("G0125", "G0124", "G0114", "G0115")),
    /**
     * TITAN Noir (H0061), Pro (H0062) and Max (H0063): Sequences.TITAN_PICTURE_MODES (their trees dianahy, dianahypro
     * and dianahymax are byte-equal); the family picture rows of the X50 tree (dianahypro has the same image_mode_setting
     * nodes, image_mode_4_color_temp_diana standard / movie / D65 and picture_gamut_diana), the high altitude switch of
     * the X50 Ultra (dianahypro high_altitude_mode), the dynamic black page of the v1.3.38 newsettings dianahy* trees (offered only on a TITAN
     * firmware whose gmpf hash has its calls: none yet, the overseas v1.2.99 has not) and the colour uniformity
     * adjustment of those trees (its calls are in the v1.2.99 table too), and the rainbow reduction mode of their
     * picture_anti_rbe_entrance page (standard / enhanced, DisplayManager 204 / 206 in the v1.2.99 and v1.3.38 tables).
     */
    TITAN(new String[]{"standard", "movie", "sport", "filmmaker", X50MenuTokens.PM_IMAX, "isf_day", "isf_night", X50MenuTokens.PM_PERFORMANCE},
            Sequences.TITAN_PICTURE_MODES, true, Family.with(FeatureId.SETTINGS_HIGH_ALTITUDE,
                    FeatureId.SETTINGS_SERIAL, FeatureId.SERIAL_SWITCH, FeatureId.SERIAL_ID_GROUP,
                    FeatureId.SERIAL_ID_NUMBER, FeatureId.SERIAL_ACK_GROUP, FeatureId.SERIAL_ACK_ALL, FeatureId.SERIAL_MASTER,
                    FeatureId.PICTURE_DB_PAGE, FeatureId.PICTURE_DB_SWITCH, FeatureId.PICTURE_DB_LEVEL,
                    FeatureId.PICTURE_DB_SUBTITLE_TOP, FeatureId.PICTURE_DB_SUBTITLE_BOTTOM, FeatureId.PICTURE_DB_RESET,
                    FeatureId.KEYSTONE_COLOR_UNIFORMITY, FeatureId.PICTURE_ANTI_RBE_MODE),
            new String[]{"standard", "movie", "d65"},
            new String[]{"native", "bt2020", "p3", "bt709"}, X50ThreeD.SIX, Family.NONE, GmpfModel.TITAN_NOIR,
            GmpfModel.TITAN_NOIR_PRO, GmpfModel.TITAN_NOIR_MAX),
    /**
     * MIRA 4K and 4K Pro (settings_tree_product_bollywood / bollywoodpro, v1.3.1, the mira line layer): Sequences.
     * MIRA_PICTURE_MODES, no Dolby Vision (feature.xml support_dolby_vision false), colour temperature 0 / 16 / 24 of
     * image_mode_4_color_temp_bollywood, the RS30 gamut node picture_gamut_athenaultra, 3D without frame packing. Its
     * stock has none of the zoom, the real time and curtain keystone rows, the screen rotation, the level angles and smart
     * focus (projection_screen: auto_keystone_ak3, auxiliary_curtain_alignment, flat_wall_adapt instead, both open), and
     * its eye protection is off in Lumen (support_human_detect_source_type 0: no person detection Lumen can watch).
     */
    MIRA(new String[]{"ai", "sport", "cinema", "gorgeous", "eye_care", "office", X50MenuTokens.PM_PERFORMANCE},
            Sequences.MIRA_PICTURE_MODES, false, Family.with(),
            new String[]{"standard", "movie", "d65"}, new String[]{"native", "bt2020", "adobe", "p3", "bt709"},
            X50ThreeD.FIVE, Family.MIRA_ABSENT, GmpfModel.MIRA_4K, GmpfModel.MIRA_4K_PRO),
    /**
     * AURA 3 Max (settings_tree_product_oscar, v1.3.1): Sequences.AURA_PICTURE_MODES with the Dolby Vision modes, colour
     * temperature of image_mode_4_color_temp_oscar (17 named fresh), the MIRA projection page and eye protection rule.
     */
    AURA_3(new String[]{"ai", "sport", "color_accuracy", "cinema", "gorgeous", "filmmaker", X50MenuTokens.PM_IMAX, "office", X50MenuTokens.PM_PERFORMANCE},
            Sequences.AURA_PICTURE_MODES, true, Family.with(),
            new String[]{"standard", "movie", "d65", "fresh"}, new String[]{"native", "bt2020", "adobe", "p3", "bt709"},
            X50ThreeD.FIVE, Family.MIRA_ABSENT, GmpfModel.AURA_3_MAX);

    /**
     * The models whose stock motion compensation row offers the original frame (image_mode_motion_compensation_v4 of
     * the dianapro, dianamax, dianahy, dianahypro, dianahymax and athena35ultramax trees; menu.json picture.memc lists
     * original): the X50 Ultra, Ultra Max, the TITANs and the RS30 Ultra Max, on every firmware. The options Turn off
     * Original frame rate in 3D and Allow original frame rate in game mode are theirs (Mt9681Features.featuresOf); the
     * unit's stock feature real_cinema_mode only picks the sequence (RealCinema.timingStep: off on the TITANs' v1.2.99,
     * so stock adds setOutputTiming(6) after toggleFDBoost(0, 1)).
     */
    static final java.util.Set<ModelMenu> ORIGINAL_FRAME =
            java.util.Collections.unmodifiableSet(java.util.EnumSet.of(X50, TITAN, RS30));

    /**
     * The models whose projector draws its own autofocus tips: their stock xlab/Autofocus.ini [AF_UI_CONFIG] has
     * noPicAFUIType = 1 (firmware trees v1.2.54 and v1.2.99: the X50 Ultra, Ultra Max and the TITANs), so the vendor's
     * autofocus sends focus event 336 (core AfTips) and stock SystemUI shows only its pill (KeyReceiver.focusNotice).
     * The RS30, MIRA and AURA 3 show the autofocus card on their own events.
     */
    static final java.util.Set<ModelMenu> AF_TIPS =
            java.util.Collections.unmodifiableSet(java.util.EnumSet.of(X50, TITAN));

    /**
     * The models whose stock settings app leaves the AI contrast switch in the menu while HDR content plays: the TITANs,
     * whose builds are the overseas ones, from v1.3.38 on (X50FirmwareRows.aiContrastInHdr). The settings app of every
     * other family model hides the switch there.
     */
    static final java.util.Set<ModelMenu> AI_CONTRAST_IN_HDR =
            java.util.Collections.unmodifiableSet(java.util.EnumSet.of(TITAN));

    /**
     * The picture rows every X50 family stock tree has (dianapro, dianamax, dianahy*, athena35ultramax; the image page:
     * motion compensation, colour temperature, colour gamut, colour optimisation, gamma and its value, HDR tone mapping,
     * local contrast, AI contrast, noise reduction, super resolution, the resets, rainbow reduction (its feature
     * supported_rainbow_reduction is true on every family feature.xml); the HDMI page: aspect ratio; more: senior
     * colour), sent through PictureHal, ProPictureHal and HdmiHal; the white balance, colour correction, HDR and Dolby
     * Vision screen pages, the auto mode switch and the style filter's original cube, sent through ColorHal;
     * stock analysis
     */
    private static final class Family {
        static final FeatureId[] ROWS = {FeatureId.PICTURE_MEMC, FeatureId.PICTURE_COLOR_TEMP, FeatureId.PICTURE_GAMUT,
                FeatureId.PICTURE_COLOR_OPT, FeatureId.PICTURE_GAMMA, FeatureId.PICTURE_GAMMA_INDEX,
                FeatureId.PICTURE_HDR_MAPPING, FeatureId.PICTURE_LOCAL_CONTRAST, FeatureId.PICTURE_AI_CONTRAST,
                FeatureId.PICTURE_NOISE, FeatureId.PICTURE_SUPER_RES, FeatureId.PICTURE_RESET, FeatureId.PICTURE_RESET_ALL,
                FeatureId.PICTURE_ANTI_RBE, FeatureId.PICTURE_ASPECT, FeatureId.EYE_ELDER_COLOR,
                // rs30-parity-picture2: the colour and screen pages (ColorHal; the working notes)
                FeatureId.PICTURE_WB, FeatureId.PICTURE_WB2, FeatureId.PICTURE_WB2_RED_GAIN, FeatureId.PICTURE_WB2_GREEN_GAIN,
                FeatureId.PICTURE_WB2_BLUE_GAIN, FeatureId.PICTURE_WB2_RED_OFFSET, FeatureId.PICTURE_WB2_GREEN_OFFSET,
                FeatureId.PICTURE_WB2_BLUE_OFFSET, FeatureId.PICTURE_WB2_RESET, FeatureId.PICTURE_WB11,
                FeatureId.PICTURE_WB11_LEVEL, FeatureId.PICTURE_WB11_RED, FeatureId.PICTURE_WB11_GREEN,
                FeatureId.PICTURE_WB11_BLUE, FeatureId.PICTURE_WB11_RESET, FeatureId.PICTURE_CC, FeatureId.PICTURE_CC_COLOR,
                FeatureId.PICTURE_CC_HUE, FeatureId.PICTURE_CC_SATURATION, FeatureId.PICTURE_CC_LIGHTNESS,
                FeatureId.PICTURE_CC_RESET, FeatureId.PICTURE_HDR, FeatureId.PICTURE_HDR_SCREEN_SIZE,
                FeatureId.PICTURE_HDR_SCREEN_GAIN, FeatureId.PICTURE_DV_SCREEN, FeatureId.PICTURE_DV_SCREEN_SIZE,
                FeatureId.PICTURE_DV_SCREEN_GAIN, FeatureId.PICTURE_AUTO_SWITCH, FeatureId.PICTURE_STYLE_FILTER};

        static final FeatureId[] NONE = {};
        /** The family rows the MIRA and AURA 3 trees lack (bollywood, bollywoodpro, oscar against athena35ultramax). */
        static final FeatureId[] MIRA_ABSENT = {FeatureId.ZOOM, FeatureId.KEYSTONE_REALTIME, FeatureId.KEYSTONE_OBSTACLE,
                FeatureId.KEYSTONE_CURTAIN, FeatureId.KEYSTONE_ROTATION, FeatureId.KEYSTONE_ANGLE_H, FeatureId.KEYSTONE_ANGLE_V,
                FeatureId.FOCUS_SMART, FeatureId.EYE};

        static FeatureId[] with(FeatureId... own) {
            FeatureId[] all = Arrays.copyOf(ROWS, ROWS.length + own.length);
            System.arraycopy(own, 0, all, ROWS.length, own.length);
            return all;
        }
    }

    private final String[] tokens;
    private final int[] ids;
    /**
     * The picture mode list offers Dolby Vision Bright and Dark while Dolby Vision plays (stock image_mode_4_state nodes
     * image_mode_picture_dolby_bright / _soft, support DOLBY, in every family tree; ColorHal 74 / 75).
     */
    final boolean dolbyModes;
    /** the family table rows whose stock menu this is (none: the X50, the default) */
    private final GmpfModel[] models;
    private final FeatureId[] extras;
    /** picture.color_temp tokens of this model's stock colour temperature row (ProPictureSequences.COLOR_TEMP_TOKENS). */
    private final String[] colorTemps;
    /** picture.gamut tokens of this model's stock gamut node, in its order (PictureSequences.GAMUT_TOKENS). */
    private final String[] gamuts;
    /** picture.3d options of this model's stock image_3d_info_state, in tree order (X50ThreeD.options). */
    final List<String> threeD;
    /** The family rows (Mt9681Features.BASE) this model's stock has not or Lumen cannot drive on it. */
    private final FeatureId[] absent;

    ModelMenu(String[] tokens, int[] ids, boolean dolbyModes, FeatureId[] extras, String[] colorTemps,
              String[] gamuts, List<String> threeD, FeatureId[] absent, GmpfModel... models) {
        if (tokens.length != ids.length) throw new IllegalArgumentException(name() + ": picture tokens and ids differ");
        this.tokens = tokens;
        this.ids = ids;
        this.dolbyModes = dolbyModes;
        this.models = models;
        this.extras = extras;
        this.colorTemps = colorTemps;
        this.gamuts = gamuts;
        this.threeD = threeD;
        this.absent = absent;
    }

    /**
     * The menu of LIKE for MODELS but the colour temperature names of their own tree: one build, one vendor (the same
     * picture modes, values and rows), another stock settings tree node for the same vendor values.
     */
    ModelMenu(ModelMenu like, String[] colorTemps, GmpfModel... models) {
        this(like.tokens, like.ids, like.dolbyModes, like.extras, colorTemps, like.gamuts, like.threeD, like.absent, models);
    }

    static ModelMenu of(String bootModel) {
        String b = bootModel == null ? "" : bootModel.trim();
        for (ModelMenu m : values()) {
            for (GmpfModel g : m.models) if (g.model.equals(b)) return m;
        }
        return X50;
    }

    /** Is {@code token} one of this model's stock colour temperatures? */
    boolean colorTemp(String token) {
        for (String t : colorTemps) if (t.equals(token)) return true;
        return false;
    }

    /** This model's colour temperature tokens in its stock order, a copy. */
    String[] colorTemps() { return colorTemps.clone(); }

    /** Is {@code token} one of this model's stock colour gamuts? */
    boolean gamut(String token) {
        for (String g : gamuts) if (g.equals(token)) return true;
        return false;
    }

    /** This model's picture gamut tokens in its stock order, a copy. */
    String[] gamuts() { return gamuts.clone(); }

    /** The family rows this model has not (Mt9681Features takes them off), a list. */
    List<FeatureId> absent() { return Arrays.asList(absent.clone()); }

    /** This model's family rows and its own stock rows, a copy. */
    FeatureId[] extras() { return extras.clone(); }

    /** Does this model's stock motion compensation row offer the original frame ({@link #ORIGINAL_FRAME})? */
    boolean originalFrame() { return ORIGINAL_FRAME.contains(this); }

    /** Is {@code f} one of this model's rows (Gmpf refuses their calls everywhere else)? */
    boolean has(FeatureId f) {
        for (FeatureId e : extras) if (e == f) return true;
        return false;
    }

    /** The picture mode ids in the stock order, a copy. */
    int[] pictureModes() { return ids.clone(); }

    List<String> pictureTokens() { return Collections.unmodifiableList(Arrays.asList(tokens.clone())); }

    /** The picture.mode options of this model's profile: the stock modes, then the Dolby Vision ones (dolbyModes). */
    List<String> listTokens() {
        List<String> l = new java.util.ArrayList<>(pictureTokens());
        if (dolbyModes) l.addAll(Arrays.asList(ColorSequences.DV_PICTURE_MODES));
        return Collections.unmodifiableList(l);
    }

    boolean offered(int id) {
        for (int m : ids) if (m == id) return true;
        return false;
    }

    /** The vendor id of a picture.mode token of this model, -1 when it has none. */
    int pictureId(String token) {
        for (int i = 0; i < tokens.length; i++) if (tokens[i].equals(token)) return ids[i];
        return -1;
    }

    /** The picture.mode token of a vendor id of this model, null when it has none (never the raw number). */
    String pictureToken(int id) {
        for (int i = 0; i < ids.length; i++) if (ids[i] == id) return tokens[i];
        return null;
    }
}
