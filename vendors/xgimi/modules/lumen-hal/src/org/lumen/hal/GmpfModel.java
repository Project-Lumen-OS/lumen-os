// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.hal;

import java.util.Collections;
import java.util.List;

/**
 * A model on the stable AIDL interface of XGIMI whose image carries the X50 family apps: the codename of the image
 * (ro.lumen.device), the model code (ro.boot.xgimi.modelname) and the rule for the interface hashes of its firmwares. The
 * rows are {@link GmpfModels}, made of gmpf_hash and person_detector in the file of each model or its family. Plain Java,
 * host-tested.
 */
public final class GmpfModel {
    public static final int VERSION = 1;
    private static final List<GmpfModel> ALL = Collections.unmodifiableList(GmpfModels.rows());

    public final String codename;
    public final String model;
    public final HashRule rule;
    /**
     * The vendor service whose steady run shows that the person detection behind eye protection is up (LumenEyeGuard
     * Detector), "" when the detection has no service of its own: it runs inside xgimi_middle, or the model has none.
     */
    public final String detector;

    GmpfModel(String codename, String model, HashRule rule, String detector) {
        this.codename = codename;
        this.model = model;
        this.rule = rule;
        this.detector = detector;
    }

    public static List<GmpfModel> all() {
        return ALL;
    }

    /**
     * The model whose own image runs on it: (ro.lumen.device, ro.boot.xgimi.modelname) is one row, and
     * ro.xgimi.modelname, when set, names the same model. Null for any other pair (another model's image, Z9X, HB).
     */
    public static GmpfModel of(String lumenDevice, String bootModel, String model) {
        String d = trim(lumenDevice), b = trim(bootModel), m = trim(model);
        if (!m.isEmpty() && !m.equals(b)) return null;
        for (GmpfModel g : ALL) {
            if (g.codename.equals(d) && g.model.equals(b)) return g;
        }
        return null;
    }

    /** The hash rule of the model ro.boot.xgimi.modelname names; {@link HashRule#NONE} (nothing passes) for any other. */
    public static HashRule ruleOf(String bootModel) {
        String b = trim(bootModel);
        for (GmpfModel g : ALL) {
            if (g.model.equals(b)) return g.rule;
        }
        return HashRule.NONE;
    }

    private static String trim(String s) {
        return s == null ? "" : s.trim();
    }

    /** Whether ro.lumen.device names an image of this family, whatever model it runs on. */
    public static boolean isFamilyImage(String lumenDevice) {
        String d = trim(lumenDevice);
        for (GmpfModel g : ALL) {
            if (g.codename.equals(d)) return true;
        }
        return false;
    }
}
