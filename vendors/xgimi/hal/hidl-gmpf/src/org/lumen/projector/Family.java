// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.content.Context;
import android.media.AudioDeviceCallback;
import android.os.Handler;
import android.util.Log;

import org.lumen.menu.PictureNow;
import org.lumen.menu.PictureSpot;
import org.lumen.projector.audio.AudioPorts;
import org.lumen.projector.hal.Gmpf2Client;
import org.lumen.projector.hal.GmpfClient;
import org.lumen.projector.hal.KstPoint;
import org.lumen.projector.host.KeyActions;
import org.lumen.projector.host.MenuParts;
import org.lumen.projector.host.ProjectorModules;
import org.lumen.projector.panel.FamilyColorSpace;
import org.lumen.projector.panel.GmpfRules;
import org.lumen.projector.panel.HidlRows;
import org.lumen.projector.panel.PanelRules;
import org.lumen.projector.panel.RefusalReason;
import org.lumen.projector.panel.RuleNotes;
import org.lumen.projector.picture.PictureModes;

/**
 * What the HIDL gmpf family (the Z9X and the RS 20 line) answers where the one projector core asks its family
 *. Every HAL family adapter has this class with the same members:
 * the core is one class per function, the family's stock is the values and the HAL reads here.
 */
public final class Family {
    private Family() {}

    private static final ProjectorModules MODULES = new GmpfModules();
    private static final KeyActions KEYS = new GmpfKeys();
    private static final MenuParts MENU = new GmpfMenu(HidlRows::menu, false);

    /** The parts of the app in their start order. */
    public static ProjectorModules modules() { return MODULES; }

    /** What the keys of the remote do. */
    public static KeyActions keys() { return KEYS; }

    /** What the shared menu has here. */
    public static MenuParts menu() { return MENU; }

    /**
     * power.VendorSleep, HAL thread: the stock prepare's vendor calls (power/StrPrepare, power/GmpfStrVendor) on
     * the Z9X and RS 20: IGmpf 241 (gmpf_main has no wake lock, so their STR worked without it; sent
     * for the stock parity of the vendor's standby stage and shutdown step); null when the HAL has no goToSleep.
     */
    public static org.lumen.projector.power.StrPrepare.Vendor strVendor(GmpfClient g) {
        return org.lumen.projector.power.GmpfStrVendor.of(g);
    }

    /** power.StandbyActivity: how long the window keeps the focus after a wake by OK (0: it closes at once). */
    public static final long WAKE_HOLD_MS = 0;
    /** power.StandbyActivity: the hold never lasts longer, also with the waking key held down. */
    public static final long WAKE_HOLD_MAX_MS = 0;

    /** dream.DreamSettings: the stock default of "Start after" is Never (the untouched Lumen default becomes it once). */
    public static final boolean DREAM_DEFAULT_NEVER = false;

    /** ManualFocusWindow: the Z9X stock systemui FocusAdjust.java:586-603: a mouse wheel moves the lens for 200 ms per notch. */
    public static final boolean FOCUS_WHEEL = true;

    /** GmpfModules: a curve for every sound mode, in the Harman Kardon process. */
    static void installEqualizer(Context app) {
        org.lumen.projector.audio.HidlPeq.install(app);
    }

    /** audio.AudioPathReporter, GmpfModules.sound: an audio device callback, only while the audio policy answers (AudioPorts). */
    public static void registerAudioDevices(Context app, AudioDeviceCallback cb, Handler h, String tag) {
        AudioPorts.registerDeviceCallback(app, cb, h, tag);
    }

    /**
     * setup.SetupBridgeProvider: whether this family's stock has the Setup action or toggle {@code what}
     * (kst_fit, kst_auto, kst_manual, curtain_fit_state, or a toggle name); HalController asks for its keystones and
     * switches too. Every one is there on this family.
     */
    public static boolean setupHas(String what) {
        return true;
    }

    /** GmpfModules.sound: every unit of this family has a 3.5 mm jack. */
    public static boolean hasJack() {
        return true;
    }

