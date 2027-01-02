// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.content.Context;
import android.media.AudioDeviceCallback;
import android.media.AudioManager;
import android.os.Handler;
import android.util.Log;

import org.lumen.projector.display.RuntimeStereoHal;
import org.lumen.projector.hal.AidlFeatures;
import org.lumen.projector.hal.Gmpf2Client;
import org.lumen.projector.hal.GmpfClient;
import org.lumen.projector.hal.Mode3D;
import org.lumen.projector.host.MenuParts;
import org.lumen.projector.host.ModuleStep;
import org.lumen.projector.host.ProjectorModules;
import org.lumen.projector.panel.AidlRows;
import org.lumen.projector.panel.FamilyColorSpace;
import org.lumen.projector.panel.GmpfSignalReader;
import org.lumen.projector.power.StrNotice;

/**
 * What only the AIDL gmpf family (the Z9X HB line) answers where the app asks its family. Every adapter has a class of this name.
 */
public final class Family extends FamilyBase {
    private Family() {}

    private static final ProjectorModules MODULES = new GmpfModules(
            // the runtime 3D that the stock menu hides, for Lumen Core's capability stereo
            ModuleStep.of("RuntimeStereoHal", () -> RuntimeStereoHal.install(HalController.peek().appContext())));
    private static final MenuParts MENU = new GmpfMenu(AidlRows::menu, true);

    /** The parts of the app in their start order. */
    public static ProjectorModules modules() { return MODULES; }

    /** What the shared menu has here. */
    public static MenuParts menu() { return MENU; }

    /**
     * power.StandbyActivity: after a wake by OK the window keeps the focus until the waking press is released
     * and this long has passed, so Lumen Home never acts on the OK UP of the wake (the lamp needs ~300 ms anyway).
     */
    public static final long WAKE_HOLD_MS = 600;
    /** power.StandbyActivity: the hold never lasts longer, also with the waking key held down. */
    public static final long WAKE_HOLD_MAX_MS = 1500;

    /** power.VendorHalt: whether the stock tells the vendor before a power off and a restart to stop its parts: nobody has read the shutdown of its stock services.jar, so its call in calls.tsv stays at (0, 0). */
    public static final boolean HALT_STEP = false;

    /** ManualFocusWindow: none on the HB (its stock wheel path is not read yet). */
    public static final boolean FOCUS_WHEEL = false;

    /** GmpfModules: none. Its stock has no such row, and nobody has traced the way of the sound to the speaker here. */
    static void installEqualizer(Context app) {
    }

    /** audio.GmpfAudioPath, GmpfModules.sound: an audio device callback, registered at once. */
    public static void registerAudioDevices(Context app, AudioDeviceCallback cb, Handler h, String tag) {
        AudioManager am = app.getSystemService(AudioManager.class);
        if (am != null) am.registerAudioDeviceCallback(cb, h);
    }

    /**
     * setup.SetupBridgeProvider: whether the HB stock has the Setup action or toggle {@code what}: fit needs
     * CURTAIN_FIT ON (whatever 290 reads), the auto keystone AUTO_KEYSTONE, the manual keystone panel MANUAL_KEYSTONE ON, a
     * toggle its feature ON; Setup hides a row on "unsupported". HalController asks for its keystones and switches too: what
     * is not ON is neither read nor sent, whoever asks (the remote, voice, Setup).
     */
    public static boolean setupHas(String what) {
        switch (what) {
            case "kst_fit":
            case "curtain_fit_state":
            case "CURTAIN_FIT": return AidlFeatures.on(AidlFeatures.F.CURTAIN_FIT);
            case "kst_auto": return AidlFeatures.on(AidlFeatures.F.AUTO_KEYSTONE);
            case "kst_manual": return AidlFeatures.on(AidlFeatures.F.MANUAL_KEYSTONE);
            case "OBSTACLE": return AidlFeatures.on(AidlFeatures.F.OBSTACLE_AVOID);
            case "MOVE_AK": return AidlFeatures.on(AidlFeatures.F.MOVE_AK);
            default: return true;
        }
    }

    /** GmpfModules.sound: the unit has a 3.5 mm jack (stock getSupportWiredHeadphone). */
    public static boolean hasJack() {
        return AidlFeatures.on(AidlFeatures.F.WIRED_HEADPHONE);
    }

