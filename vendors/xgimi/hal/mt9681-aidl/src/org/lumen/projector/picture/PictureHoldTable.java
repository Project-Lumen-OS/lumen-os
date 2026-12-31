// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.picture;

import org.lumen.aipq.PictureHold;
import org.lumen.aipq.ThreeDBlack;
import org.lumen.menu.FeatureId;
import org.lumen.menu.ThreeDMode;
import org.lumen.projector.hal.StereoGmpf;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * The family's table of the user's option Same contrast and DBLE everywhere (PictureHolds, engine org.lumen.aipq.PictureHold):
 * one field per held setting whose row this model offers, over the stock calls of that row and the values it writes
 * (the list is in PictureHolds). The dynamic black is also the one of the option Turn off DBLE in 3D (engine
 * org.lumen.aipq.ThreeDBlack, {@link #look}) and of the add-ons that hold it off (modules.DbleSwitch); the hold leaves it alone while 3D is on, an
 * add-on holds it or Lumen owes it back. The same
 * engine turns off the rainbow reduction in 3D ({@link #rbe3d}, {@link #lookRbe}). Plain Java, the calls on the caller's
 * HAL thread.
 */
public final class PictureHoldTable {
    private PictureHoldTable() {}

    public static PictureHold.Field ai(PictureHal p) {
        return PictureHolds.ai(p::hdrType, p::aiContrast, v -> p.aiContrastSet(v == PictureHal.ON));
    }

    private static final int[] PAGE_LEVELS = {PictureHal.DYNAMIC_BLACK_LOW, PictureHal.DYNAMIC_BLACK_HIGH},
            STEP_LEVELS = {PictureHal.DYNAMIC_BLACK_LOW, PictureHal.DYNAMIC_BLACK_MEDIUM, PictureHal.DYNAMIC_BLACK_HIGH};

    /** The dynamic black level as stock shows it: one of its {@code levels}, low for anything else. */
    static int levelShown(int read, int[] levels) {
        for (int l : levels) if (l == read) return l;
        return PictureHal.DYNAMIC_BLACK_LOW;
    }

    /** The vendor of this model takes the dynamic black in the picture on screen: its format and its mode. */
    private static boolean blackTaken(PictureHal p) throws Exception {
        return PictureHolds.blackVideo(p.hdrType()) && PicturePageSequences.dynamicBlackAllowed(p.pictureMode());
    }

    /** {@code levels}: those of the row, null without one. */
    static PictureHold.Field dble(PictureHal p, int[] levels) {
        PictureHold.Gate gate = () -> blackTaken(p);
        PictureHold.Part sw = new PictureHold.Part(p::dynamicBlack, v -> PicturePageSequences.dynamicBlackSet(p, v == 1), 0, 1);
        if (levels == null) return new PictureHold.Field(PictureHolds.BLACK, gate, sw);
        return new PictureHold.Field(PictureHolds.BLACK, gate, sw, new PictureHold.Part(() -> levelShown(p.dynamicBlackLevel(), levels),
                p::dynamicBlackLevelSet, levels));
    }

    public static PictureHold.Field local(PictureHal p) {
        return new PictureHold.Field(PictureHolds.LOCAL, () -> PictureHolds.video(p.hdrType()),
                new PictureHold.Part(p::localContrast, p::localContrastSet, 0, 1, 2, 3));
    }

    public static PictureHold.Field dynamic(PictureHal p) {
        return new PictureHold.Field(PictureHolds.DYNAMIC, () -> PictureHolds.video(p.hdrType()),
                new PictureHold.Part(() -> p.dynamicContrast() ? 1 : 0, v -> p.dynamicContrastSet(v == 1), 0, 1));
    }

    /** This model's dynamic black as its stock row writes it (with its level where the page has it), null where it has none. */
    static PictureHold.Field dble(PictureHal p) {
        Set<FeatureId> rows = PictureHolds.rows();
        if (!rows.contains(FeatureId.PICTURE_DYNAMIC_BLACK) && !rows.contains(FeatureId.PICTURE_DB_SWITCH)) return null;
        return dble(p, rows.contains(FeatureId.PICTURE_DB_LEVEL) ? PAGE_LEVELS : rows.contains(FeatureId.PICTURE_DYNAMIC_BLACK_LEVEL) ? STEP_LEVELS : null);
    }

    private static boolean has3d() { return PictureHolds.rows().contains(FeatureId.PICTURE_3D); }

    /**
     * The dynamic black that Turn off DBLE in 3D and the add-ons borrow: the row's field, the 3D read (DisplayManager 24 not 1: any 3D, never on a
     * model without the 3D row) and the key the vendor keeps it under (GmTvManager 4 input, 34 picture mode, 78 video type); null on a model
     * without the dynamic black.
     */
    public static ThreeDBlack.Setting lentDble(PictureHal p, StereoGmpf td) {
        PictureHold.Field f = dble(p);
        return f == null ? null : new ThreeDBlack.Setting(f, () -> has3d() && td.format3d() != StereoGmpf.FORMAT_OFF, td::currentInputSource,
                p::pictureMode, p::hdrType);
    }

    /**
     * The rainbow reduction switch as Lumen's row writes it (PictureSequences.antiRbeSet: 205, then 203 read), with the
     * colour temperature kept where the model has its row and the picture mode lets it be written (the vendor puts it
     * back to standard). True when the switch reads {@code on} after.
     */
    public static boolean antiRbeWrite(PictureHal p, boolean on) throws Exception {
        boolean[] now = {false};
        VendorSideEffects.Action rbe = () -> now[0] = PictureSequences.antiRbeSet(p, on);
        if (PictureHolds.rows().contains(FeatureId.PICTURE_COLOR_TEMP)
                && ProPictureSequences.colorTempAllowed(p.pictureMode())) {
            VendorSideEffects.across(p::lightMode, p::lightModeSet, rbe);            // the vendor resets it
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
    private static void antiRbeBorrow(PictureHal p, boolean on) throws Exception {
        VendorSideEffects.Action rbe = () -> antiRbeWrite(p, on);
        if (dble(p) == null || !blackTaken(p)) {
            rbe.run();
            return;
        }
        int black = p.dynamicBlack();
        if (black != 0 && black != 1) {                                 // a value the stock switch never writes: left alone
            rbe.run();
            return;
        }
        VendorSideEffects.across(p::dynamicBlack, v -> PicturePageSequences.dynamicBlackSet(p, v == 1), rbe);
    }

    /**
     * The rainbow reduction of Turn off rainbow reduction in 3D: its switch ({@link #antiRbeBorrow}) and, where the model
     * has the mode row (TITAN), the mode (DisplayManager 204 / 206: standard, enhanced), the 3D read (DisplayManager 24
     * not 1: any 3D), no key (xgimipq.db keeps rainbow_reduction_status outside settings_field_info: one value for every
     * input, picture mode and video type); null on a model without the rainbow reduction or the 3D row.
     */
    public static ThreeDBlack.Setting rbe3d(PictureHal p, StereoGmpf td) {
        Set<FeatureId> rows = PictureHolds.rows();
        if (!rows.contains(FeatureId.PICTURE_ANTI_RBE) || !rows.contains(FeatureId.PICTURE_3D)) return null;
        PictureHold.Part sw = new PictureHold.Part(p::antiRbe, v -> antiRbeBorrow(p, v == PictureHal.ON), 0, PictureHal.ON);
        PictureHold.Field f = !rows.contains(FeatureId.PICTURE_ANTI_RBE_MODE)
                ? new PictureHold.Field(RBE, () -> true, sw)
                : new PictureHold.Field(RBE, () -> true, sw, new PictureHold.Part(p::antiRbeMode, p::antiRbeModeSet,
                        PictureHal.RBE_STANDARD, PictureHal.RBE_ENHANCED));
        return new ThreeDBlack.Setting(f, () -> td.format3d() != StereoGmpf.FORMAT_OFF);
    }

    /** The name of the rainbow reduction in the engine (not a held setting of Same contrast and DBLE everywhere). */
    static final String RBE = "rainbow_reduction";

    /** HAL thread: the 3D read now ({@code m}, null when unread) for Turn off rainbow reduction in 3D; the engine's answer. */
    public static int lookRbe(ThreeDMode m, PictureHal p, StereoGmpf td) {
        ThreeDBlack.Setting r = rbe3d(p, td);
        return m == null || r == null ? PictureHold.SKIPPED : PictureHolds.rbe3d().look(m.glasses(), r);
    }

    /** The dynamic black of Same contrast and DBLE everywhere: never written while 3D is on, an add-on holds it off or Lumen owes it back. */
    public static PictureHold.Field black(PictureHal p, StereoGmpf td) {
        ThreeDBlack.Setting d = lentDble(p, td);
        return d == null ? null : PictureHolds.threeD().held(d);
    }

    /**
     * HAL thread: the user has set the switch of the dynamic black, or the switch with its level. With Same contrast and DBLE everywhere on it is the
     * one held from now on, also while an add-on would have it off.
     */
    public static void blackChosen(PictureHal p, StereoGmpf td) {
        ThreeDBlack.Setting d = lentDble(p, td);
        if (d != null) PictureHolds.chose(PictureHolds.threeD().chosen(d));
    }

    /** HAL thread: the user has reset the dynamic black, in the picture on screen or {@code everywhere}: nothing of it is owed there any more. */
    public static void blackReset(PictureHal p, StereoGmpf td, boolean everywhere) {
        ThreeDBlack.Setting d = lentDble(p, td);
        if (everywhere) PictureHolds.threeD().choseEverywhere();
        else if (d != null) PictureHolds.threeD().chose(d);
    }

    /** HAL thread: the user has set the level alone ({@link ThreeDBlack#choseLevel}). While the switch is lent it is the one that comes back with it. */
    public static void blackLevelChosen(PictureHal p, StereoGmpf td) {
        ThreeDBlack.Setting d = lentDble(p, td);
        if (d != null) PictureHolds.threeD().choseLevel(d);
    }

    /**
     * HAL thread: the 3D read now ({@code m}, null when unread) for Turn off DBLE in 3D; the engine's answer. What an add-on has left owed on the
     * key on screen comes back here too, also on a model without 3D.
     */
    public static int look(ThreeDMode m, PictureHal p, StereoGmpf td) {
        ThreeDBlack.Setting d = lentDble(p, td);
        boolean stereo = has3d();
        return d == null || stereo && m == null ? PictureHold.SKIPPED : PictureHolds.threeD().look(stereo && m.glasses(), d);
    }

    /**
     * HAL thread: the 3D read now ({@code m}, null when unread) for Turn off Original frame rate in 3D: with 3D off, the
     * original frame Lumen owes given back on the motion compensation row (PictureSequences.frame3d); the engine's answer.
     */
    public static int lookFrame(ThreeDMode m, PictureHal p) {
        return PictureHolds.frame3d().look(m == null ? null : m.on(), PictureSequences.frame3d(p));
    }

    /**
     * The picture is the vendor's while IMAX Enhanced is on (picture mode 2): stock libxgimi ImaxScene.switchDisplayImax
     * saves the contrast enhance level, the light adaptation (AL) and the colour space mode, turns them off for the IMAX
     * cube and puts the saved values back only when IMAX goes off; stock newsettings hides the contrast rows there
     * (SettingMutexManager imaxRunning). A held value written back over IMAX (a picture mode event, the signal, the
     * checks after a menu write) gave the IMAX picture the contrast processing it had turned off: colour blotches and
     * banding until IMAX was turned off and on. The held values come back when IMAX goes off.
     */
    static PictureHold.Gate notImax(PictureHal p) {
        int[] mode = {Integer.MIN_VALUE};                       // read once per table (one check)
        return () -> {
            if (mode[0] == Integer.MIN_VALUE) mode[0] = p.pictureMode();
            return mode[0] != ProPictureSequences.MODE_IMAX;
        };
    }

    /** This model's table: one field per held setting whose row it offers, none of them written over IMAX Enhanced. */
    public static PictureHold.Field[] table(PictureHal p, StereoGmpf td) {
        Set<FeatureId> rows = PictureHolds.rows();
        List<PictureHold.Field> t = new ArrayList<>();
        if (rows.contains(FeatureId.PICTURE_AI_CONTRAST)) t.add(ai(p));
        PictureHold.Field b = black(p, td);
        if (b != null) t.add(b);
        if (rows.contains(FeatureId.PICTURE_LOCAL_CONTRAST)) t.add(local(p));
        if (rows.contains(FeatureId.PICTURE_DYNAMIC_CONTRAST)) t.add(dynamic(p));
        PictureHold.Gate imax = notImax(p);
        for (int i = 0; i < t.size(); i++) t.set(i, t.get(i).and(imax));
        return t.toArray(new PictureHold.Field[0]);
    }
}
