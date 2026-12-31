// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.aipq.PictureHold;
import org.lumen.aipq.ThreeDBlack;
import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures.Note;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.ThreeDMode;
import org.lumen.projector.display.Mt9681Stereo;
import org.lumen.projector.display.StereoRun;
import org.lumen.projector.picture.IrisLooks;
import org.lumen.projector.picture.PictureHoldTable;
import org.lumen.projector.picture.PictureHolds;
import org.lumen.projector.picture.PictureSequences;

import java.util.List;
import java.util.function.Supplier;

/**
 * 3D, the last row of the stock's picture page, in the modes of this model's stock tree and behind the stock refusal list ({@link Mt9681Stereo}), and Lumen's options under
 * it: DBLE, the original frame rate and the rainbow reduction off while 3D is on, given back after it. Each is off as the stock is.
 */
final class Mt9681StereoRows extends Mt9681Rows implements Mt9681Stereo.Rows {
    private final StereoRun stereo;

    Mt9681StereoRows(RowsEnv env) {
        super(env);
        stereo = new StereoRun(new Mt9681Stereo(env.threeD, env.halThread, host, this));
        List<String> modes = env.menu.threeD;
        row(FeatureId.PICTURE_3D, word -> modes.contains(word) ? ThreeDMode.of(word) : null).writes(this::choose);
        offIn3d(FeatureId.PICTURE_DBLE_OFF_3D, PictureHolds::threeD);
        toggle(FeatureId.PICTURE_NATIVE_FPS_OFF_3D)
                .reads(() -> PictureHolds.frame3d().on())
                .sends(want -> PictureHolds.frame3d().option(want));
        offIn3d(FeatureId.PICTURE_ANTI_RBE_OFF_3D, PictureHolds::rbe3d);
    }

    /** An option that acts at once when 3D is on already. */
    private void offIn3d(FeatureId f, Supplier<ThreeDBlack> option) {
        toggle(f).reads(() -> option.get().on()).sends(want -> {
            boolean kept = option.get().option(want);
            if (kept && want) look(Mt9681Stereo.read(env.threeD));
            return kept;
        });
    }

    /** The mode read back (24 / 25), also after a pick; one outside of this model's options leaves the list open, so that Off can be chosen. */
    @Override public void readRows(MenuState.Builder b) {
        if (!has(FeatureId.PICTURE_3D)) return;
        ThreeDMode now = Mt9681Stereo.read(env.threeD);
        if (now != null) b.put(FeatureId.PICTURE_3D, env.menu.threeD.contains(now.token) ? now.token : "");
        super.readRows(b);
        stereo.seen(now);
    }

    /** Stock PictureRepository.setImage3D. What was sent is read back later ({@link Mt9681Features}), so there is no state in the answer. */
    private Result choose(ThreeDMode want) throws Exception {
        String no = stereo.set(want);
        if (no == null) return Result.done(null);
        if (StereoRun.NOT_TAKEN.equals(no)) return Result.failed(null);
        return Result.refusedWith(Note.titledBy(Mt9681Stereo.TITLE, no), env.now.get());
    }

    // ------------------------------------------------------------------ Mt9681Stereo.Rows

    private boolean frameOff() { return has(FeatureId.PICTURE_NATIVE_FPS_OFF_3D) && PictureHolds.frame3d().on(); }

    /** The vendor starts no 3D on the timing of the original frame, so with the option on that goes off first (motion compensation Off). */
    @Override public boolean clear() { return !frameOff() || PictureHolds.frame3d().before3d(PictureSequences.frame3d(picture)) != PictureHold.FAILED; }

    @Override public void back() { if (frameOff()) look(Mt9681Stereo.read(env.threeD)); }

    /**
     * What the options do about the 3D that was read now: DBLE first, then the rainbow reduction, then the original frame. An open menu reads again after a write. An iris that
     * waited for the end of 3D moves.
     */
    @Override public void look(ThreeDMode now) {
        int black = PictureHoldTable.look(now, picture, env.threeD);
        int rainbow = PictureHoldTable.lookRbe(now, picture, env.threeD);
        int frame = PictureHoldTable.lookFrame(now, picture);
        if (black == PictureHold.WRITTEN || rainbow == PictureHold.WRITTEN || frame == PictureHold.WRITTEN) host.menuChanged();
        if (now == ThreeDMode.OFF) IrisLooks.free();
    }
}