    /** panel.GmpfCorners: the stock title (newsettings KeyStoneWind.resetView :1733, keystone_txt_title). */
    public static final int KST_TITLE = R.string.lumen_fine_corner_adjustment;
    /** panel.GmpfCorners: setKstPrepare(x, 0) is refused (type 0): HW warp only. */
    public static final boolean KST_PREPARE = false;

    /**
     * panel.KeystoneRule, HAL thread: the 3D of Lumen Core is on (the stock menu has none, its list of rules counts all the
     * same), and this stock does not correct a 3D picture.
     */
    public static boolean threeD(GmpfClient g) {
        if (AidlFeatures.correctsIn3d()) return false;
        try {
            return g.current3DFormatRuntime() != Mode3D.OFF.wire;
        } catch (Throwable t) {
            Log.w("LumenRules", "3D: " + t);
            return false;
        }
    }

    /** panel.GmpfCorners: no screen state call on the HB stock screen. */
    public static void kstScreenOpen(Gmpf2Client g2, boolean open, String tag) {
    }

    /**
     * panel.GmpfCorners, HAL thread: the stock "precise correction" reset KeyStoneWind.onKey
     * :1203-1212 -> setIChipReset = 38(0), 84, 85(0,0) only after 84 returned 6 (GmpfClient.resetKeystoneStock), the
     * corners only. Null with KEYSTONE_RESET off (the full frame path runs alone).
     */
    public static String kstStockReset(GmpfClient g, String tag) throws android.os.RemoteException {
        if (!AidlFeatures.on(AidlFeatures.F.KEYSTONE_RESET)) return null;
        int mode = g.resetKeystoneStock();                    // 38(0), 84, 85(0,0) only if 84 returned 6
        return "38(0) sent, 84 -> " + mode;
    }

    /** panel.GameMenu: the game menu io, only when this unit has game items (AidlFeatures GAME_MODE + GAME_BAR). */
    public static org.lumen.projector.panel.GameMenuIo gameIo(Context c) {
        return AidlRows.gameItems().isEmpty() ? null : org.lumen.projector.panel.GmpfGameMenu.io(c);
    }

    /** game.GmpfGame: the items and the order of the calls of this unit's game mode. */
    public static org.lumen.projector.game.GameSteps gameSteps() { return AidlRows.gameSteps(); }

    /** While something keeps the projector out of deep sleep, a notice says what. */
    public static void powerMenuOpens(Context app) { StrNotice.powerMenu(app); }

    /** GmpfModules: direct boot aware, the modules start once the user is unlocked. */
    public static final boolean DIRECT_BOOT = true;

    /** GmpfModules, before HalController: what the unit is, and which features its stock has. */
    public static void init(Context app, String model) {
        AidlFeatures.init(app, model);
        unit(app, model);
    }

    /** GmpfModules: the audio policy of this family needs no wait, {@code r} runs now. */
    public static void whenAudioUp(Context app, String tag, Runnable r) {
        r.run();
    }

    /** GmpfModules: a computer on USB keeps the projector out of deep sleep, which is said once per connection. */
    public static void start(Context app) { StrNotice.install(app); }

    /**
     * GmpfModules, HAL thread: the video window goes from a non HDMI source to a port. The HB player start's
     * display area check (stock xhplayer checkAndResetDisplayArea of G0130 / G0148: 151, 57, 36, 171).
     */
    public static void onHdmiPlayerStart(Context app, org.lumen.projector.hal.GmpfClient g) {
        org.lumen.projector.source.HbAreaReset.onPlayerStart(app, g);
    }

    /** GmpfModules: the automatic game mode writes by itself: only with AidlFeatures.F.GAME_MODE ON. */
    public static boolean gameMode() {
        return AidlFeatures.on(AidlFeatures.F.GAME_MODE);
    }

    /** panel.GmpfSignalReader: the picture mode, as the menu names it. */
    public static GmpfSignalReader.Picture picture(Context app) { return g -> AidlRows.pictureNow(app, g.getPictureModeRaw()); }

    /** panel.FamilyColorSpace: the stock of this unit has the color space as a setting. Without it Lumen Core offers the modules none. */
    public static boolean colorSpace() { return AidlFeatures.on(AidlFeatures.F.COLOR_SPACE); }

