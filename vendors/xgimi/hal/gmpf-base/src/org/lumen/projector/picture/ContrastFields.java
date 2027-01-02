// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.picture;

import org.lumen.aipq.DynamicBlack;
import org.lumen.aipq.PictureHold;
import org.lumen.aipq.ThreeDBlack;
import org.lumen.aipq.ThreeDOriginalFrame;
import org.lumen.projector.hal.Gmpf2Base;
import org.lumen.projector.hal.GmpfBase;
import org.lumen.projector.hal.Mode3D;

import java.util.ArrayList;
import java.util.List;

/**
 * The one table of the user's option "Same contrast and DBLE everywhere" (engine org.lumen.aipq.PictureHold) on every
 * gmpf projector: the Z9X, the RS 20 line, the Z9X HB and the Play 6. One row per held setting: the stock calls of its
 * row by method name (each projector's code table gives the number; a projector without both calls has no such row),
 * the values that row writes (the level is the value) and the setting's name in the hold's store. Stock facts
 * (vendors/xgimi/stock-settings/pq_hold.tsv, the parity report rows 24-27):
 *   AI contrast       getAIContrastStatus / toggleAIContrast (Z9X IGmpf2 287 / 288): 0, 1. Not on the HB or Play 6.
 *   dynamic black     getDynamicBlackType / setDynamicBlackType (Z9X IGmpf2 29 / 31, HB DisplayManager 174 / 172):
 *                     0, 1; on the T10, whose stock has levels, with getDynamicBlackLevel / setDynamicBlackLevel: 1 to 3.
 *                     Not on the Play 6 and the two Z6X of the HB line.
 *   local contrast    getUcdLevel / setUcdLevel (IGmpf 651 / 655, HB GmTvManager 49 / 45): 0 off, 1 low, 2 medium,
 *                     3 high.
 *   dynamic contrast  getTvDynamicContrastEnable / setTvDynamicContrastEnable (Z9X IGmpf2 328 / 329, HB GmTvManager
 *                     114 / 113, Play 6 IGmpf2 230 / 231, 225 / 226 on its v1.1.67 vendor): 0, 1.
 * The vendor keeps each of them per window-input-mode-videotype key (Z9X, RS 20, HB xgimipq.db settings_field_info row
 * 5) or per input (Play 6 libxgimi groupDb "tv_ucd", "tv_dynamic_contrast_enable"), so a picture mode, signal or input
 * change loads another value. A row is written only with SDR or HDR10 on screen (getHdrType 0 / 1: Dolby Vision, HLG,
 * HDR10+ and HDR Vivid stay with the vendor) and in a picture mode where the family's stock lets its row write
 * ({@link Modes}, the family's ContrastModes). The dynamic black is also the one of the option Turn off DBLE in 3D
 * ({@link #dble3d}, engine org.lumen.aipq.ThreeDBlack); next to it the hold never writes it while 3D is on or Lumen owes
 * it back. Plain Java over the shared clients, on the caller's HAL thread.
 */
public final class ContrastFields {
    private ContrastFields() {}

    /** The held settings' names (their store keys). */
    public static final String AI = "ai_contrast", BLACK = "dynamic_black", LOCAL = "local_contrast",
            DYNAMIC = "dynamic_contrast";

    /** Where the family's stock lets the setting's own row write, by the raw picture mode (getPictureMode). */
    public interface Modes { boolean writable(String field, int pictureMode); }

    private interface Has { boolean has(GmpfBase<?> g, Gmpf2Base<?> g2); }

    private interface Get { int get(GmpfBase<?> g, Gmpf2Base<?> g2) throws Exception; }

    private interface Set { void set(GmpfBase<?> g, Gmpf2Base<?> g2, int v) throws Exception; }

    /** One row of the table: the setting, whether the projector has its calls, the calls, the values its row writes. */
    private static final class Row {
        final String name;
        final boolean second;
        final Has has;
        final Get get;
        final Set set;
        final int[] values;

        Row(String name, boolean second, Has has, Get get, Set set, int... values) {
            this.name = name;
            this.second = second;
            this.has = has;
            this.get = get;
            this.set = set;
            this.values = values;
        }
    }

    /** The table, in the order of the MT9681 adapter's (AI, dynamic black, local, dynamic); second = an IGmpf2 call. */
    private static final Row[] ROWS = {
            new Row(AI, true, (g, g2) -> g2.hasAiContrast(), (g, g2) -> g2.getAiContrast() ? 1 : 0,
                    (g, g2, v) -> g2.setAiContrast(v == 1), 0, 1),
            new Row(BLACK, true, (g, g2) -> g2.hasDynamicBlack(), (g, g2) -> g2.getDynamicBlack() ? 1 : 0,
                    (g, g2, v) -> g2.setDynamicBlack(v == 1), 0, 1),
            new Row(LOCAL, false, (g, g2) -> g.hasLocalContrast(), (g, g2) -> g.getLocalContrast(),
                    (g, g2, v) -> g.setLocalContrast(v), 0, 1, 2, 3),
            new Row(DYNAMIC, true, (g, g2) -> g2.hasDynamicContrast(), (g, g2) -> g2.getDynamicContrast() ? 1 : 0,
                    (g, g2, v) -> g2.setDynamicContrast(v == 1), 0, 1),
    };

