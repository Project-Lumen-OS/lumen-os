// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.system;

import android.os.SystemProperties;

import java.util.function.UnaryOperator;

/**
 * The code that the maker gave the model of this projector (G0111, KD11CN). One image serves several of them. No other shared class
 * knows the property of a maker that says it.
 */
public final class UnitModel {
    /** model_prop of every vendors/MAKER/vendor.conf. The boot loader of the projector sets it. */
    static final String[] PROPS = {"ro.boot.jmgo.device", "ro.boot.xgimi.modelname"};

    private UnitModel() { }

    /** The code, "" when the projector does not say it. */
    public static String code() { return code(p -> SystemProperties.get(p, "")); }

    static String code(UnaryOperator<String> props) {
        for (String p : PROPS) {
            String v = props.apply(p);
            if (v != null && !v.trim().isEmpty()) return v.trim();
        }
        return "";
    }
}