    /**
     * Lumen Core's colour space control (panel.FamilyColorSpace), HAL thread, no toast: null when 112 may be sent, else the
     * stock refusal's reason: the user's own Boost keeps its colour space, only where the model has the Boost step
     * (boostStep, BoostRules.refusesColorSpace; dispcomm.ini LensDispSupportColorSpace {1, 0}), and the AI picture modes
     * the vendor refuses 112 in (ColorSpaceRule).
     */
    public static String proColorSpaceRefusal(GmpfClient g, Gmpf2Client g2, int pictureMode) throws Exception {
        if (org.lumen.projector.panel.ColorSpaceRule.aiMode(pictureMode)) return "rules_ai_mode";
        if (FamilyColorSpace.boostRefused(g2)) return "rules_not_boost";
        return null;
    }

    // ---- GmpfZoom: the HB lens (stock G0130 newsettings ZoomStateView)
    /** The lens has a motor. Without one the dial is the digital zoom alone, as in the stock ZoomStateView (support_optical_zoom=false). */
    public static boolean zoomLens() { return AidlFeatures.on(AidlFeatures.F.OPTICAL_ZOOM); }

    /** The dial goes on with the digital zoom (96 over the digital range of 97) behind the last step of the lens, as the stock. */
    public static boolean zoomDigital() { return AidlFeatures.on(AidlFeatures.F.DIGITAL_ZOOM); }

    /** The stock moves no picture there. */
    public static final boolean ZOOM_SHIFT = false;
    /** No jump stop: the stock dial reads the lens again after every move. */
    public static final boolean ZOOM_JUMP_STOP = false;
    /** A move the lens refuses at the last position of an end drops that position from the dial (ZoomScale). */
    public static final boolean ZOOM_END_SHRINK = true;

    /** The start of the session, 185 setKstPrepare(true, 2) and 93 zoomStart(0). */
    public static String zoomEnter(GmpfClient g, Gmpf2Client g2) throws Exception {
        return "185(true,2) -> " + g2.setKstPrepareForZoom(true) + ", 93(0) -> " + g.zoomSessionStart();
    }

    /** The limit positions of 63(12,10) count (zoom.ini zoomLimitStepEn). */
    public static boolean zoomHasLimit(Gmpf2Client g2) {
        return true;
    }

    /** The limit position, 190. */
    public static int zoomLimitStep(GmpfClient g, Gmpf2Client g2) throws Exception {
        return g.getZoomLimitStep()[1];
    }

    /** One limit position move, 189. */
    public static int zoomLimitMove(GmpfClient g, Gmpf2Client g2, int step) throws Exception {
        return g.setOpticalZoomLimitStep(step);
    }

    /** 94(0), 185(false, 2); false when one failed. */
    public static boolean zoomClose(GmpfClient g, Gmpf2Client g2, String tag) {
        boolean ok = true;
        try { Log.i(tag, "94(0) -> " + g.zoomSessionFinish()); } catch (Throwable t) { ok = false; Log.w(tag, "94: " + t); }
        try { Log.i(tag, "185(false,2) -> " + g2.setKstPrepareForZoom(false)); } catch (Throwable t) { ok = false; Log.w(tag, "185(false,2): " + t); }
        return ok;
    }

    // ---- HalController
    /** HalController: what this family's vendor expects at power-on. */
    static Handshake handshake(HalController hc) {
        return AidlHandshake.of(hc);
    }

    /** HalController: the vendor's services in the diagnostics. */
    static void describe(HalController hc, StringBuilder out) {
        HalController.line(out, "HAL", hc.isConnected() ? "connected (System, Power, Focus)"
                : hc.client().refused() ? "refused (an interface that this Lumen OS does not know)" : "not connected");
    }

    /** HalController, HAL thread: the vendor saw the picture leave the screen (event 120): the stock card with its button. */
    static void offerCurtainFit(Context app) {
        Ui.main().post(() -> HbCurtainGuide.show(app));
    }

    /** No vendor UI watchdog on the HB: its calls (DisplayManager 99 / 100) are not reviewed yet (vendors/xgimi/hal-tables/gmpf-aidl/banned.tsv). */
    public static void eyeWatchdog(boolean on) {
    }
}
