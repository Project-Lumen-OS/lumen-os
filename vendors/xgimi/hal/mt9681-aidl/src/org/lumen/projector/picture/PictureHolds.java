// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.picture;

import org.lumen.aipq.FormatIris;
import org.lumen.aipq.GameOriginalFrame;
import org.lumen.aipq.PictureHold;
import org.lumen.aipq.ThreeDBlack;
import org.lumen.aipq.ThreeDOriginalFrame;
import org.lumen.menu.FeatureId;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/**
 * The side of the MT9681 family of the user's option "Same contrast and DBLE everywhere" (picture.keep_contrast, off = stock; engine
 * org.lumen.aipq.PictureHold): one value per setting, with its level, for every picture mode and every input, in SDR and
 * HDR10, the dynamic black of some models in the other formats too; the user's last change on a setting's own row becomes
 * that value. This class holds the engine, the store and the rows the model offers; PictureHoldTable is the table. The settings, each only where this model offers its row,
 * over the stock calls of that row and the values it writes:
 *   AI contrast       GmTvManager 157 / 156: 0, 1 (no level exists: xgimipq.db has only ai_contrast_sw)
 *   dynamic black     DisplayManager 174 / 172: 0, 1; on a firmware with the dynamic black page also its level 175 /
 *                     173: low 1, high 3 (read as stock shows it: 3 high, anything else low)
 *   local contrast    GmTvManager 49 / 45: 0 off, 1 low, 2 medium, 3 high (the level is the value)
 *   dynamic contrast  GmTvManager 114 / 113: 0, 1 (no level exists: xgimipq.db has only dy_contrast_sw)
 * Every MT9681 xgimipq.db read keeps all of them per window-input-mode-videotype key (vendors/xgimi/stock-settings/pq_hold.tsv),
 * which is why the vendor loads another value on a picture mode, signal or input change. The gate: SDR or HDR10 on
 * screen (78 reads 0 or 1; Dolby Vision, HLG and the other kinds stay as stock). The dynamic black has its own: the formats
 * in which the vendor of this model takes it ({@link #blackVideo}) and a picture mode in which it does
 * (PicturePageSequences.dynamicBlackAllowed). Plain Java, the calls on the caller's HAL thread.
 */
public final class PictureHolds {
    private PictureHolds() {}

    /** The held settings' names (the store keys of their values). */
    public static final String AI = "ai_contrast", BLACK = "dynamic_black", LOCAL = "local_contrast", DYNAMIC = "dynamic_contrast";
    /** The rows of the held settings: a model offers the option where it offers one of them. */
    static final Set<FeatureId> HELD_ROWS = Collections.unmodifiableSet(EnumSet.of(FeatureId.PICTURE_AI_CONTRAST,
            FeatureId.PICTURE_DYNAMIC_BLACK, FeatureId.PICTURE_DB_SWITCH, FeatureId.PICTURE_LOCAL_CONTRAST,
            FeatureId.PICTURE_DYNAMIC_CONTRAST));

    private static volatile PictureHold sHold = new PictureHold(null);
    private static volatile ThreeDBlack s3d = new ThreeDBlack(sHold, null);
    private static volatile ThreeDBlack sRbe3d = ThreeDBlack.antiRbe(null);
    private static volatile ThreeDOriginalFrame sFrame = new ThreeDOriginalFrame(null);
    private static volatile GameOriginalFrame sGame = new GameOriginalFrame(null);
    private static volatile FormatIris sIris = new FormatIris(null);
    private static volatile Set<FeatureId> sRows = Collections.emptySet();
    private static volatile boolean sBlackInEveryFormat;

    /**
     * The app's store, once at its start (null: the options read off and take no value): this option, Turn off DBLE
     * in 3D (org.lumen.aipq.ThreeDBlack, the same triggers and store; PictureHoldTable.look), Turn off rainbow reduction
     * in 3D (the same engine, its own keys; PictureHoldTable.lookRbe) and Turn off Original frame rate in 3D
     * (org.lumen.aipq.ThreeDOriginalFrame; PictureHoldTable.lookFrame) and Allow original frame rate in game mode
     * (org.lumen.aipq.GameOriginalFrame; GameFrameRate) and Separate iris for SDR and HDR (org.lumen.aipq.FormatIris;
     * IrisLooks).
     */
    public static void use(PictureHold.Store s) {
        PictureHold h = new PictureHold(s);
        s3d = new ThreeDBlack(h, s);
        sRbe3d = ThreeDBlack.antiRbe(s);
        sFrame = new ThreeDOriginalFrame(s);
        sGame = new GameOriginalFrame(s);
        sIris = new FormatIris(s);
        sHold = h;
    }

    public static PictureHold hold() { return sHold; }

    /** The option Turn off DBLE in 3D over the same store. */
    public static ThreeDBlack threeD() { return s3d; }

    /** The option Turn off rainbow reduction in 3D over the same store (the engine of Turn off DBLE in 3D). */
    public static ThreeDBlack rbe3d() { return sRbe3d; }

    /** The option Turn off Original frame rate in 3D over the same store. */
    public static ThreeDOriginalFrame frame3d() { return sFrame; }

