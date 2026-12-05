// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import org.lumen.aipq.PictureHold;
import org.lumen.aipq.ThreeDBlack;
import org.lumen.menu.FeatureId;
import org.lumen.menu.ThreeDMode;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * The X50 family's table of the user's option Same contrast and DBLE everywhere (PictureHolds, engine org.lumen.aipq.PictureHold):
 * one field per held setting whose row this model offers, over the stock calls of that row and the values it writes
 * (the list is in PictureHolds). The dynamic black is also the one of the option Turn off DBLE in 3D (engine
 * org.lumen.aipq.ThreeDBlack, {@link #look}); the hold leaves it alone while 3D is on or Lumen owes it back. Plain
 * Java, the calls on the caller's HAL thread.
 */
final class PictureHoldTable {
    private PictureHoldTable() {}

    static PictureHold.Field ai(PictureHal p, ProPictureHal pro) {
        return PictureHolds.ai(pro::hdrType, p::aiContrast, v -> p.aiContrastSet(v == PictureHal.ON));
    }

    /** The dynamic black level as stock shows it: high for 3, low for anything else. */
    static int levelShown(int read) {
        return read == Hal.DYNAMIC_BLACK_HIGH ? Hal.DYNAMIC_BLACK_HIGH : Hal.DYNAMIC_BLACK_LOW;
    }

    static PictureHold.Field dble(Hal h, ProPictureHal pro, boolean level) {
        PictureHold.Gate gate = () -> PictureHolds.video(pro.hdrType()) && Sequences.dynamicBlackAllowed(h.pictureMode());
        PictureHold.Part sw = new PictureHold.Part(h::dynamicBlack, v -> Sequences.dynamicBlackSet(h, v == 1), 0, 1);
        if (!level) return new PictureHold.Field(PictureHolds.BLACK, gate, sw);
        return new PictureHold.Field(PictureHolds.BLACK, gate, sw, new PictureHold.Part(() -> levelShown(h.dynamicBlackLevel()),
                h::dynamicBlackLevelSet, Hal.DYNAMIC_BLACK_LOW, Hal.DYNAMIC_BLACK_HIGH));
    }

    static PictureHold.Field local(ProPictureHal pro) {
        return new PictureHold.Field(PictureHolds.LOCAL, () -> PictureHolds.video(pro.hdrType()),
                new PictureHold.Part(pro::localContrast, pro::localContrastSet, 0, 1, 2, 3));
    }

    static PictureHold.Field dynamic(Hal h, ProPictureHal pro) {
        return new PictureHold.Field(PictureHolds.DYNAMIC, () -> PictureHolds.video(pro.hdrType()),
                new PictureHold.Part(() -> h.dynamicContrast() ? 1 : 0, v -> h.dynamicContrastSet(v == 1), 0, 1));
    }

    /** This model's dynamic black as its stock row writes it (with its level where the page has it), null where it has none. */
    static PictureHold.Field dble(Hal h, ProPictureHal pro) {
        Set<FeatureId> rows = PictureHolds.rows();
        if (h == null || pro == null || !rows.contains(FeatureId.PICTURE_DYNAMIC_BLACK) && !rows.contains(FeatureId.PICTURE_DB_SWITCH)) {
            return null;
        }
        return dble(h, pro, rows.contains(FeatureId.PICTURE_DB_LEVEL));
    }

    /**
     * The dynamic black of Turn off DBLE in 3D: the row's field, the 3D read (DisplayManager 24 not 1: any 3D) and the
     * key the vendor keeps it under (GmTvManager 4 input, 34 picture mode, 78 video type); null on a model without the
     * dynamic black or the 3D row.
     */
    static ThreeDBlack.Dble dble3d(Hal h, ProPictureHal pro, ThreeDHal td) {
        PictureHold.Field f = dble(h, pro);
        if (f == null || td == null || !PictureHolds.rows().contains(FeatureId.PICTURE_3D)) return null;
        return new ThreeDBlack.Dble(f, () -> td.format3d() != ThreeDHal.FORMAT_OFF, td::currentInputSource, h::pictureMode,
                pro::hdrType);
    }

    /** The dynamic black of Same contrast and DBLE everywhere: never written while 3D is on or Lumen owes it back. */
    static PictureHold.Field black(Hal h, ProPictureHal pro, ThreeDHal td) {
        ThreeDBlack.Dble d = dble3d(h, pro, td);
        return d != null ? PictureHolds.threeD().held(d) : dble(h, pro);
    }

    /** HAL thread: the 3D read now ({@code m}, null when unread) for Turn off DBLE in 3D; the engine's answer. */
    static int look(ThreeDMode m, Hal h, ProPictureHal pro, ThreeDHal td) {
        ThreeDBlack.Dble d = dble3d(h, pro, td);
        return m == null || d == null ? PictureHold.SKIPPED : PictureHolds.threeD().look(m.glasses(), d);
    }

    /**
     * HAL thread: the 3D read now ({@code m}, null when unread) for Turn off Original frame rate in 3D: with 3D off, the
     * original frame Lumen owes given back on the motion compensation row (PictureSequences.frame3d); the engine's answer.
     */
    static int lookFrame(ThreeDMode m, PictureHal p) {
        return p == null ? PictureHold.SKIPPED : PictureHolds.frame3d().look(m == null ? null : m.on(), PictureSequences.frame3d(p));
    }

    /** This model's table: one field per held setting whose row it offers. */
    static PictureHold.Field[] table(Hal h, PictureHal p, ProPictureHal pro, ThreeDHal td) {
        Set<FeatureId> rows = PictureHolds.rows();
        List<PictureHold.Field> t = new ArrayList<>();
        if (h == null || pro == null) return new PictureHold.Field[0];
        if (p != null && rows.contains(FeatureId.PICTURE_AI_CONTRAST)) t.add(ai(p, pro));
        PictureHold.Field b = black(h, pro, td);
        if (b != null) t.add(b);
        if (rows.contains(FeatureId.PICTURE_LOCAL_CONTRAST)) t.add(local(pro));
        if (rows.contains(FeatureId.PICTURE_DYNAMIC_CONTRAST)) t.add(dynamic(h, pro));
        return t.toArray(new PictureHold.Field[0]);
    }
}