    /** panel.ManualKeystonePanel: the title of the screen. */
    public static final int KST_TITLE = R.string.panel_kst_manual;
    /** panel.ManualKeystonePanel: 18 setKstPrepare(true, 0) at the first move (persist.lumen.kst_prepare can turn it off). */
    public static final boolean KST_PREPARE = true;

    /**
     * panel.ManualKeystonePanel, HAL thread, 647 is top speed: whether a top-speed game really runs on HDMI (stock
     * isGameKeystoneMutex: 55 state on or 666 == 4, and 647 = 2 / 3, KstGameLock; 55 unknown = 647 alone, as 1.0.7).
     * Appends the reads to {@code st}.
     */
    public static boolean kstGameLocked(GmpfClient g, Gmpf2Client g2, int wire647, boolean hdmi, StringBuilder st, String tag) {
        int[] p = null;
        Boolean game55 = null;                       // 55 state on; null = unread / does not fit 647
        Integer pic = null;                          // 666, read only when 55 says the game is off
        if (hdmi) {
            try { p = g2.getGameModeProp(); } catch (Throwable t) { Log.w(tag, "g2 55: " + t); }
            org.lumen.projector.game.GameState now = org.lumen.projector.game.GameState.of(p, wire647);
            if (now != null) game55 = now.running;
            if (Boolean.FALSE.equals(game55)) {
                try { pic = g.getPictureModeRaw(); } catch (Throwable t) { Log.w(tag, "666: " + t); }
            }
        }
        st.append(" 55=").append(java.util.Arrays.toString(p)).append(" game=").append(game55).append(" 666=").append(pic);
        return org.lumen.projector.panel.KstGameLock.refuse(wire647, hdmi, game55, pic);
    }

    /** panel.ManualKeystonePanel, HAL thread: the refusal text when 3D is on (192 / 193, the Z9X stock support_Trapezoid_3D=0), else 0. */
    public static int kst3dReason(GmpfClient g, StringBuilder st, String tag) {
        org.lumen.projector.panel.PanelRules.In in3 = new org.lumen.projector.panel.PanelRules.In();
        try { in3.fmt192 = g.getCurrent3DFormat(); } catch (Throwable t) { Log.w(tag, "192: " + t); }
        try { in3.to2d193 = g.is3DTo2DEnabled(); } catch (Throwable t) { Log.w(tag, "193: " + t); }
        st.append("192=").append(in3.fmt192).append(" 193=").append(in3.to2d193);
        return org.lumen.projector.panel.PanelRules.is3d(in3) ? R.string.panel_ultra120_3d : 0;
    }

    /** panel.ManualKeystonePanel, HAL thread: stock KeyStoneWind.java:708 / :1034, 194 setPushPullScreenState while open. */
    public static void kstScreenOpen(Gmpf2Client g2, boolean open, String tag) {
        int v = open ? 1 : 0;
        try { Log.i(tag, "194(" + v + ") -> " + g2.setAdjustScreenOpen(open)); } catch (Throwable t) { Log.w(tag, "194(" + v + "): " + t); }
    }

    /**
     * panel.ManualKeystonePanel, HAL thread, hold OK: the stock screen reset KeyStoneWind MENU > Reset ->
     * setCorrectKeystoneReset = setIChipReset, 207(0) and 129(0,0) if 130 reads 6 (GmpfClient.resetKeystoneCorners):
     * the corners only, no lens move. The log text of what was sent, or null when it failed (logged).
     */
    public static String kstStockReset(GmpfClient g, String tag) {
        try {
            g.resetKeystoneCorners();                         // 207(0), 129(0,0) only if 130 read 6
            return "207(0) sent";
        } catch (Throwable t) {
            Log.w(tag, "reset: 207 corners reset: " + t);
            return null;
        }
    }

    /** panel.GameMenu: the projector for the game menu; every unit of this family has it. */
    public static org.lumen.projector.panel.GameMenuIo gameIo(Context c) { return org.lumen.projector.panel.GmpfGameMenu.io(c); }

    /** game.GmpfGame: the items and the order of the calls of this family's game mode. */
    public static org.lumen.projector.game.GameSteps gameSteps() { return HidlRows.gameSteps(); }

