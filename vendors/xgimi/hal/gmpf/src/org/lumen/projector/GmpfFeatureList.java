// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.util.Log;

import org.lumen.menu.StockFeature;

import java.io.ByteArrayOutputStream;
import java.io.FileInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * The unit's stock feature list of the gmpf families that read it at run time as their stock does
 * (GmFeatureSupportUtils): /mnt/vendor/xgimiconfig/&lt;model&gt;/feature/feature.xml of the model code the core read
 * (UnitModel): the pattern of the auto keystone screen (Family.akInstall, core ak/ControllerAkHost.forFeatures), the Boost step of the light, the
 * question before the ceiling.
 */
public final class GmpfFeatureList {
    private static final String TAG = "LumenFeatures";
    static final String ROOT = "/mnt/vendor/xgimiconfig/";
    /** A stock feature list is a few kB; more is not one. */
    private static final int MAX_BYTES = 256 * 1024;

    private static String sBoostModel;
    private static boolean sBoostStep;

    private GmpfFeatureList() {}

    /** The stock Boost-step capability, cached once for the unit's model. */
    public static synchronized boolean boostStepForModel(String model) {
        if (model == null || model.isEmpty()) return boostStep(null);
        if (!model.equals(sBoostModel)) {
            sBoostStep = boostStep(read(model));
            sBoostModel = model;
        }
        return sBoostStep;
    }

    /** The file of a model code, null for anything that is no model code (never a free path). */
    static String path(String model) {
        if (model == null || !model.matches("[A-Z][0-9]{4}")) return null;
        return ROOT + model + "/feature/feature.xml";
    }

    /**
     * Whether the model's stock has the Boost step of the light slider: support_brightness_boost 1 or 2 (stock
     * FeatureUtils.getSupportBrightnessBoost), 0 = none. A Boost refusal or a Boost-off call belongs to the step only
     * (BrightnessCell acts on getSupportBrightnessBoost() && isBoostMode()); a list that is not readable or has no such
     * key counts as a model with the step: the refusals then stay as before. Pure, any thread.
     */
    public static boolean boostStep(String featureXml) {
        if (featureXml == null) return true;
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("<feature\\s+key=\"support_brightness_boost\"\\s+value=\"([^\"]*)\"").matcher(featureXml);
        String v = null;
        while (m.find()) v = m.group(1).trim();
        return v == null || !v.equals("0");
    }

    /**
     * The stock asks before a projector that stands is hung: its list unsupported_inversion_functions has a 0, a function that does not work
     * under the ceiling (stock FeatureUtils.getHasNotSupportFunUnderHoisting, ProjectionViewModel). A list without the key asks nothing; one that
     * cannot be read counts as one that asks. Pure, any thread.
     */
    public static boolean asksForCeiling(String featureXml) {
        return featureXml == null || Arrays.asList(StockFeature.value(featureXml, "unsupported_inversion_functions", "").split("_")).contains("0");
    }

    /** The text of the model's feature list, null when the model is unknown or the file is not readable. Any thread. */
    public static String read(String model) {
        String p = path(model);
        if (p == null) {
            Log.w(TAG, "no model code ('" + model + "'): no feature list");
            return null;
        }
        try (InputStream in = new FileInputStream(p)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            for (int n; (n = in.read(buf)) > 0; ) {
                out.write(buf, 0, n);
                if (out.size() > MAX_BYTES) throw new IllegalStateException("over " + MAX_BYTES + " bytes");
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } catch (Throwable t) {
            Log.w(TAG, p + " not readable: " + t);
            return null;
        }
    }
}