    /** SDR or HDR10 on screen (getHdrType): the signals the hold writes in. */
    static boolean video(int hdrType) {
        return hdrType == GmpfBase.HDR_SDR || hdrType == GmpfBase.HDR_HDR10;
    }

    /** This projector's table on its clients (g2 null: no IGmpf2 rows): one field per row it has the calls of. */
    public static PictureHold.Field[] table(GmpfBase<?> g, Gmpf2Base<?> g2, Modes modes) {
        List<PictureHold.Field> t = new ArrayList<>();
        if (g == null) return new PictureHold.Field[0];
        for (Row r : ROWS) {
            if (r.second && g2 == null || !r.has.has(g, g2)) continue;
            PictureHold.Gate gate = () -> video(g.getHdrType()) && modes.writable(r.name, g.getPictureModeRaw());
            PictureHold.Part value = new PictureHold.Part(() -> r.get.get(g, g2), v -> r.set.set(g, g2, v), r.values);
            boolean level = BLACK.equals(r.name) && g2.hasDynamicBlackLevel();
            t.add(level ? new PictureHold.Field(r.name, gate, value, level(g2)) : new PictureHold.Field(r.name, gate, value));
        }
        return t.toArray(new PictureHold.Field[0]);
    }

    /** The level of the dynamic black beside its switch, low for a value that is none. */
    private static PictureHold.Part level(Gmpf2Base<?> g2) {
        return new PictureHold.Part(() -> {
            int now = g2.getDynamicBlackLevel();
            return DynamicBlack.isLevel(now) ? now : DynamicBlack.LOW;
        }, g2::setDynamicBlackLevel, DynamicBlack.LOW, DynamicBlack.MEDIUM, DynamicBlack.HIGH);
    }

    /** The field {@code name} of this projector's table, null where it has no such row. */
    public static PictureHold.Field field(String name, GmpfBase<?> g, Gmpf2Base<?> g2, Modes modes) {
        for (PictureHold.Field f : table(g, g2, modes)) if (f.name.equals(name)) return f;
        return null;
    }

    /**
     * The table of Same contrast and DBLE everywhere next to Turn off DBLE in 3D ({@code t}): the dynamic black never
     * written while 3D is on or Lumen owes it back (ThreeDBlack.held).
     */
    public static PictureHold.Field[] table(GmpfBase<?> g, Gmpf2Base<?> g2, Modes modes, ThreeDBlack t) {
        PictureHold.Field[] f = table(g, g2, modes);
        for (int i = 0; i < f.length; i++) if (f[i].name.equals(BLACK)) f[i] = t.held(dble3d(f[i], g));
        return f;
    }

    /** The field {@code name} of the table next to Turn off DBLE in 3D, null where this projector has no such row. */
    public static PictureHold.Field field(String name, GmpfBase<?> g, Gmpf2Base<?> g2, Modes modes, ThreeDBlack t) {
        for (PictureHold.Field f : table(g, g2, modes, t)) if (f.name.equals(name)) return f;
        return null;
    }

    /**
     * The dynamic black of Turn off DBLE in 3D: the row's own field, the 3D read (getCurrent3DFormat not off: any 3D;
     * no call on a projector without the 3D calls) and the key the vendor keeps it under (getCurrentInputSource,
     * getPictureMode, getHdrType); null where this projector has no dynamic black row.
     */
    public static ThreeDBlack.Setting dble3d(GmpfBase<?> g, Gmpf2Base<?> g2, Modes modes) {
        PictureHold.Field f = field(BLACK, g, g2, modes);
        return f == null ? null : dble3d(f, g);
    }

    /** The original frame rate row's values (the professional page's switch): on, off. */
    static final int FRAME_ON = 1, FRAME_OFF = 0;

    /**
     * The original frame rate of Turn off Original frame rate in 3D (org.lumen.aipq.ThreeDOriginalFrame): the switch of
     * the professional page, getFDBoostStatus / toggleFDBoost (Z9X IGmpf2 283 / 284), on 1, off 0, the row's own call
     * both ways; {@code ultra120} the stock refusal of switching it on besides 3D (Ultra 120 Hz on, the family's read).
     * Null where this projector lacks the two calls (the Z9X HB, the Play 6).
     */
    public static ThreeDOriginalFrame.Frame frame3d(Gmpf2Base<?> g2, PictureHold.Gate ultra120) {
        if (g2 == null || !g2.hasNativeFrameRate()) return null;
        return new ThreeDOriginalFrame.Frame(() -> g2.getNativeFrameRate() ? FRAME_ON : FRAME_OFF,
                v -> g2.setNativeFrameRate(v == FRAME_ON), FRAME_OFF, FRAME_ON, ultra120);
    }

    private static ThreeDBlack.Setting dble3d(PictureHold.Field black, GmpfBase<?> g) {
        return new ThreeDBlack.Setting(black, () -> g.getCurrent3DFormat() != Mode3D.OFF.wire, g::getCurrentInputSource,
                g::getPictureModeRaw, g::getHdrType);
    }

    /**
     * The rows without a vendor (their names and parts, no calls): the option's row stores and forgets with these on
     * the main thread; a check never runs on them.
     */
    public static PictureHold.Field[] shapes() {
        PictureHold.Field[] t = new PictureHold.Field[ROWS.length];
        for (int i = 0; i < ROWS.length; i++) {
            t[i] = new PictureHold.Field(ROWS[i].name, () -> false, new PictureHold.Part(null, null, ROWS[i].values));
        }
        return t;
    }
}