    /** No deep sleep blocked notice (power.StrNotice) on this family. */
    public static final boolean STR_NOTICE = false;

    /** GmpfModules: the process is not direct boot aware (it starts after the unlock): the modules start in onCreate. */
    public static final boolean DIRECT_BOOT = false;
    /** The unit's model code (core UnitModel, through this recipe's vendor.conf asset), "" when unknown. */
    private static volatile String sModel = "";

    /**
     * GmpfModules, before HalController: the unit's model code from the core (the auto keystone pattern reads its feature
     * list) and the model's picture modes.
     */
    public static void init(Context app, String model) {
        sModel = model == null ? "" : model;
        PictureModes.load(() -> app.getAssets().open(PictureModes.ASSET));
    }

    /** GmpfModules: run {@code r} once the audio policy answers (AudioPorts: a trial without the user's audio files). */
    public static void whenAudioUp(Context app, String tag, Runnable r) {
        AudioPorts.whenUp(app, new Handler(android.os.Looper.getMainLooper()), tag, r);
    }

    /**
     * GmpfModules: the stock rule sets of this family: the stock AF card keys, the original frame rate row of Turn off Original
     * frame rate in 3D.
     */
    public static void useStockRules() {
        AfCardOverlay.useStockKeys();
        org.lumen.projector.picture.ContrastHold.useFrames((g, g2) -> org.lumen.projector.picture.ContrastFields.frame3d(g2,
                () -> org.lumen.projector.picture.ContrastModes.frameRefused(g)));
    }

    /** GmpfModules: the console profile, the game menu, the signal and sensor cards and the wall colour run on this family. */
    public static boolean gameMode() {
        return true;
    }

    /**
     * GmpfModules (game/GmpfGameType): Lumen builds of this family before integ 8b0d93eac (2026-11-29) wrote the game mode type
     * Manual (IGmpf2 56(0)) on every console session, and the vendor ignores ALLM on a Manual input (getAllmEnableState
     * false); each HDMI input goes back to Auto, the stock default, once (core game/GameTypeAuto, 2026-11-30).
     */
    public static final boolean GAME_TYPE_AUTO_ONCE = true;

    /** GmpfModules, where GAME_TYPE_AUTO_ONCE: the store of the one-time move of an old build's Manual (GmpfGameType). */
    public static void installGameTypeOnce(Context c) {
        org.lumen.projector.game.GmpfGameType.install(c);
    }

    /**
     * Core GameProfile, HAL thread, HDMI {@code port} is the vendor's current source with a stable picture: the input's
     * one-time move to Auto (GmpfGameType.once); what it did, null when nothing.
     */
    public static String gameTypeOnce(GmpfClient g, Gmpf2Client g2, int port) {
        return org.lumen.projector.game.GmpfGameType.once(g, g2, port);
    }

    /**
     * GmpfModules: what the game mode keeps after the vendor's start (GmpfGameKeep): the latency levels the removed option
     * Allow picture mode in game mode held (core GamePicture) and the HDR pick (core GameHdr), on the vendor's events.
     */
    public static void installGameKeeps(Context c) {
        org.lumen.projector.game.GmpfGameKeep.install(c);
        org.lumen.hdmi.TvEvents.add(org.lumen.projector.game.GmpfGameKeep::onTvEvent);
    }

    /**
     * GmpfModules, HAL thread: the video window goes from a non HDMI source to a port. Nothing on this
     * family: the Z9X player has no display area check at its start (xhplayer V6.15.62: no checkAndResetDisplayArea).
     */
    public static void onHdmiPlayerStart(Context app, org.lumen.projector.hal.GmpfClient g) {
    }

    /** panel.GmpfSignalReader, HAL thread: the picture mode of a 666 answer, as the menu names it. */
    public static PictureNow pictureNow(Context app, Integer raw) { return GmpfRules.pictureNow(raw, java.util.Collections.emptySet()); }

