// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static org.lumen.projector.utils.KstFrames.isFullFrame;

import android.content.Context;
import android.util.Log;

import org.lumen.hdmiports.HdmiPorts;
import org.lumen.menu.FeatureId;
import org.lumen.menu.ProjectorFeatures.Note;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.ThreeDMode;
import org.lumen.projector.Hal;
import org.lumen.projector.Ui;
import org.lumen.projector.audio.PeqEngine;
import org.lumen.projector.display.HidlStereo;
import org.lumen.projector.display.StereoRun;
import org.lumen.projector.game.GameProfile;
import org.lumen.projector.game.GameSteps;
import org.lumen.projector.hal.ColorSpace;
import org.lumen.projector.hal.Gmpf2Client;
import org.lumen.projector.hal.GmpfClient;
import org.lumen.projector.hal.HdmiSignal;
import org.lumen.projector.hal.KstPoint;
import org.lumen.projector.hal.OutputTiming;
import org.lumen.projector.hal.OutputTimingInfo;
import org.lumen.projector.picture.ContrastHold;

import java.util.function.Consumer;

/**
 * What only the HIDL gmpf projectors (Z9X, RS 20, T10) have in the menu: 3D with the two options for it, Ultra 120 Hz, the
 * original frame rate, AI contrast, super resolution, the sound enhancement and the volume leveling; and their stock's own calls
 * around Boost, the colour space, the dynamic black and the restore of the picture.
 */
public final class HidlRows extends GmpfOwnRows {
    private final StereoRun stereo;

    private HidlRows(GmpfFeatures menu) {
        super(menu);
        stereo = new StereoRun(new HidlStereo(app));
    }

    /** The calls of the game mode of these projectors. */
    public static GameSteps gameSteps() { return HidlStock.STOCK.gameSteps(); }

    /** The menu of these projectors. */
    public static GmpfFeatures menu(Context c) { return new GmpfFeatures(c, HidlStock.STOCK, HidlRows::new); }

    /** Stock order: Dolby Vision, then 3D. */
    @Override Result beforeGame(GmpfClient g) throws Exception {
        if (g.getHdrType() == GmpfClient.HDR_DOLBY_VISION) return Result.refusedWith(Note.titledBy("panel_game_mode", "game_blocked_dv"), null);
        return threeD(g) ? Result.refusedWith(Note.titledBy("panel_game_mode", "panel_boost_3d"), null) : null;
    }

    /** This stock's rear switch ends the auto flip too, and the way to the ceiling switches the push-pull screen off. */
    @Override PlacementRows placement() { return new PlacementRows(PlacementRows.Question.FLIP_OR_CEILING, true, true); }

    /** The options for 3D have a row where the projector has the calls that they switch; no vendor call here. */
    @Override void read(Snapshot in, GmpfClient g, Gmpf2Client g2) {
        in.dbleOff3d = g2.hasDynamicBlack() ? ContrastHold.on3d() : null;
        in.nativeFpsOff3d = g2.hasNativeFrameRate() ? ContrastHold.onFrame3d() : null;
    }

    @Override boolean set(FeatureId f, String v, boolean confirmed, Consumer<Result> cb) {
        switch (f) {
            case PICTURE_3D: return stereo(f, v, cb);
            case SOUND_ENHANCEMENT: return enhancement(f, v, cb);
            default: break;
        }
        final boolean on = "on".equals(v);
        if (!on && !"off".equals(v)) return false;
        switch (f) {
            case PICTURE_DBLE_OFF_3D:
                menu.write(f, "dynamic black off in 3d " + v, (g, g2) -> stored(ContrastHold.option3d(on, g, g2)), cb);
                return true;
            case PICTURE_NATIVE_FPS_OFF_3D:
                menu.write(f, "original frame rate off in 3d " + v, (g, g2) -> stored(ContrastHold.optionFrame3d(on)), cb);
                return true;
            case PICTURE_AI_CONTRAST:
                menu.write(f, "ai contrast " + v, (g, g2) -> {
                    boolean yes = g2.setAiContrast(on);
                    ContrastHold.chose(ContrastHold.AI, g, g2);
                    return yes ? null : GmpfFeatures.SEE;
                }, in -> in.aiContrast != null && in.aiContrast == on, cb);
                return true;
            case PICTURE_SUPER_RES:
                menu.write(f, "super resolution " + v, (g, g2) -> g2.setSuperResolution(on) ? null : GmpfFeatures.SEE,
                        in -> in.superRes != null && in.superRes == on, cb);
                return true;
            case PICTURE_ULTRA120:
                menu.write(f, "ultra 120 hz " + v, (g, g2) -> ultra120(on, g), cb);
                return true;
            case PICTURE_NATIVE_FPS:
                menu.write(f, "original frame rate " + v, (g, g2) -> nativeFps(on, g, g2), cb);
                return true;
            case SOUND_LEVELING:
                prefs.edit().putBoolean(SoundProfiles.KEY_VOLUME_LEVELING, on).apply();
                menu.write(f, "volume leveling " + v, (g, g2) -> {
                    boolean yes = g.setVolumeBalance(on);
                    PeqEngine.afterVendorCall(g, "volume leveling " + on);
                    if (!yes) throw new IllegalStateException("the vendor said no");
                    return null;
                }, cb);
                return true;
            default:
                return false;
        }
    }

