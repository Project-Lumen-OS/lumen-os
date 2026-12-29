// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.hal;

import java.util.Arrays;
import java.util.List;

/**
 * Stock rows that only some XGIMI firmwares of a model line have: each names the gmpf V1 interface hashes whose
 * firmware offers it (the stock settings tree of that firmware shows the row and its code table has the calls,
 * stock analysis). Two checks use it: the menu offers the row only where the running firmware's hash
 * ({@link HashRule#hashOn}) is listed, and the app's transport sends a call of the row only after the guard accepted
 * a listed hash for its interface, so a v1.3.38 call never reaches a v1.2.64 vendor. The TITAN v1.3.44 table is the
 * v1.3.38 one plus appended methods (vendors/xgimi/hal-tables/gmpf-aidl) and its settings trees are
 * the v1.3.38 ones, so its hash offers every row the v1.3.38 hash offers. The first word of a constant has the ids of its
 * menu rows, none for calls behind another page. Plain Java, host-tested.
 */
public enum GmpfFirmware {
    /** The page of the dynamic black. */
    DYNAMIC_BLACK_PAGE("picture.db_page picture.db_page.switch picture.db_page.level", GmpfHash.X50_V1338, GmpfHash.TITAN_V1344),
    /**
     * The level of the dynamic black (DisplayManager 173 / 175): low or high on that page (map 1 / 3), low, medium or high on the AURA 3 Max,
     * whose tree has one row of four steps (image_mode_set_dynamic_state, off is 0). On v1.2.64 the vendor dynamicBlack.ini forces the
     * low level (force_level = 1) and the stock tree has no level row.
     */
    DYNAMIC_BLACK_LEVEL("", GmpfHash.X50_V1338, GmpfHash.TITAN_V1344, GmpfHash.MIRA),
    /** The subtitle masks at the top and the bottom of the screen and their reset (DisplayManager 233 / 234 / 235). */
    SUBTITLE_MASK("picture.db_page.subtitle_top picture.db_page.subtitle_bottom picture.db_page.reset", GmpfHash.X50_V1338, GmpfHash.TITAN_V1344),
    /**
     * The AI contrast switch stays in the stock menu while HDR content plays (GmTvManager 156 / 157, in every table). The
     * settings app of the overseas builds has it so since v1.3.38, the one with the subtitle masks. The X50 has the same
     * v1.3.38 hash and hides the switch there, so the model decides too (ModelMenu.aiContrastInHdr).
     */
    AI_CONTRAST_IN_HDR("", GmpfHash.X50_V1338, GmpfHash.TITAN_V1344),
    /**
     * The colour space line of the signal panel (GmTvManager 204 getHdmiColorSpaceInfo). The RS30 Flagship table
     * (G0155 v1.1.42, G0169 and G0171 on v1.1.66, v1.1.78 and v1.2.11: one hash) has it, and the stock HDMI input
     * activity (xhplayer InputActivity, the signal information dialog, every 4 s while it shows) reads it there, in
     * every one of those firmwares (the evidence is the column why of the row in
     * vendors/xgimi/hal/mt9681-aidl/calls.tsv). The Dangbei S9 Ultra Max has the call too, and its xhplayer (61.00.00.26_db) never sends it.
     */
    HDMI_COLOR_SPACE("", GmpfHash.X50_V1338, GmpfHash.TITAN_V1344, GmpfHash.RS30),
    /**
     * The colour uniformity adjustment of the keystone page (DisplayManager 217..223): the stock tree has it from
     * v1.3.38, the calls are in the X50 v1.2.64 table and the TITAN v1.2.99 one with the same codes and signatures,
     * not in the v1.2.54 one.
     */
    COLOR_UNIFORMITY("keystone.color_uniformity", GmpfHash.X50, GmpfHash.X50_V1338, GmpfHash.TITAN_V1299, GmpfHash.TITAN_V1344),
    /**
     * The calls every table has but the RS30 Ultra v1.2.5 one:
     * DisplayManager 207 isKeystoneAdjusted, the lens memory ProjectorFocusManager 107..111 and 121, and the shift page
     * flag getUitiltShiftSwithStatus at 112. Nothing in the stock of the Dangbei S9 Ultra Max sends the lens memory, so it is not among those here.
     */
    KEYSTONE_ADJUSTED("", GmpfHash.X50, GmpfHash.X50_V1254, GmpfHash.X50_V1338, GmpfHash.TITAN_V1299, GmpfHash.TITAN_V1344, GmpfHash.RS30, GmpfHash.DANGBEI),
    LENS_MEMORY("zoom.memory", GmpfHash.X50, GmpfHash.X50_V1254, GmpfHash.X50_V1338, GmpfHash.TITAN_V1299, GmpfHash.TITAN_V1344, GmpfHash.RS30),
    SHIFT_PAGE("", GmpfHash.X50, GmpfHash.X50_V1254, GmpfHash.X50_V1338, GmpfHash.TITAN_V1299, GmpfHash.TITAN_V1344, GmpfHash.RS30, GmpfHash.DANGBEI),
    /**
     * Rainbow reduction (DisplayManager 203 getRainbowReductionStatus, 205 setRainbowReductionStatus): every table but
     * the RS30 old line's v1.1.47 and v1.2.27 ones, whose stock
     * tree has no picture_anti_rbe node either.
     */
    RAINBOW_REDUCTION("picture.anti_rbe picture.anti_rbe_mode", GmpfHash.X50, GmpfHash.X50_V1254, GmpfHash.X50_V1338, GmpfHash.TITAN_V1299, GmpfHash.TITAN_V1344, GmpfHash.RS30, GmpfHash.DANGBEI, GmpfHash.RS30_ULTRA),
    /**
     * The steps of the fans in the stock settings app (TemperatureManager 2, 3 and 11, in every table). Not on the TITAN v1.2.99, whose settings app nobody has read;
     * on v1.3.44 its menu is that of v1.3.38.
     */
    FAN_STEPS("", GmpfHash.X50_V1254, GmpfHash.X50, GmpfHash.X50_V1338, GmpfHash.TITAN_V1344),
    /** The shift page flag getUitiltShiftSwithStatus at ProjectorFocusManager 107 (RS30 Ultra v1.2.5, RS30 old line v1.2.27: its v1.1.47 table ends at 106). */
    SHIFT_PAGE_107("", GmpfHash.RS30_ULTRA, GmpfHash.RS30_OLD);

    private final List<String> rows;
    private final String[] hashes;

    GmpfFirmware(String rows, String... hashes) {
        this.rows = Arrays.asList(rows.split(" "));
        this.hashes = hashes.clone();
    }

    /** What the menu row {@code id} needs of a firmware, null for one that every firmware has. */
    public static GmpfFirmware ofRow(String id) {
        for (GmpfFirmware f : values()) if (!id.isEmpty() && f.rows.contains(id)) return f;
        return null;
    }

    /** Does the firmware {@code fw} of the model {@code bootModel} have the menu row {@code id}? The matrix of all functions asks it. */
    public static boolean offered(String id, String bootModel, String fw) {
        GmpfFirmware f = ofRow(id);
        return f == null || f.offered(GmpfModel.ruleOf(bootModel), fw);
    }

    /** Does the firmware whose gmpf interface answers {@code hash} offer this row? */
    public boolean on(String hash) {
        if (hash == null) return false;
        for (String h : hashes) if (h.equals(hash)) return true;
        return false;
    }

    /** Does the running firmware {@code fw} offer this row under {@code rule} (the menu's check, no vendor call)? */
    public boolean offered(HashRule rule, String fw) {
        return rule != null && on(rule.hashOn(fw));
    }
}