    /**
     * Lumen Core's colour space control (panel.FamilyColorSpace), HAL thread, no toast: null when 112 may be sent, else the
     * stock refusal's reason: the Office mode, then the shared Boost mutex.
     */
    public static String proColorSpaceRefusal(GmpfClient g, Gmpf2Client g2, int pictureMode) throws Exception {
        RefusalReason w = PanelRules.colorSpace(pictureMode, () -> FamilyColorSpace.boostRefused(g2));
        return w == RefusalReason.NONE ? null : "rules_" + w.name().toLowerCase(java.util.Locale.ROOT);
    }

    /** The light slider and the colour space mutex share the stock Boost-step capability. */
    public static boolean boostStep() {
        return GmpfFeatureList.boostStepForModel(sModel);
    }

    // ---- panel.OpticalZoomPanel: the Z9X lens (stock V6.15.62 ZoomStateView)
    /**
     * Hold OK switches the arrows to the picture position (141 shift) and back (Lumen OS 1.0.8, parity keystone item 10);
     * the Position page shows where the picture stands in the panel (186 corners, the stock four way 141 check).
     */
    public static final boolean ZOOM_SHIFT = true;
    /**
     * The stock digital tail after the last lens step (zoom_and_move):
     * 118 setDigitalZoomStep(digital +- 1) over the 117 digital range (a test Z9X: 0..36), the picture smaller
     * inside the panel, so the shift has free pixels to move into.
     */
    public static final boolean ZOOM_DIGITAL = true;
    /** A move whose read-back jumps more than one position stops the screen (zoom audit F4). */
    public static final boolean ZOOM_JUMP_STOP = true;
    /** A refused end position stays on the dial. */
    public static final boolean ZOOM_END_SHRINK = false;
    /** The log names of a limit position move, an optical one and a digital one. */
    public static final String ZOOM_LIMIT_CALL = "IGmpf2 14", ZOOM_OPTICAL_CALL = "119", ZOOM_DIGITAL_CALL = "118";

    /**
     * panel.OpticalZoomPanel, HAL thread: where the picture stands in the panel and the ways it can still go. The
     * corners are 186 getCorrectKeystoneFullPiont(mode 0), the picture's four corners in the 3840 x 2160 panel (stock
     * PtzViewModel reads the same at open and close); the ways the stock four way 141 check. Corners unknown when the
     * read fails.
     */
    public static PictureSpot zoomPicture(GmpfClient g, String tag) {
        int[] c = null;
        try {
            KstPoint k = g.getKeystonePoints();
            c = new int[] {k.x(KstPoint.TL), k.y(KstPoint.TL), k.x(KstPoint.TR), k.y(KstPoint.TR),
                    k.x(KstPoint.BR), k.y(KstPoint.BR), k.x(KstPoint.BL), k.y(KstPoint.BL)};
            Log.i(tag, "186 corners " + java.util.Arrays.toString(c));
        } catch (Throwable t) {
            Log.w(tag, "186 read: " + t);
        }
        int[] w = g.shiftChecks();
        return PictureSpot.of(c, KstPoint.PANEL_W, KstPoint.PANEL_H, PictureSpot.ways(w[0], w[1], w[2], w[3]));
    }

    /** panel.OpticalZoomPanel, main thread: the 1.0.8 keystone refusal rules (fresh reads), then {@code open}. */
    public static void zoomOpen(Context app, String tag, Runnable open) {
        Hal.query((g, g2) -> PanelRules.keystone(RuleNotes.readKeystone(g, g2)), w -> {
            if (w != null && w != RefusalReason.NONE) {
                Log.i(tag, "open refused: " + w);
                RuleNotes.show(app, app.getString(R.string.panel_optical_zoom), w, false);
                return;
            }
            open.run();
        });
    }

    /**
     * panel.OpticalZoomPanel, HAL thread: the session start, its log text. Stock OpticsZoomShiftWind.java:350 / :670:
     * 194 setPushPullScreenState(1) around the screen, then IGmpf2 18(true, 2) and 121 zoomStart(0).
     */
    public static String zoomEnter(GmpfClient g, Gmpf2Client g2) throws Exception {
        return "194(1) -> " + g2.setAdjustScreenOpen(true) + ", 18(true,2) -> " + g2.setKstPrepareForZoom(true)
                + ", 121(0) -> " + g.zoomSessionStart();
    }