    /** The option Allow original frame rate in game mode over the same store. */
    public static GameOriginalFrame frameGame() { return sGame; }

    /** The option Separate iris for SDR and HDR over the same store. */
    public static FormatIris iris() { return sIris; }

    public static boolean on() { return sHold.on(); }

    /**
     * What this model has, from the start of the app and from its menu: the rows, which say which settings the table holds, and whether its vendor takes the
     * dynamic black in every format (ModelMenu.dbleInEveryFormat).
     */
    public static void offer(Set<FeatureId> rows, boolean blackInEveryFormat) {
        sBlackInEveryFormat = blackInEveryFormat;
        sRows = rows.isEmpty() ? Collections.emptySet() : Collections.unmodifiableSet(EnumSet.copyOf(rows));
    }

    /**
     * {@code rows} with the option rows: Same contrast and DBLE everywhere where one held setting's row is among them,
     * Turn off DBLE in 3D where the 3D row and a dynamic black switch are, Turn off rainbow reduction in 3D where the 3D
     * row and the rainbow reduction row are (vendors/xgimi/stock-settings/anti_rbe.tsv), Separate iris for SDR and HDR
     * where the iris row is.
     */
    public static Set<FeatureId> withOption(Set<FeatureId> rows) {
        Set<FeatureId> s = new java.util.LinkedHashSet<>(rows);
        for (FeatureId f : HELD_ROWS) {
            if (rows.contains(f)) {
                s.add(FeatureId.PICTURE_KEEP_CONTRAST);
                break;
            }
        }
        if (rows.contains(FeatureId.PICTURE_3D) && (rows.contains(FeatureId.PICTURE_DYNAMIC_BLACK)
                || rows.contains(FeatureId.PICTURE_DB_SWITCH))) {
            s.add(FeatureId.PICTURE_DBLE_OFF_3D);
        }
        if (rows.contains(FeatureId.PICTURE_3D) && rows.contains(FeatureId.PICTURE_ANTI_RBE)) {
            s.add(FeatureId.PICTURE_ANTI_RBE_OFF_3D);
        }
        if (rows.contains(FeatureId.PICTURE_IRIS)) s.add(FeatureId.PICTURE_IRIS_FORMAT);
        return s;
    }

    /** GmTvManager 78 getHdrType: SDR 0, HDR10 1 (ProPictureSequences.HDR_SDR / HDR_HDR10, pinned by HeldPictureTest). */
    public static final int SDR = 0, HDR10 = 1;
    private static final int DOLBY_VISION = 2, HLG = 4, HDR10_PLUS = 5;

    /** A picture the option holds in: SDR or HDR10 (GmTvManager 78). */
    public static boolean video(int hdrType) {
        return hdrType == SDR || hdrType == HDR10;
    }

    /** A picture in which the dynamic black is held. Never HDR Vivid, whose picture mode refuses it (PicturePageSequences). */
    static boolean blackVideo(int hdrType) {
        return video(hdrType) || sBlackInEveryFormat && (hdrType == DOLBY_VISION || hdrType == HLG || hdrType == HDR10_PLUS);
    }

    /** HDR10 on screen with the option on: the AI contrast and local contrast rows stay (stock hides them in HDR). */
    public static boolean hdr10Shown(int hdrType) {
        return hdrType == HDR10 && sRows.contains(FeatureId.PICTURE_KEEP_CONTRAST) && on();
    }

    /**
     * The one-time move from the two older options of the test builds (keep my AI contrast, keep my dynamic black with
     * rainbow reduction; PictureHoldStore): the option comes on when either was on and it was never set itself.
     */
    static boolean moved(boolean oldAi, boolean oldBlack, boolean newSet) {
        return (oldAi || oldBlack) && !newSet;
    }

    /** The rows this model offers (Mt9681Features at its start), the table's source. */
    public static Set<FeatureId> rows() { return sRows; }

    public static PictureHold.Field ai(PictureHold.Read hdr, PictureHold.Read read, PictureHold.Write write) {
        return new PictureHold.Field(AI, () -> video(hdr.get()), new PictureHold.Part(read, write, 0, PictureHal.ON));
    }

    /** The AI contrast where this model offers its row (the game menu's tone mapping re-send), else null. */
    public static PictureHold.Field aiIfOffered(PictureHold.Read hdr, PictureHold.Read read, PictureHold.Write write) {
        return !sRows.contains(FeatureId.PICTURE_AI_CONTRAST) ? null : ai(hdr, read, write);
    }

    /** The user changed a held setting on its own row: with the option on, its new value is the one held everywhere. */
    public static void chose(PictureHold.Field f) {
        if (f == null) return;
        try {
            sHold.chose(f);
        } catch (Exception e) {
            // the read failed: the value held before stays
        }
    }

    /** Right after a user switch the vendor links to a held setting (rainbow reduction, tone mapping): its check now. */
    public static int after(PictureHold.Field f) {
        if (f == null) return PictureHold.SKIPPED;
        try {
            return sHold.check(f);
        } catch (Exception e) {
            return PictureHold.FAILED;
        }
    }
}
