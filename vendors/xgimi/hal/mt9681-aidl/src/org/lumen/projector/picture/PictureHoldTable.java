// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.picture;

import org.lumen.aipq.PictureHold;
import org.lumen.aipq.ThreeDBlack;
import org.lumen.menu.FeatureId;
import org.lumen.menu.ThreeDMode;
import org.lumen.projector.display.ThreeDHal;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * The family's table of the user's option Same contrast and DBLE everywhere (PictureHolds, engine org.lumen.aipq.PictureHold):
 * one field per held setting whose row this model offers, over the stock calls of that row and the values it writes
 * (the list is in PictureHolds). The dynamic black is also the one of the option Turn off DBLE in 3D (engine
 * org.lumen.aipq.ThreeDBlack, {@link #look}); the hold leaves it alone while 3D is on or Lumen owes it back. The same
 * engine turns off the rainbow reduction in 3D ({@link #rbe3d}, {@link #lookRbe}). Plain Java, the calls on the caller's
 * HAL thread.
 */
public final class PictureHoldTable {
    private PictureHoldTable() {}

    public static PictureHold.Field ai(PictureHal p, ProPictureHal pro) {
        return PictureHolds.ai(pro::hdrType, p::aiContrast, v -> p.aiContrastSet(v == PictureHal.ON));
    }

    private static final int[] PAGE_LEVELS = {PicturePageHal.DYNAMIC_BLACK_LOW, PicturePageHal.DYNAMIC_BLACK_HIGH},
            STEP_LEVELS = {PicturePageHal.DYNAMIC_BLACK_LOW, PicturePageHal.DYNAMIC_BLACK_MEDIUM, PicturePageHal.DYNAMIC_BLACK_HIGH};

    /** The dynamic black level as stock shows it: one of its {@code levels}, low for anything else. */
    static int levelShown(int read, int[] levels) {
        for (int l : levels) if (l == read) return l;
        return PicturePageHal.DYNAMIC_BLACK_LOW;
    }

    /** {@code levels}: those of the row, null without one. */
    static PictureHold.Field dble(PicturePageHal h, ProPictureHal pro, int[] levels) {
        PictureHold.Gate gate = () -> PictureHolds.video(pro.hdrType()) && PicturePageSequences.dynamicBlackAllowed(h.pictureMode());
        PictureHold.Part sw = new PictureHold.Part(h::dynamicBlack, v -> PicturePageSequences.dynamicBlackSet(h, v == 1), 0, 1);
        if (levels == null) return new PictureHold.Field(PictureHolds.BLACK, gate, sw);
        return new PictureHold.Field(PictureHolds.BLACK, gate, sw, new PictureHold.Part(() -> levelShown(h.dynamicBlackLevel(), levels),
                h::dynamicBlackLevelSet, levels));
    }

    public static PictureHold.Field local(ProPictureHal pro) {
        return new PictureHold.Field(PictureHolds.LOCAL, () -> PictureHolds.video(pro.hdrType()),
                new PictureHold.Part(pro::localContrast, pro::localContrastSet, 0, 1, 2, 3));
    }

    public static PictureHold.Field dynamic(PicturePageHal h, ProPictureHal pro) {
        return new PictureHold.Field(PictureHolds.DYNAMIC, () -> PictureHolds.video(pro.hdrType()),
                new PictureHold.Part(() -> h.dynamicContrast() ? 1 : 0, v -> h.dynamicContrastSet(v == 1), 0, 1));
    }

    /** This model's dynamic black as its stock row writes it (with its level where the page has it), null where it has none. */
    static PictureHold.Field dble(PicturePageHal h, ProPictureHal pro) {
        Set<FeatureId> rows = PictureHolds.rows();
        if (h == null || pro == null || !rows.contains(FeatureId.PICTURE_DYNAMIC_BLACK) && !rows.contains(FeatureId.PICTURE_DB_SWITCH)) {
            return null;
        }
        return dble(h, pro, rows.contains(FeatureId.PICTURE_DB_LEVEL) ? PAGE_LEVELS : rows.contains(FeatureId.PICTURE_DYNAMIC_BLACK_LEVEL) ? STEP_LEVELS : null);
    }

    /**
     * The dynamic black of Turn off DBLE in 3D: the row's field, the 3D read (DisplayManager 24 not 1: any 3D) and the
     * key the vendor keeps it under (GmTvManager 4 input, 34 picture mode, 78 video type); null on a model without the
     * dynamic black or the 3D row.
     */
    static ThreeDBlack.Setting dble3d(PicturePageHal h, ProPictureHal pro, ThreeDHal td) {
        PictureHold.Field f = dble(h, pro);
        if (f == null || td == null || !PictureHolds.rows().contains(FeatureId.PICTURE_3D)) return null;
        return new ThreeDBlack.Setting(f, () -> td.format3d() != ThreeDHal.FORMAT_OFF, td::currentInputSource, h::pictureMode,
                pro::hdrType);
    }

    /**
     * The rainbow reduction switch as Lumen's row writes it (PictureSequences.antiRbeSet: 205, then 203 read), with the
     * colour temperature kept where the model has its row and the picture mode lets it be written (the vendor puts it
     * back to standard). True when the switch reads {@code on} after.
     */
    public static boolean antiRbeWrite(PicturePageHal h, PictureHal p, ProPictureHal pro, boolean on) throws Exception {
        boolean[] now = {false};
        VendorSideEffects.Action rbe = () -> now[0] = PictureSequences.antiRbeSet(p, on);
        if (pro != null && PictureHolds.rows().contains(FeatureId.PICTURE_COLOR_TEMP)
                && ProPictureSequences.colorTempAllowed(h.pictureMode())) {
            VendorSideEffects.across(pro::lightMode, pro::lightModeSet, rbe);            // the vendor resets it
        } else {
            rbe.run();
        }
        return now[0];
    }

    /**
     * The rainbow reduction switch of Turn off rainbow reduction in 3D: {@link #antiRbeWrite}, and the dynamic black
     * kept through it where the model has its switch and stock lets it be written (the vendor link xgimipq.db
     * settings_t_chain 31 / 32, rainbow_reduction_status -> dynamic_black_sw, moves it; Lumen only borrows the rainbow
     * reduction, so the user's DBLE and Turn off DBLE in 3D are not moved by it).
     */
    private static void antiRbeBorrow(PicturePageHal h, PictureHal p, ProPictureHal pro, boolean on) throws Exception {
        VendorSideEffects.Action rbe = () -> antiRbeWrite(h, p, pro, on);
        if (dble(h, pro) == null || !PictureHolds.video(pro.hdrType()) || !PicturePageSequences.dynamicBlackAllowed(h.pictureMode())) {
            rbe.run();
            return;
        }
        int black = h.dynamicBlack();
        if (black != 0 && black != 1) {                                 // a value the stock switch never writes: left alone
            rbe.run();
            return;
        }
        VendorSideEffects.across(h::dynamicBlack, v -> PicturePageSequences.dynamicBlackSet(h, v == 1), rbe);
    }

    /**
     * The rainbow reduction of Turn off rainbow reduction in 3D: its switch ({@link #antiRbeBorrow}) and, where the model
     * has the mode row (TITAN), the mode (DisplayManager 204 / 206: standard, enhanced), the 3D read (DisplayManager 24
     * not 1: any 3D), no key (xgimipq.db keeps rainbow_reduction_status outside settings_field_info: one value for every
     * input, picture mode and video type); null on a model without the rainbow reduction or the 3D row.
     */
    public static ThreeDBlack.Setting rbe3d(PicturePageHal h, PictureHal p, ProPictureHal pro, ThreeDHal td) {
        Set<FeatureId> rows = PictureHolds.rows();
        if (h == null || p == null || td == null || !rows.contains(FeatureId.PICTURE_ANTI_RBE)
                || !rows.contains(FeatureId.PICTURE_3D)) {
            return null;
        }
        PictureHold.Part sw = new PictureHold.Part(p::antiRbe, v -> antiRbeBorrow(h, p, pro, v == PictureHal.ON), 0, PictureHal.ON);
        PictureHold.Field f = !rows.contains(FeatureId.PICTURE_ANTI_RBE_MODE)
                ? new PictureHold.Field(RBE, () -> true, sw)
                : new PictureHold.Field(RBE, () -> true, sw, new PictureHold.Part(p::antiRbeMode, p::antiRbeModeSet,
                        PictureHal.RBE_STANDARD, PictureHal.RBE_ENHANCED));
        return new ThreeDBlack.Setting(f, () -> td.format3d() != ThreeDHal.FORMAT_OFF);
    }

    /** The name of the rainbow reduction in the engine (not a held setting of Same contrast and DBLE everywhere). */
    static final String RBE = "rainbow_reduction";

    /** HAL thread: the 3D read now ({@code m}, null when unread) for Turn off rainbow reduction in 3D; the engine's answer. */
    public static int lookRbe(ThreeDMode m, PicturePageHal h, PictureHal p, ProPictureHal pro, ThreeDHal td) {
        ThreeDBlack.Setting r = rbe3d(h, p, pro, td);
        return m == null || r == null ? PictureHold.SKIPPED : PictureHolds.rbe3d().look(m.glasses(), r);
    }

    /** The dynamic black of Same contrast and DBLE everywhere: never written while 3D is on or Lumen owes it back. */
    public static PictureHold.Field black(PicturePageHal h, ProPictureHal pro, ThreeDHal td) {
        ThreeDBlack.Setting d = dble3d(h, pro, td);
        return d != null ? PictureHolds.threeD().held(d) : dble(h, pro);
    }

    /** HAL thread: the 3D read now ({@code m}, null when unread) for Turn off DBLE in 3D; the engine's answer. */
    public static int look(ThreeDMode m, PicturePageHal h, ProPictureHal pro, ThreeDHal td) {
        ThreeDBlack.Setting d = dble3d(h, pro, td);
        return m == null || d == null ? PictureHold.SKIPPED : PictureHolds.threeD().look(m.glasses(), d);
    }

    /**
     * HAL thread: the 3D read now ({@code m}, null when unread) for Turn off Original frame rate in 3D: with 3D off, the
     * original frame Lumen owes given back on the motion compensation row (PictureSequences.frame3d); the engine's answer.
     */
    public static int lookFrame(ThreeDMode m, PictureHal p) {
        return p == null ? PictureHold.SKIPPED : PictureHolds.frame3d().look(m == null ? null : m.on(), PictureSequences.frame3d(p));
    }

    /**
     * The picture is the vendor's while IMAX Enhanced is on (picture mode 2): stock libxgimi ImaxScene.switchDisplayImax
     * saves the contrast enhance level, the light adaptation (AL) and the colour space mode, turns them off for the IMAX
     * cube and puts the saved values back only when IMAX goes off; stock newsettings hides the contrast rows there
     * (SettingMutexManager imaxRunning). A held value written back over IMAX (a picture mode event, the signal, the
     * checks after a menu write) gave the IMAX picture the contrast processing it had turned off: colour blotches and
     * banding until IMAX was turned off and on (beta34, X50 Ultra). The held values come back when IMAX goes off.
     */
    static PictureHold.Gate notImax(PicturePageHal h) {
        int[] mode = {Integer.MIN_VALUE};                       // read once per table (one check)
        return () -> {
            if (mode[0] == Integer.MIN_VALUE) mode[0] = h.pictureMode();
            return mode[0] != ProPictureSequences.MODE_IMAX;
        };
    }

    /** This model's table: one field per held setting whose row it offers, none of them written over IMAX Enhanced. */
    public static PictureHold.Field[] table(PicturePageHal h, PictureHal p, ProPictureHal pro, ThreeDHal td) {
        Set<FeatureId> rows = PictureHolds.rows();
        List<PictureHold.Field> t = new ArrayList<>();
        if (h == null || pro == null) return new PictureHold.Field[0];
        if (p != null && rows.contains(FeatureId.PICTURE_AI_CONTRAST)) t.add(ai(p, pro));
        PictureHold.Field b = black(h, pro, td);
        if (b != null) t.add(b);
        if (rows.contains(FeatureId.PICTURE_LOCAL_CONTRAST)) t.add(local(pro));
        if (rows.contains(FeatureId.PICTURE_DYNAMIC_CONTRAST)) t.add(dynamic(h, pro));
        PictureHold.Gate imax = notImax(h);
        for (int i = 0; i < t.size(); i++) t.set(i, t.get(i).and(imax));
        return t.toArray(new PictureHold.Field[0]);
    }
}