    /** panel.OpticalZoomPanel: the limit positions count only where the HAL has the limit calls (IGmpf2 13 / 14). */
    public static boolean zoomHasLimit(Gmpf2Client g2) {
        return g2.hasZoomLimit();
    }

    /** panel.OpticalZoomPanel, HAL thread: the limit position, IGmpf2 13 (0 or -1..-limit). */
    public static int zoomLimitStep(GmpfClient g, Gmpf2Client g2) throws Exception {
        return g2.getZoomLimitStep()[1];
    }

    /** panel.OpticalZoomPanel, HAL thread: one limit position move, IGmpf2 14. */
    public static int zoomLimitMove(GmpfClient g, Gmpf2Client g2, int step) throws Exception {
        return g2.setOpticalZoomLimitStep(step);
    }

    /** panel.OpticalZoomPanel, HAL thread: 120(0), 18(false, 2), 194(0); false when one of the first two failed. */
    public static boolean zoomClose(GmpfClient g, Gmpf2Client g2, String tag) {
        boolean ok = true;
        try { Log.i(tag, "120(0) -> " + g.zoomSessionFinish()); } catch (Throwable t) { ok = false; Log.w(tag, "120: " + t); }
        try { Log.i(tag, "18(false,2) -> " + g2.setKstPrepareForZoom(false)); } catch (Throwable t) { ok = false; Log.w(tag, "18(false,2): " + t); }
        try { Log.i(tag, "194(0) -> " + g2.setAdjustScreenOpen(false)); } catch (Throwable t) { Log.w(tag, "194: " + t); }
        return ok;
    }

    /** cec.EarcLink: the log tag and the thread of the eARC link watch. */
    public static final String EARC_TAG = "LumenEarc", EARC_THREAD = "lumen-earc";

    /** cec.EarcLink: one getEARCStatus read (Z9X IGmpf 619) on the HAL thread, its value to status there. */
    public static void earcStatus(java.util.function.IntConsumer status) {
        Hal.run((g, g2) -> {
            int s = g.getEarcStatus();
            status.accept(s);
        });
    }

    /** cec.EarcLink: r after every HAL (re)connect. */
    public static void whenHalConnected(Runnable r) {
        Hal.addConnectedListener(r);
    }

    /** cec.EarcLink: the HAL is connected now. */
    public static boolean halReady() {
        return Hal.isReady();
    }

    /** cec.EarcLink: this boot's id (the output it connected is stored with it). */
    public static String bootId() {
        return Hal.bootId();
    }

    // ---- the log tags and thread names of the core classes that name their family (ManualFocusWindow)
    /** The prefix of the core classes' log tags on this family. */
    public static final String TAG_PREFIX = "Lumen";
    /** The prefix of the core classes' thread names and preference files on this family. */
    public static final String THREAD_PREFIX = "z9x";

    // ---- HalController
    /** HalController: what this family's vendor expects at power-on. */
    static Handshake handshake(HalController hc) {
        return new HidlHandshake(hc);
    }

    /**
     * HalController, keystone thread: "Auto keystone now" of the user is refused, with its notice, in a top-speed game and in
     * 3D, as the stock autoKeystone does. "Fit to screen now" has no such rule.
     */
    static boolean keystoneRefused(Context app, GmpfClient g, Gmpf2Client g2) {
        RefusalReason w = PanelRules.keystone(RuleNotes.readKeystone(g, g2));
        if (w == RefusalReason.NONE) return false;
        Log.i("LumenHal", "keystone refused: stock rule " + w);
        RuleNotes.show(app, app.getString(R.string.panel_ak_now), w, false);
        return true;
    }

    /** HalController, HAL thread: the vendor saw the picture leave the screen (event 120): a hint names "Fit to screen now". */
    static void offerCurtainFit(Context app) {
        Ui.toastLong(app, R.string.toast_curtain_offer);
    }

