// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static org.lumen.projector.utils.KstFrames.isFullFrame;

import android.content.Context;
import android.util.Log;

import org.lumen.aipq.DolbyMode;
import org.lumen.aipq.DolbyScreen;
import org.lumen.aipq.HdrScreen;
import org.lumen.aipq.StyleFilter;
import org.lumen.hdmiports.HdmiPorts;
import org.lumen.menu.FeatureId;
import org.lumen.menu.PictureNow;
import org.lumen.menu.ProjectorFeatures.Note;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.ThreeDMode;
import org.lumen.projector.GmpfFeatureList;
import org.lumen.projector.Hal;
import org.lumen.projector.Ui;
import org.lumen.projector.display.HidlStereo;
import org.lumen.projector.display.StereoRun;
import org.lumen.projector.game.GamePrefs;
import org.lumen.projector.game.GameSteps;
import org.lumen.projector.geometry.LevelAngles;
import org.lumen.projector.hal.ColorSpace;
import org.lumen.projector.hal.Gmpf2Client;
import org.lumen.projector.hal.GmpfClient;
import org.lumen.projector.hal.HdmiSignal;
import org.lumen.projector.hal.KstPoint;
import org.lumen.projector.hal.OutputTiming;
import org.lumen.projector.hal.OutputTimingInfo;
import org.lumen.projector.picture.ContrastHold;
import org.lumen.projector.power.MotionHold;
import org.lumen.system.UnitModel;

import java.util.Arrays;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import java.util.function.IntPredicate;

/**
 * What only the HIDL gmpf projectors (Z9X, RS 20, T10) have in the menu: 3D with the two options for it, Ultra 120 Hz, the
 * original frame rate, the autofocus at power on and after a move, the style filter, the picture modes and the screen of Dolby Vision, the screen of HDR, the sound enhancement, the level angles, the
 * high altitude mode and the serial port; and their stock's own calls around Boost, the colour space, the dynamic black and the restore of the picture.
 */
public final class HidlRows extends GmpfOwnRows {
    private final StereoRun stereo;
    /** The list of this model has the two picture modes of Dolby Vision. */
    private final boolean dolbyModes;

    private HidlRows(GmpfFeatures menu) {
        super(menu);
        stereo = new StereoRun(new HidlStereo());
        dolbyModes = menu.has(FeatureId.PICTURE_MODE, DolbyMode.token(DolbyMode.BRIGHT));
        // the options for 3D have a row where the projector has the calls that they switch; no vendor call for them
        toggle(FeatureId.PICTURE_DBLE_OFF_3D).reads((g, g2) -> g2.hasDynamicBlack() ? ContrastHold.on3d() : null).writes((on, g, g2) -> kept(ContrastHold.option3d(on, g, g2)));
        toggle(FeatureId.PICTURE_NATIVE_FPS_OFF_3D).reads((g, g2) -> g2.hasNativeFrameRate() ? ContrastHold.onFrame3d() : null)
                .writes((on, g, g2) -> kept(ContrastHold.optionFrame3d(on)));
        // where the stock has two switches in place of the smart autofocus (Gmpf2Settings)
        if (menu.has(FeatureId.FOCUS_ON_POWER)) toggle(FeatureId.FOCUS_ON_POWER).reads((g, g2) -> g.getPowerOnAf()).looks((on, g, g2) -> g.setPowerOnAf(on));
        if (menu.has(FeatureId.FOCUS_ON_MOVE)) {
            toggle(FeatureId.FOCUS_ON_MOVE).reads((g, g2) -> g.getMoveAf()).first(on -> MotionHold.userSetFocus()).looks((on, g, g2) -> g.setMoveAf(on));
        }
        // the fans: sent for the press alone, the vendor keeps it over a restart
        if (menu.has(FeatureId.SETTINGS_HIGH_ALTITUDE)) {
            toggle(FeatureId.SETTINGS_HIGH_ALTITUDE).reads((g, g2) -> g2.getHighAltitude()).looks((on, g, g2) -> g2.setHighAltitude(on));
        }
        if (menu.has(FeatureId.SETTINGS_SERIAL)) reads((in, g, g2) -> in.serial = HidlSerial.read(g2));
        for (FeatureId f : SERIAL) if (menu.has(f)) row(f, word -> word).writes((word, g, g2) -> HidlSerial.set(f, word, g, g2));
        // Lumen has no filter to set, it only takes one of the stock away
        row(FeatureId.PICTURE_STYLE_FILTER, word -> StyleFilter.ORIGINAL.equals(word) ? word : null)
                .reads((g, g2) -> StyleFilter.token(g2.getStyleFilter(), UnitModel.code())).writes(this::noFilter);
        if (menu.has(FeatureId.PICTURE_HDR)) reads((in, g, g2) -> { if (g2.hasScreen() && GmpfRules.hdrScreenShown(in.hdr)) in.hdrScreen = g2.screen(); });
        if (menu.has(FeatureId.PICTURE_HDR_SCREEN_SIZE)) row(FeatureId.PICTURE_HDR_SCREEN_SIZE, word -> listed(word, HdrScreen.GMPF::isSize)).writes(this::hdrSize);
        if (menu.has(FeatureId.PICTURE_HDR_SCREEN_GAIN)) row(FeatureId.PICTURE_HDR_SCREEN_GAIN, word -> listed(word, DolbyScreen::isGain)).writes(this::hdrGain);
        // the screen of Dolby Vision, read only while that plays: a value that the lists of the stock do not have marks nothing
        reads((in, g, g2) -> { if (dolby(in.hdr)) in.put(FeatureId.PICTURE_DV_SCREEN_SIZE, listed(g.dvSize(), DolbyScreen::isSize)); });
        reads((in, g, g2) -> { if (dolby(in.hdr)) in.put(FeatureId.PICTURE_DV_SCREEN_GAIN, listed(g.dvGain(), DolbyScreen::isGain)); });
        row(FeatureId.PICTURE_DV_SCREEN_SIZE, word -> listed(word, DolbyScreen::isSize)).writes((to, g, g2) -> inDolby(g, () -> DolbyScreen.size(g, to) == to));
        row(FeatureId.PICTURE_DV_SCREEN_GAIN, word -> listed(word, DolbyScreen::isGain)).writes((to, g, g2) -> inDolby(g, () -> DolbyScreen.gain(g, to) == to));
        // the two picture modes of Dolby Vision; the others are the common row's
        if (dolbyModes) row(FeatureId.PICTURE_MODE, word -> DolbyMode.mode(word) < 0 ? null : DolbyMode.mode(word)).writes((mode, g, g2) -> inDolby(g, () -> DolbyMode.set(g, mode)));
        row(FeatureId.SOUND_ENHANCEMENT, word -> GmpfTables.ENHANCEMENTS.contains(word) ? SoundProfiles.ORDER[GmpfTables.ENHANCEMENTS.indexOf(word)] : null).writes(this::enhancement);
    }