    private static Result stored(boolean yes) { return yes ? null : Result.failed(null); }

    private static boolean threeD(GmpfClient g) throws Exception { return g.getCurrent3DFormat() != 1 || g.is3DTo2DEnabled(); }

    /**
     * The vendor blacks the picture before 3D changes, so its values are read {@link StereoRun#SETTLE_MS} later, and the HAL
     * thread is free until then. That read starts the watch for the end of the video.
     */
    private boolean stereo(FeatureId f, String v, Consumer<Result> cb) {
        ThreeDMode m = ThreeDMode.of(v);
        if (m == null) return false;
        GmpfFeatures.Write w = (g, g2) -> {
            String no = stereo.set(m);
            return no == null ? null : Result.refusedWith(Note.titledBy("panel_3d", StereoRun.NOT_TAKEN.equals(no) ? "panel_3d_not_now" : no), null);
        };
        Hal.query((g, g2) -> new Result[] {menu.send(f, "3d " + m.token, w, g, g2)},
                sent -> Ui.main().postDelayed(() -> Hal.query((g, g2) -> {
                    Snapshot in = menu.readNow(g, g2);
                    stereo.seen(ThreeDMode.read(in.format3d, in.to2d));
                    return in;
                }, in -> menu.answer(sent == null ? Result.failed(null) : sent[0], in, cb)), StereoRun.SETTLE_MS));
        return true;
    }

    /** The output at 120 Hz, never in 3D or with a fast HDMI signal; the vendor may take it later, so its state is read after. */
    private Result ultra120(boolean on, GmpfClient g) throws Exception {
        if (on) {
            if (threeD(g)) return refused("panel_ultra120_3d");
            Result no = fastInput(g);
            if (no != null) return no;
        }
        if (!g.setOutputTiming(on ? OutputTiming.ULTRA_120_ON : OutputTiming.ULTRA_120_OFF)) return refused("panel_ultra120_refused");
        boolean now = on;
        try {
            OutputTimingInfo t = g.getOutputTimingInfo();
            if (t != null) now = t.isUltra120();
        } catch (Exception e) {
            Log.d(TAG, "output timing: " + e);
        }
        prefs.edit().putBoolean(QuickPanel.KEY_ULTRA_120, now).apply();
        return null;
    }

    /** Not beside Ultra 120 Hz and not in 3D; the stock switches Ultra 120 Hz off with it all the same. */
    private Result nativeFps(boolean on, GmpfClient g, Gmpf2Client g2) throws Exception {
        if (on) {
            PanelRules.In in = new PanelRules.In().u120(read(() -> {
                OutputTimingInfo t = g.getOutputTimingInfo();
                return t == null ? null : t.isUltra120();
            })).fmt(read(g::getCurrent3DFormat)).to2d(read(g::is3DTo2DEnabled));
            Result no = refused(PanelRules.nativeFpsOn(in), false);
            if (no != null) return no;
        }
        took(g2.setNativeFrameRate(on));
        if (on && g.setOutputTiming(OutputTiming.ULTRA_120_OFF)) prefs.edit().putBoolean(QuickPanel.KEY_ULTRA_120, false).apply();
        return null;
    }

