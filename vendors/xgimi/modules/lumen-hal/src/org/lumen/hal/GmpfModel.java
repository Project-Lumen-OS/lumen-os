// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.hal;

/**
 * The MT9681 models whose Lumen image carries the X50 family apps: the image codename (ro.lumen.device), the XGIMI
 * model (ro.boot.xgimi.modelname) and the stock xgimi.hardware.gmpf V1 interface hash rule of its firmwares. One row
 * per registry entry (devices/&lt;codename&gt;/device.conf models, hal_hash); tools/devices/test/gmpf_model_test.sh keeps
 * them equal. Plain Java, host-tested.
 */
public enum GmpfModel {
    X50_ULTRA("g0111", "G0111", GmpfHash.X50_RULE, "hd_server2"),
    X50_ULTRA_MAX("g0100", "G0100", GmpfHash.X50_RULE, "hd_server2"),
    RS30_ULTRA_MAX("g0155", "G0155", GmpfHash.RS30_RULE, ""),
    RS30_ULTRA("g0170", "G0170", GmpfHash.RS30_ULTRA_RULE, ""),
    /**
     * RS30 Pro Highlight G0168 (Product_athena35pro): the XGIMI build of the RS30 Ultra G0170 (v1.2.5, one vendor
     * partition, one gmpf interface hash and code table; devices/g0168/README.md), so the G0170 hash rule.
     */
    G0168("g0168", "G0168", GmpfHash.RS30_ULTRA_RULE, ""),
    /** RS30 Pro Flagship G0171: its stock v1.2.11 has the G0155 v1.1.42 interface hash (devices/g0171/research/stock_v1211.tsv). */
    RS30_PRO_FLAGSHIP("g0171", "G0171", GmpfHash.RS30_RULE, ""),
    /** RS30 Ultra Flagship G0169: its stock v1.1.66 has the G0155 code table (0 rows differ; devices/g0169/README.md). */
    RS30_ULTRA_FLAGSHIP("g0169", "G0169", GmpfHash.RS30_RULE, ""),
    /**
     * Dangbei S9 Ultra Max G0153 (Product_optimusprime, Lumen OS Live only): the XGIMI build of the RS30 3.5 Flagship
     * platform (the G0171 kernel build, modules, VINTF, init and gmpf manifest; devices/g0153/README.md). Its library
     * hashes are unread (Lumen Installer reports only), so the row proves nothing offline: the RS30 hash rule is checked
     * on the unit before the first call of every interface. The G0171 hash = the G0171 interface and code table; any
     * other hash closes that interface (every call refused, the eye protection check covers the picture).
     */
    G0153("g0153", "G0153", GmpfHash.RS30_RULE, ""),
    RS30_PRO("g0125", "G0125", GmpfHash.RS30_OLD_RULE, ""),
    RS30_PRO_MAX("g0124", "G0124", GmpfHash.RS30_OLD_RULE, ""),
    RS30_ULTRA_G0114("g0114", "G0114", GmpfHash.RS30_OLD_RULE, ""),
    RS30_ULTRA_MAX_G0115("g0115", "G0115", GmpfHash.RS30_OLD_RULE, ""),
    MIRA_4K("g0109", "G0109", GmpfHash.MIRA_RULE, ""),
    MIRA_4K_PRO("g0110", "G0110", GmpfHash.MIRA_RULE, ""),
    AURA_3_MAX("g0104", "G0104", GmpfHash.MIRA_RULE, ""),
    TITAN_NOIR("h0061", "H0061", GmpfHash.TITAN_RULE, "hd_server2"),
    TITAN_NOIR_PRO("h0062", "H0062", GmpfHash.TITAN_RULE, "hd_server2"),
    TITAN_NOIR_MAX("h0063", "H0063", GmpfHash.TITAN_RULE, "hd_server2");

    public static final int VERSION = 1;