    private static final FeatureId[] SERIAL = {FeatureId.SERIAL_SWITCH, FeatureId.SERIAL_ID_GROUP, FeatureId.SERIAL_ID_NUMBER, FeatureId.SERIAL_ACK_GROUP,
            FeatureId.SERIAL_ACK_ALL, FeatureId.SERIAL_MASTER};

    /** The calls of the game mode of these projectors. */
    public static GameSteps gameSteps() { return HidlStock.STOCK.gameSteps(); }

    /** The menu of these projectors. */
    public static GmpfFeatures menu(Context c) { return new GmpfFeatures(c, HidlStock.STOCK, HidlRows::new); }

    /** Stock order: Dolby Vision, then 3D. */
    @Override Result beforeGame(GmpfClient g) throws Exception {
        if (g.getHdrType() == GmpfClient.HDR_DOLBY_VISION) return Result.refusedWith(Note.titledBy("panel_game_mode", "game_blocked_dv"), null);
        return threeD(g) ? Result.refusedWith(Note.titledBy("panel_game_mode", "panel_boost_3d"), null) : null;
    }

    @Override PlacementRows placement() { return new PlacementRows(() -> GmpfFeatureList.asksForCeiling(GmpfFeatureList.read(UnitModel.code()))); }

    @Override PictureNow picture(Snapshot in, GmpfClient g) { return pictureNow(in.pictureMode, dolbyModes ? in.hdr : null, g); }

    /** The same for the signal card. */
    public static GmpfSignalReader.Picture picture(Context app) {
        boolean dolby = MenuController.profile(app).options(FeatureId.PICTURE_MODE).contains(DolbyMode.token(DolbyMode.BRIGHT));
        return g -> pictureNow(g.getPictureModeRaw(), dolby ? Integer.valueOf(g.getHdrType()) : null, g);
    }

    /**
     * A film in Dolby Vision has a mode of its own, and the number of getPictureMode is none then (stock PictureFactory.handleDolbyVideo). {@code hdr}: null on a
     * model without the two.
     */
    private static PictureNow pictureNow(Integer raw, Integer hdr, GmpfClient g) {
        if (!dolby(hdr)) return GmpfRules.pictureNow(raw, Set.of(), null);
        Integer mode = read(g::dvMode);
        if (mode == null) return GmpfRules.UNREAD;
        String token = DolbyMode.token(mode);
        return GmpfRules.pictureNow(raw, Set.of(), token != null ? token : PictureNow.OTHER);
    }

    @Override LevelAngles angles() {
        return menu.has(FeatureId.KEYSTONE_ANGLE_H) || menu.has(FeatureId.KEYSTONE_ANGLE_V) ? HidlAngles.of(app, menu.has(FeatureId.KEYSTONE_ON_MOVE)) : null;
    }