    private Result fastInput(GmpfClient g) throws Exception {
        int source = g.getCurrentInputSource();
        Boolean shown = HdmiPorts.showing(app);
        if (source == Snapshot.MEDIA && Boolean.FALSE.equals(shown)) return null;
        HdmiSignal s = null;
        try { s = g.getHdmiInfo(); } catch (Exception e) { Log.d(TAG, "hdmi signal: " + e); }
        if (s == null || !s.plausible()) return refused("panel_ultra120_hdmi");
        return s.frameRateCenti >= Snapshot.ULTRA120_INPUT_CENTI ? refused("panel_ultra120_refused") : null;
    }

    private static Result refused(String why) { return Result.refusedWith(Note.of(why), null); }

    /** The refusal of the stock's rule under the title of the row, null when it allows the change. */
    private static Result refused(RefusalReason why, boolean turnOff3d) {
        Note n = HidlStock.note(why, turnOff3d);
        return n == null ? null : Result.refusedWith(n, null);
    }

    private interface Get<T> { T get() throws Exception; }

    /** A value that cannot be read refuses nothing. */
    private static <T> T read(Get<T> g) {
        try {
            return g.get();
        } catch (Exception e) {
            Log.d(TAG, "a value of a rule: " + e);
            return null;
        }
    }

    @Override Result colorSpace(ColorSpace cs, GmpfClient g, Gmpf2Client g2) throws Exception {
        Result no = refused(PanelRules.colorSpace(read(g::getPictureModeRaw), () -> read(() -> FamilyColorSpace.boostRefused(g2))), true);
        return no != null ? no : change(null, g, g2, () -> g.setColorSpace(cs));
    }

    @Override Result beforeDynamicBlack(GmpfClient g) {
        return refused(PanelRules.dynamicBlack(new PanelRules.In().pic(read(g::getPictureModeRaw))), true);
    }

    /** SoundProfiles.apply, and the note of what became of it. */
    private boolean enhancement(FeatureId f, String v, Consumer<Result> cb) {
        int i = GmpfTables.ENHANCEMENTS.indexOf(v);
        if (i < 0) return false;
        final SoundProfile p = SoundProfiles.ORDER[i];
        final String name = text(i == 0 ? "panel_harman" : "panel_dts_vx");
        menu.write(f, "sound enhancement " + p, (g, g2) -> {
            switch (SoundProfiles.apply(app, g, p)) {
                case APPLIED: return Result.done(null, Note.text(name, true));
                case SPEAKER_ONLY: return Result.done(null, Note.text(text("sound_speaker_only", name), true));
                case OUTPUT_NOT_READY: return Result.done(null, Note.text(text("sound_output_not_ready", name), true));
                default: return Result.done(null, Note.titled("sound_not_confirmed"));
            }
        }, cb);
        return true;
    }

    /** No Boost in 3D. */
    @Override Result boost(boolean on, GmpfClient g, Gmpf2Client g2) throws Exception {
        if (on && threeD(g)) return refused("panel_boost_3d");
        return change(null, g, g2, () -> took(g2.setBoost(on)));
    }

    /** The stock's reset with the lens at home; a picture that is not whole after it gets its four corners back. */
    @Override Result restoreKeystone(GmpfClient g, Gmpf2Client g2) throws Exception {
        int mode = g.resetKeystoneStock(), lens = Integer.MIN_VALUE;
        try {
            lens = g.zoomHome();                                          // stock order: before the ratio
            OpticalZoomPanel.onLensHome(app);
        } catch (Exception e) { Log.w(TAG, "lens home: " + e); }
        boolean ratio = false;
        try { ratio = g2.resetKeystoneRatio(); } catch (Exception e) { Log.w(TAG, "keystone ratio: " + e); }
        Log.i(TAG, "restore: keystone -> " + mode + ", lens home -> " + lens + ", ratio -> " + ratio);
        KstPoint after = null;
        try { after = g.getKeystonePoints(); } catch (Exception e) { Log.w(TAG, "corners after the restore: " + e); }
        if (after == null || !isFullFrame(after)) {
            Log.w(TAG, "restore: the corners read " + after + ", the full frame is sent");
            KstPoint full = KstPoint.fullFrame();
            if (!g.checkKeystonePoints(full)) throw new IllegalStateException("the vendor refused the full frame");
            Log.i(TAG, "full frame -> " + g.applyKeystonePoints(full));
        }
        GameProfile.noteKeystoneFullFrame(app, "menu restore");
        try { g.regenerateBootLogo(); } catch (Exception e) { Log.w(TAG, "boot logo: " + e); }
        return Result.done(null, Note.of("kst_restore_done"));
    }
}
