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
import org.lumen.projector.audio.GmpfPeq;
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
import org.lumen.system.UnitModel;

import java.util.Arrays;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.IntPredicate;

/**
 * What only the HIDL gmpf projectors (Z9X, RS 20, T10) have in the menu: 3D with the two options for it, Ultra 120 Hz, the
 * original frame rate, AI contrast, super resolution, the style filter, the picture modes and the screen of Dolby Vision, the sound enhancement, the volume leveling, the level
 * angles, the high altitude mode and the serial port; and their stock's own calls
 * around Boost, the colour space, the dynamic black and the restore of the picture.
 */
public final class HidlRows extends GmpfOwnRows {
    private final StereoRun stereo;
    /** The list of this model has the two picture modes of Dolby Vision. */
    private final boolean dolbyModes;

    private HidlRows(GmpfFeatures menu) {
        super(menu);
        stereo = new StereoRun(new HidlStereo(app));
        dolbyModes = menu.has(FeatureId.PICTURE_MODE, DolbyMode.token(DolbyMode.BRIGHT));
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

    @Override PlacementRows placement() { return new PlacementRows(() -> GmpfFeatureList.asksForCeiling(GmpfFeatureList.read(UnitModel.code()))); }

    /** The options for 3D have a row where the projector has the calls that they switch; no vendor call for them. */
    @Override void read(Snapshot in, GmpfClient g, Gmpf2Client g2) {
        in.dbleOff3d = g2.hasDynamicBlack() ? ContrastHold.on3d() : null;
        in.nativeFpsOff3d = g2.hasNativeFrameRate() ? ContrastHold.onFrame3d() : null;
        if (menu.has(FeatureId.SETTINGS_HIGH_ALTITUDE)) in.highAltitude = read(g2::getHighAltitude);
        if (menu.has(FeatureId.SETTINGS_SERIAL)) in.serial = HidlSerial.read(g2);
        String filter = read(g2::getStyleFilter);
        in.styleFilter = filter == null ? null : StyleFilter.token(filter, UnitModel.code());
        if (menu.has(FeatureId.PICTURE_HDR) && g2.hasScreen() && GmpfRules.hdrScreenShown(in.hdr)) in.hdrScreen = read(g2::screen);
        if (in.hdr == null || !DolbyScreen.shown(in.hdr)) return;
        in.dolbySize = listed(read(g::dvSize), DolbyScreen::isSize);
        in.dolbyGain = listed(read(g::dvGain), DolbyScreen::isGain);
    }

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
        if (hdr == null || !DolbyScreen.shown(hdr)) return GmpfRules.pictureNow(raw, Set.of(), null);
        Integer mode = read(g::dvMode);
        if (mode == null) return GmpfRules.UNREAD;
        String token = DolbyMode.token(mode);
        return GmpfRules.pictureNow(raw, Set.of(), token != null ? token : PictureNow.OTHER);
    }

    @Override LevelAngles angles() {
        return menu.has(FeatureId.KEYSTONE_ANGLE_H) || menu.has(FeatureId.KEYSTONE_ANGLE_V) ? HidlAngles.of(app, menu.has(FeatureId.KEYSTONE_ON_MOVE)) : null;
    }

    /** A value that the lists of the stock have, else null: the row marks nothing then. */
    private static Integer listed(Integer v, IntPredicate list) { return v != null && list.test(v) ? v : null; }

    @Override Consumer<Result> told(FeatureId f, String v, Consumer<Result> cb) {
        return menu.has(FeatureId.SETTINGS_SERIAL) ? HidlSerial.told(f, v, cb) : cb;
    }