    public final String codename;
    public final String model;
    public final HashRule rule;
    /**
     * The vendor service whose steady run shows that the person detection behind eye protection is up (LumenEyeGuard
     * Detector), "" when the detection has no service of its own. X50: hd_server2 (xgimiconfig G0111/xlab/
     * HumanDetect.ini SOURCE_MODE 5, every *DETECT_START 0, stock v1.2.64 runs hd_server2 while the switch is on).
     * RS30: none. Its HumanDetect.ini has SOURCE_MODE 4 and MULTTOFDETECT_START 1, the multi-point ToF detection runs
     * as threads of xgimi_middle (libxgimi HumDet_Multtof_Cutout, hd_read-multtof, hd_cut-multtof), and the stock
     * v1.1.42 dump has the switch on (Env HumanDetect_OnOff=1) with nativeui running and no hd_server2 at all.
     * MIRA 4K, 4K Pro and AURA 3 Max: none (their eye protection row is off: feature.xml support_human_detect_source_type 0,
     * no person detection Lumen can watch on v1.3.1).
     * TITAN Noir Pro and Max: hd_server2, their xgimiconfig H0062 / H0063 xlab/HumanDetect.ini are the G0111 / G0100
     * files but for the folder name in one path (SOURCE_MODE 5, every *DETECT_START 0) in the overseas V1.2.99 and
     * V1.2.54 OTAs (one build for every TITAN Noir, the model chosen at boot). TITAN Noir H0061: its file is the H0062
     * one but for the folder name, so hd_server2.
     */
    public final String detector;

    GmpfModel(String codename, String model, HashRule rule, String detector) {
        this.codename = codename;
        this.model = model;
        this.rule = rule;
        this.detector = detector;
    }

    /**
     * The model whose own image runs on it: (ro.lumen.device, ro.boot.xgimi.modelname) is one row, and
     * ro.xgimi.modelname, when set, names the same model. Null for any other pair (another model's image, Z9X, HB).
     */
    public static GmpfModel of(String lumenDevice, String bootModel, String model) {
        String d = trim(lumenDevice), b = trim(bootModel), m = trim(model);
        if (!m.isEmpty() && !m.equals(b)) return null;
        for (GmpfModel g : values()) {
            if (g.codename.equals(d) && g.model.equals(b)) return g;
        }
        return null;
    }

    /** The hash rule of the model ro.boot.xgimi.modelname names; {@link HashRule#NONE} (nothing passes) for any other. */
    public static HashRule ruleOf(String bootModel) {
        String b = trim(bootModel);
        for (GmpfModel g : values()) {
            if (g.model.equals(b)) return g.rule;
        }
        return HashRule.NONE;
    }

    /**
     * The Flagship editions of the RS30 3.5 line (vendors/xgimi/lines/rs30-flagship), then MORE: one XGIMI build with one
     * settings tree and one pq database (the G0169 xgimiconfig links its feature.xml and xgimipq.db to the G0155 files,
     * the G0171 files are the G0155 ones). A new array on every call.
     */
    public static GmpfModel[] rs30Flagship(GmpfModel... more) {
        GmpfModel[] line = {RS30_ULTRA_MAX, RS30_PRO_FLAGSHIP, RS30_ULTRA_FLAGSHIP};
        GmpfModel[] all = java.util.Arrays.copyOf(line, line.length + more.length);
        System.arraycopy(more, 0, all, line.length, more.length);
        return all;
    }

    /**
     * The rows of these models (ro.boot.xgimi.modelname codes), in the order given: a per-model table of an app names
     * its models by code, as the registry does. A code no row has throws. A new array on every call.
     */
    public static GmpfModel[] byModel(String... models) {
        GmpfModel[] out = new GmpfModel[models.length];
        for (int i = 0; i < models.length; i++) {
            for (GmpfModel g : values()) if (g.model.equals(models[i])) out[i] = g;
            if (out[i] == null) throw new IllegalArgumentException("no family row for the model " + models[i]);
        }
        return out;
    }

    private static String trim(String s) {
        return s == null ? "" : s.trim();
    }

    /** Whether ro.lumen.device names an image of this family, whatever model it runs on. */
    public static boolean isFamilyImage(String lumenDevice) {
        String d = trim(lumenDevice);
        for (GmpfModel g : values()) {
            if (g.codename.equals(d)) return true;
        }
        return false;
    }
}