    private static boolean dolby(Integer hdr) { return hdr != null && DolbyScreen.shown(hdr); }

    private static Integer listed(int value, IntPredicate list) { return list.test(value) ? value : null; }

    private static Integer listed(String word, IntPredicate list) {
        Integer n = number(word, 0, Integer.MAX_VALUE);
        return n == null ? null : listed(n, list);
    }

    /** A change of what plays in Dolby Vision, done when the vendor has it afterwards. */
    private static Result inDolby(GmpfClient g, Callable<Boolean> change) throws Exception {
        if (!DolbyScreen.shown(g.getHdrType())) return Result.refused(null, null);
        return kept(change.call());
    }

    @Override Consumer<Result> told(FeatureId f, String v, Consumer<Result> cb) {
        return menu.has(FeatureId.SETTINGS_SERIAL) ? HidlSerial.told(f, v, cb) : cb;
    }

    @Override boolean set(FeatureId f, String v, boolean confirmed, Consumer<Result> cb) {
        return f == FeatureId.PICTURE_3D ? stereo(f, v, cb) : super.set(f, v, confirmed, cb);
    }

    /** The size and the gain of the HDR screen, done when the vendor has them afterwards. IMAX Enhanced has three sizes and one gain. */
    private Result hdrSize(int size, GmpfClient g, Gmpf2Client g2) throws Exception {
        if (!hdrScreen(g, g2) || Arrays.stream(HdrScreen.GMPF.sizes(g.getPictureModeRaw())).noneMatch(s -> s == size)) return Result.refused(null, null);
        return kept(HdrScreen.GMPF.size(g2, size) == size);
    }

    private Result hdrGain(int gain, GmpfClient g, Gmpf2Client g2) throws Exception {
        if (!hdrScreen(g, g2)) return Result.refused(null, null);
        return HdrScreen.gainAllowed(g.getPictureModeRaw()) ? kept(HdrScreen.GMPF.gain(g2, gain) == gain) : Result.refused("lumen_m_imax_no_gain", null);
    }

    private static boolean hdrScreen(GmpfClient g, Gmpf2Client g2) throws Exception { return g2.hasScreen() && GmpfRules.hdrScreenShown(g.getHdrType()); }

    private Result noFilter(String original, GmpfClient g, Gmpf2Client g2) throws Exception {
        if (!StyleFilter.allowed(g.getPictureModeRaw())) return Result.refused("lumen_m_imax_no_filter", null);
        g2.clearStyleFilter(UnitModel.code());
        return GmpfFeatures.SEE;
    }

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

    /** The output at 120 Hz, never in 3D or with a fast HDMI signal. Now it is the user's: the game mode owes none any more. */
    @Override Result ultra120(boolean on, GmpfClient g, Gmpf2Client g2) throws Exception {
        if (on) {
            if (threeD(g)) return refused("panel_ultra120_3d");
            Result no = fastInput(g);
            if (no != null) return no;
        }
        if (!g.setOutputTiming(on ? OutputTiming.ULTRA_120_ON : OutputTiming.ULTRA_120_OFF)) return refused("panel_ultra120_refused");
        new GamePrefs(app).oweUltra(false);
        return null;
    }

    /** Not beside Ultra 120 Hz and not in 3D; the stock switches Ultra 120 Hz off with it all the same. */
    @Override Result nativeFps(boolean on, GmpfClient g, Gmpf2Client g2) throws Exception {
        if (on) {
            PanelRules.In in = new PanelRules.In().u120(read(() -> {
                OutputTimingInfo t = g.getOutputTimingInfo();
                return t == null ? null : t.isUltra120();
            })).fmt(read(g::getCurrent3DFormat)).to2d(read(g::is3DTo2DEnabled));
            Result no = refused(PanelRules.nativeFpsOn(in), false);
            if (no != null) return no;
        }
        took(g2.setNativeFrameRate(on));
        if (on) g.setOutputTiming(OutputTiming.ULTRA_120_OFF);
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
    private Result enhancement(SoundProfile p, GmpfClient g, Gmpf2Client g2) throws Exception {
        final String name = text(p == SoundProfile.HARMAN ? "panel_harman" : "panel_dts_vx");
        return Result.done(null, switch (SoundProfiles.apply(app, g, p)) {
            case APPLIED -> Note.text(name, true);
            case SPEAKER_ONLY -> Note.text(text("sound_speaker_only", name), true);
            case OUTPUT_NOT_READY -> Note.text(text("sound_output_not_ready", name), true);
            case NOT_CONFIRMED -> Note.titled("sound_not_confirmed");
        });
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
        GamePrefs.keystoneFullFrame(app, "menu restore");
        try { g.regenerateBootLogo(); } catch (Exception e) { Log.w(TAG, "boot logo: " + e); }
        return Result.done(null, Note.of("kst_restore_done"));
    }
}