    // ---- ManualFocusWindow: the HAL state before the window opens and once it is on screen, its focus motor
    /** ManualFocusWindow.open: true (and the notice shown) while the HAL is not connected. */
    static boolean focusOpenRefused(Context ctx) {
        if (!HalController.get(ctx).isConnected()) { Ui.toast(ctx, R.string.toast_not_ready); return true; }
        return false;
    }

    /** ManualFocusWindow.onOpened: nothing to refuse once the window is up. */
    static boolean focusResumeRefused(Context ctx) {
        return false;
    }

    /** ManualFocusWindow: the focus motor of this family's HAL. */
    static MotorController focusMotor(Context ctx) {
        return HalController.get(ctx).motor();
    }

    /** power.StandbyStateProvider "cec_wake": the CEC wake request of org.lumen.tvinput, answered by the cec module. */
    public static android.os.Bundle cecWake(Context ctx, android.os.Bundle extras) {
        return org.lumen.projector.cec.CecPolicy.onWakeRequest(extras);
    }

    /** The NUI fifo reader of the gmpf vendor service: 148 / 152 / 114 only with it up (eye/EyeGuard). */
    public static final String NUI_READY_PROP = org.lumen.projector.hal.GmpfClient.NUI_READY_PROP;

    public static boolean nuiReaderReady() {
        return org.lumen.projector.hal.GmpfClient.nuiReaderReady();
    }

    /** The vendor UI watchdog while the eye mask is up (114 / 115, eye/EyeWatchdog). Main thread. */
    public static void eyeWatchdog(boolean on) {
        org.lumen.projector.eye.EyeWatchdog.arm(on);
    }

    /** recents.RecentsActivity, the voice: the window of the eye protection is over the picture. */
    public static boolean eyeCovered(Context c) {
        return org.lumen.projector.eye.EyeGuard.isActive();
    }

    /**
     * The auto-keystone overlay (ak/AkOverlay): this family's stock draws the AK screens, ak/AkScreen, in the pattern the
     * unit's feature list picks (ControllerAkHost.forFeatures: the Z9X the config.yaml lattice, the RS 20 the board).
     */
    public static void akInstall(Context ctx) {
        org.lumen.projector.ak.AkScreen.install(ctx,
                org.lumen.projector.ak.ControllerAkHost.forFeatures(GmpfFeatureList.read(sModel)));
    }

    public static void akLocaleChanged() {
        org.lumen.projector.ak.AkScreen.onLocaleChanged();
    }

    public static boolean akActive() {
        return org.lumen.projector.ak.AkScreen.isActive();
    }

    public static boolean akEvent(int type, String value) {
        return org.lumen.projector.ak.AkScreen.onFocusEvent(type, value);
    }

    /** setup/SetupBridgeProvider: the device names of the ping reply (none: Setup offers its own), the remote module
     *  starts with the app (remote_state never says "starting"). */
    public static String[] setupNames() {
        return null;
    }

    public static final boolean REMOTE_STARTS_LATE = false;

    /** game/HdmiEventReceiver: the standby, the HDMI source, the relink and the game profile (game/HdmiEvents). */
    public static void hdmiEvent(Context ctx, android.content.Intent intent) {
        org.lumen.projector.game.HdmiEvents.onEvent(ctx, intent);
    }

    // ---- panel.RotatePanel (and the other adjustment cards): the family's HAL steps and how keys become steps
    /** Keys are queued and sent as few steps as possible (false: one step at a time between two fresh reads). */
    public static final boolean ADJUST_COALESCE = false;
    /** An adjustment card whose HAL open did not run within this time fails (0: no watchdog). */
    public static final long ADJUST_WATCHDOG_MS = 0;

    public static boolean adjustHalReady() { return Hal.isReady(); }

    public static org.lumen.projector.panel.RotateIo rotateIo(Context app, GmpfClient g, Gmpf2Client g2) {
        return new org.lumen.projector.panel.GmpfRotateIo(app, g, g2);
    }

    public static void rotateInstall(Context app) { org.lumen.projector.panel.GmpfRotateIo.install(app); }

}
