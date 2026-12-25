// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.model;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.function.Function;

/**
 * The stock feature real_cinema_mode of this unit: newsettings FeatureUtils.supportRealCinemaMode, the key of the boot
 * model's own feature.xml under {@value #CONFIG} (the folder Mt9681SwitchBlank and AidlFeatures read), on when its value is
 * "1", off when the key is absent or the file cannot be read (stock's default "0").
 *
 * <p>The stock motion compensation row offers the original frame on every tree of the family that has it
 * (image_mode_motion_compensation_v4, picture.json map 4; ModelMenu.originalFrame), whatever this feature says. It
 * decides only the sequence (PictureViewModel MOTION_COMPENSATION_ACTION_V4, the same code in the X50 and the TITAN
 * newsettings of v1.2.99 and v1.3.38, PictureSequences.originalWrite): on, the originalFrameMode mutex and
 * toggleFDBoost(0, 1) alone (the X50 Ultra and Ultra Max, the RS30 Ultra Max, the TITANs from v1.3.38); off, the same
 * and then the stock timing step setOutputTiming(6) ({@link #timingStep}: the TITAN Noir, Noir Pro and Noir Max on
 * v1.2.99 and v1.2.54, whose feature.xml has no such key).
 */
public final class RealCinema {
    static final String FEATURE = "real_cinema_mode";
    static final String CONFIG = "/mnt/vendor/xgimiconfig";

    private static volatile Function<String, String> sXml = RealCinema::featureXml;

    private RealCinema() {}

    /** Host tests and the emulator walks: the feature.xml text of a model (null: none) instead of the unit's file. */
    public static void reader(Function<String, String> xml) { sXml = xml; }

    /** Is the stock feature on for {@code model} (the boot model, e.g. H0063)? One file read, no vendor call. */
    public static boolean on(String model) {
        return model != null && value(sXml.apply(model));
    }

    /**
     * The capability "the original frame needs the timing step": the model's stock motion row has the original frame
     * (ModelMenu.originalFrame) and this unit's feature is off, so stock sends setOutputTiming(6) after toggleFDBoost(0,
     * 1) (the working notes P3). Gmpf sends DisplayManager 49 only where this is true. No vendor call.
     */
    public static boolean timingStep(String model) {
        return model != null && ModelMenu.of(model).originalFrame() && !on(model);
    }

    /** As stock's getFeatureValueCompat(key) == "1": the first line naming the key; another value, a comment, no key = off. */
    public static boolean value(String featureXml) {
        if (featureXml == null) return false;
        String k = "key=\"" + FEATURE + "\"";
        for (String line : featureXml.split("\n")) {
            int i = line.indexOf(k);
            if (i < 0 || line.trim().startsWith("<!--")) continue;
            int v = line.indexOf("value=\"", i);
            if (v < 0) continue;
            int e = line.indexOf('"', v + 7);
            if (e < 0) continue;
            return "1".equals(line.substring(v + 7, e));
        }
        return false;
    }

    /**
     * The unit's own feature.xml of {@code model}, null when the name is not a model code or the file cannot be read
     * (also the stock keystone step of the corners, Mt9681Corners).
     */
    public static String featureXml(String model) {
        if (model == null || !model.matches("[A-Z][0-9]{4}")) return null;
        try {
            return new String(Files.readAllBytes(new File(CONFIG + "/" + model + "/feature/feature.xml").toPath()),
                    StandardCharsets.UTF_8);
        } catch (Throwable t) {
            return null;
        }
    }
}