    @Override boolean set(FeatureId f, String v, boolean confirmed, Consumer<Result> cb) {
        switch (f) {
            case SERIAL_SWITCH:
            case SERIAL_ID_GROUP:
            case SERIAL_ID_NUMBER:
            case SERIAL_ACK_GROUP:
            case SERIAL_ACK_ALL:
            case SERIAL_MASTER:
                if (!menu.has(f)) return false;
                menu.write(f, f + " " + v, (g, g2) -> HidlSerial.set(f, v, g, g2), cb);
                return true;
            case PICTURE_MODE: return dolbyMode(f, v, cb);
            case PICTURE_3D: return stereo(f, v, cb);
            case SOUND_ENHANCEMENT: return enhancement(f, v, cb);
            case PICTURE_DV_SCREEN_SIZE: return dolbyScreen(f, v, DolbyScreen::isSize, DolbyScreen::size, cb);
            case PICTURE_DV_SCREEN_GAIN: return dolbyScreen(f, v, DolbyScreen::isGain, DolbyScreen::gain, cb);
            case PICTURE_HDR_SCREEN_SIZE: return hdrScreen(f, v, Gmpf2Client.SCREEN::isSize, cb);
            case PICTURE_HDR_SCREEN_GAIN: return hdrScreen(f, v, DolbyScreen::isGain, cb);
            case PICTURE_STYLE_FILTER: return styleFilter(f, v, cb);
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
            case SETTINGS_HIGH_ALTITUDE:                                  // the fans: sent for the press alone, the vendor keeps it over a restart
                if (!menu.has(f)) return false;
                menu.write(f, "high altitude " + v, (g, g2) -> {
                    g2.setHighAltitude(on);
                    return GmpfFeatures.SEE;
                }, in -> in.highAltitude != null && in.highAltitude == on, cb);
                return true;
            case SOUND_LEVELING:
                prefs.edit().putBoolean(SoundProfiles.KEY_VOLUME_LEVELING, on).apply();
                menu.write(f, "volume leveling " + v, (g, g2) -> {
                    boolean yes = g.setVolumeBalance(on);
                    GmpfPeq.afterVendorCall(g, "volume leveling " + on);
                    if (!yes) throw new IllegalStateException("the vendor said no");
                    return null;
                }, cb);
                return true;
            default:
                return false;
        }
    }

    /** One of the two picture modes of Dolby Vision. The others are the common row's. */
    private boolean dolbyMode(FeatureId f, String v, Consumer<Result> cb) {
        final int mode = DolbyMode.mode(v);
        if (mode < 0 || !dolbyModes) return false;
        menu.write(f, "dolby vision mode " + v, (g, g2) -> {
            if (!DolbyScreen.shown(g.getHdrType())) return Result.refused(null, null);
            return DolbyMode.set(g, mode) ? null : Result.failed(null);
        }, cb);
        return true;
    }

    private interface DolbySet { int to(DolbyScreen.Port p, int v) throws Exception; }

    /** The size or the gain of the Dolby Vision screen, done when the vendor has it afterwards. */
    private boolean dolbyScreen(FeatureId f, String v, IntPredicate list, DolbySet set, Consumer<Result> cb) {
        final Integer n = number(v, 0, Integer.MAX_VALUE);
        if (n == null || !list.test(n)) return false;
        menu.write(f, "dolby vision screen " + f + " " + n, (g, g2) -> {
            if (!DolbyScreen.shown(g.getHdrType())) return Result.refused(null, null);
            return set.to(g, n) == n ? null : Result.failed(null);
        }, cb);
        return true;
    }

    /** The size or the gain of the HDR screen, done when the vendor has it afterwards. IMAX Enhanced has three sizes and one gain. */
    private boolean hdrScreen(FeatureId f, String v, IntPredicate list, Consumer<Result> cb) {
        final Integer n = number(v, 0, Integer.MAX_VALUE);
        if (!menu.has(f) || n == null || !list.test(n)) return false;
        final boolean size = f == FeatureId.PICTURE_HDR_SCREEN_SIZE;
        menu.write(f, "hdr screen " + f + " " + n, (g, g2) -> {
            if (!g2.hasScreen() || !GmpfRules.hdrScreenShown(g.getHdrType())) return Result.refused(null, null);
            int mode = g.getPictureModeRaw();
            if (!size && !HdrScreen.gainAllowed(mode)) return Result.refused("lumen_m_imax_no_gain", null);
            if (size && Arrays.stream(Gmpf2Client.SCREEN.sizes(mode)).noneMatch(s -> s == n)) return Result.refused(null, null);
            int now = size ? Gmpf2Client.SCREEN.size(g2, n) : Gmpf2Client.SCREEN.gain(g2, n);
            return now == n ? null : Result.failed(null);
        }, cb);
        return true;
    }

    /** Lumen has no filter to set, it only takes one of the stock away. */
    private boolean styleFilter(FeatureId f, String v, Consumer<Result> cb) {
        if (!StyleFilter.ORIGINAL.equals(v)) return false;
        menu.write(f, "style filter " + v, (g, g2) -> {
            if (!StyleFilter.allowed(g.getPictureModeRaw())) return Result.refused("lumen_m_imax_no_filter", null);
            g2.clearStyleFilter(UnitModel.code());
            return GmpfFeatures.SEE;
        }, in -> StyleFilter.ORIGINAL.equals(in.styleFilter), cb);
        return true;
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

    /** The output at 120 Hz, never in 3D or with a fast HDMI signal. Now it is the user's: the game mode owes none any more. */
    private Result ultra120(boolean on, GmpfClient g) throws Exception {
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
