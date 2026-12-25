// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

/**
 * The stock X50 call sequences the menu runs (plain Java, host-tested). One sequence at a time on the menu's worker
 * thread (MenuActivity), never on the main thread (Gmpf refuses that).
 */
final class Sequences {
    private Sequences() {}

    /** The one Android write of the eye-protection switch (SystemProperties.set on the device, a map in the tests). */
    interface Props { void set(String key, String value); }

    /** Stock newsettings MoreRepository.setHumandetect writes this property after 61 (GmSystemManager.setProp). */
    static final String EYE_PROP = "persist.sys.humandetect.enable";
    /**
     * The switch as the last 62 read found it, for the in-trial installer (LumenDsuInstall Engine.EYE_PROP): "1" on (any
     * mode), "0" off, absent = never read this boot. Written only by {@link #eyeSwitch}.
     */
    static final String EYE_STATE_PROP = "sys.lumen.eye";

    /** Auto focus now: stock SystemUI FocusUIV2.autoFocus = sendFocusStatus(44) (the remote's focus key path). */
    static void autoFocus(Hal h) throws Exception {
        h.autoFocusKey();
    }

    /** The autofocus card is on screen: stock AutoMaticFA.initFocusAdjustView, after the first layout, sendFocusStatus(4). */
    static void afCardOpen(Hal h) throws Exception {
        h.focusCardStatus(Hal.FOCUS_STATUS_CARD_OPEN);
    }

    /** A card that sent 4 went away (vendor event 5 / 7 / 2, the 20 s timeout, a key): stock hideAutoMaticFaView 5 then 3. */
    static void afCardClosed(Hal h) throws Exception {
        h.focusCardStatus(Hal.FOCUS_STATUS_CARD_CLOSED);
        h.focusCardStatus(Hal.FOCUS_STATUS_CARD_DONE);
    }

    /**
     * The auto keystone screen drew step {@code type}: stock AK2Window uiDisplay(type) = uiAkDisplay(type), one per drawn
     * step (the core AkScreen decides when, AkSteps which).
     */
    static void akShown(Hal h, int type) throws Exception {
        h.uiAkDisplay(type);
    }

    /** The user stopped the autofocus on the card (BACK, LEFT, RIGHT): stock newVontrolAf sendFocusStatus(3) first. */
    static void afStop(Hal h) throws Exception {
        h.focusCardStatus(Hal.FOCUS_STATUS_CARD_DONE);
    }

    /**
     * Auto keystone now: stock newsettings KeyStoneManager.autoKeystone (settings caller, ACTION_AUTO_KEYSTONE) =
     * GmDisplayManager.autoKst(), nothing before or after it. The auto focus the tester saw is the vendor's own: its AK
     * runs an auto focus inside (HB: same stock caller, same call, vendor AF events inside the AK), so stock focuses
     * too. The byte is shown as text (Menu.akResultKey), never as a number; "Failed" when the call itself fails.
     */
    static int autoKeystone(Hal h) throws Exception {
        return h.autoKeystone();
    }

    /**
     * The chip half of the keystone reset: stock gmuiapi V3DisplayManager.setIChipReset() = correctKeystoneReset(0),
     * then switchKeystoneMode(0, 0) only if getCurrentKeystoneMode() reads 6. Alone it is the four-corner screen's
     * reset key ({@link #cornerReset}) and the top speed switch (HdmiSequences.gameSpeedTop); the menu's Reset row
     * sends the whole stock reset ({@link #keystoneReset}).
     */
    static boolean iChipReset(Hal h) throws Exception {
        h.keystoneReset();
        if (h.keystoneMode() == Hal.KEYSTONE_MODE_SWITCH_BACK) {
            h.keystoneModeNormal();
            return true;
        }
        return false;
    }

    /**
     * The menu's Reset keystone row = stock newsettings reset_keystone (KeyStoneViewModel RESET_KEYSTONE ->
     * KeyStoneManager.resetKeyStone(false), KeyStoneManager.java:252-275) on the X50 features
     * (mnt/vendor/xgimiconfig/G0111/feature/feature.xml): setIChipReset ({@link #iChipReset}), then
     * setLowConfigureKeyStoneValue(50) = V3 correctKeystone((byte) 50) (DisplayManager 11), stepless_zooming false = no
     * setResolution, support_optical_zoom true = zoomControl(5, 10) (DisplayManager 63, the lens home), then
     * setTiltShiftMove(13, 0f) (ProjectorFocusManager 88, the lens shift home): stock sends it when
     * getShiftProfessionalMode() reads 1 and otherwise when the unit is not commercial and support_tiltshift_type is
     * 1 / 2 / 3 (X50: 2, consumer), so on the X50 always; the professional-mode read changes nothing and is not sent.
     * DisplayManager 11 and ProjectorFocusManager 88 are unbanned for LumenProjector only (2026-11-10,
     * devices/g0111/research/unbanned_lumenprojector.tsv). The return value is the switch back of the chip half.
     */
    static boolean keystoneReset(Hal h) throws Exception {
        boolean back = iChipReset(h);
        h.keystoneLowDefault();
        h.zoomHome();
        h.lensShiftHome();
        return back;
    }

    /**
     * A switch: set, then read back every switch the set may have changed (the value the menu shows is always the
     * vendor's). Smart auto focus is two calls on stock: newsettings FocusRepository.setSmartAutoFocus =
     * setPowerOnAFUseDistance(z) and then FocusFunctionManager.setDisplacementFocus(z) = GmDeviceManager.setFocusAutoOnOff
     * = setAngTriggerAF(z).
     */
    static boolean toggle(Hal h, HalToggle t, boolean on) throws Exception {
        h.set(t, on);
        if (t == HalToggle.SMART_AF) h.moveAfSet(on);
        return h.get(t);
    }

    // ------------------------------------------------------------------ eye protection (user rows only)

    /**
     * The stock eye-protection switch, newsettings MoreRepository.setHumandetect(z) on the X50
     * (feature support_human_detect_mode = true): 61 setHumanDetectOnOff(z), then
     * GmSystemManager.setProp("persist.sys.humandetect.enable", String.valueOf(z)), then the mode read 127 for the
     * row; the switch is read back with 62.
     */
    static boolean eyeSet(Hal h, Props p, boolean on) throws Exception {
        h.eyeSwitchSet(on);
        p.set(EYE_PROP, String.valueOf(on));
        h.eyeMode();
        return eyeSwitch(h, p);
    }

    /**
     * The one read of the stock switch in this app (62 getHumanDetectOnOff, Env HumanDetect_OnOff, shared by every
     * system on the unit): every reader goes through here and publishes what it read in {@link #EYE_STATE_PROP}, so the
     * installer's copy is never older than the menu's last read (beta13: switched on in the quick menu, the copy still
     * said off from the boot and the installer refused).
     */
    static boolean eyeSwitch(Hal h, Props p) throws Exception {
        boolean on = h.eyeSwitch();
        try {
            p.set(EYE_STATE_PROP, on ? "1" : "0");
        } catch (RuntimeException e) {
            // a refused copy never fails the read: the installer then says the state is not known
        }
        return on;
    }

    /**
     * What persist.sys.humandetect.enable must be set to so that it follows the vendor's switch (62, Env
     * HumanDetect_OnOff, shared by every system on the unit), or null when it already does or 62 is unknown. The
     * property lives in each system's own /data and goes stale (t13 live: switched on again in stock, the DSU trial
     * still said false); the stock SystemUI HumanDetectUtils reads it with default "true".
     */
    static String eyePropFix(Boolean sw, String prop) {
        if (sw == null) return null;
        String want = String.valueOf(sw.booleanValue());
        return want.equals(prop == null ? "" : prop.trim()) ? null : want;
    }

    /**
     * At boot (App, BootReceiver): read 62 and make the property follow it (eyePropFix). Read only towards the vendor:
     * 61 / 126 are never sent here, the property is the only write. Returns the 62 value.
     */
    static boolean eyePropFollow(Hal h, Props p, String prop) throws Exception {
        boolean on = eyeSwitch(h, p);
        String fix = eyePropFix(on, prop);
        if (fix != null) p.set(EYE_PROP, fix);
        return on;
    }

    /** Stock MoreViewModel ACTION_EYE_PROJECT_FOLLOW (0) / _BE_AT_EASE (1): 126 setHumanDetectMode, read back 127. */
    static int eyeMode(Hal h, int mode) throws Exception {
        h.eyeModeSet(mode);
        return h.eyeMode();
    }

    // ------------------------------------------------------------------ projection mode (put mode)

    static boolean isCeiling(int put) {
        return put == Hal.PUT_FRONT_CEILING || put == Hal.PUT_REAR_CEILING;
    }

    static boolean isRear(int put) {
        return put == Hal.PUT_REAR_DESK || put == Hal.PUT_REAR_CEILING;
    }

    static final Placement[] PLACEMENTS = {Placement.AUTO, Placement.DESK, Placement.CEILING};

    /**
     * The radio stock shows checked (ProjectionRepository.isAutoTurn / isDress / isHoist): Auto while
     * getAutoVerticalTurn() (MotionDetectionManager 9) reads true, whatever the put mode (the orientation is not shown
     * under Auto: desk and ceiling are both unchecked); otherwise desk for put mode 0 / 2, ceiling for 1 / 3; null =
     * none checked (a put mode outside 0..3).
     */
    static Placement shownPlacement(boolean auto, int put) {
        if (auto) return Placement.AUTO;
        if (put == Hal.PUT_FRONT_DESK || put == Hal.PUT_REAR_DESK) return Placement.DESK;
        if (isCeiling(put)) return Placement.CEILING;
        return null;
    }

    /**
     * OK on the Auto radio: stock ChoiceCell click flips its check (CellFactory: setCheck(!getIsCheck())), and
     * PROJECTION_SETTINGS_AUTO_TURN passes it on (setAutoVerticalTurnV5(data.isCheck())): Auto unchecked -> on, Auto
     * already checked -> off.
     */
    static boolean autoTurnTarget(boolean autoNow) {
        return !autoNow;
    }

    /** MotionDetectionManager 9 read back after an Auto change: up to AUTO_READ_TRIES reads AUTO_READ_GAP_MS apart. */
    static final int AUTO_READ_TRIES = 8;
    static final long AUTO_READ_GAP_MS = 150;

    /**
     * Stock ProjectionRepository.setAutoVerticalTurnV5(on): ProjectionManager.setAutoVerticalTurn(on) =
     * MotionDetectionManager 8 setAutoReverse(on) and nothing else (no put mode, no dialog; the radios then show Auto,
     * or desk / ceiling from the put mode when off). The only sender of setAutoReverse(true). Lumen reads 9 back (no
     * stock call: stock posts the value it sent) until it reports the target. Returns the state read back.
     */
    static boolean autoTurn(Hal h, boolean on, Pause pause) throws Exception {
        if (on) h.autoReverseOn();
        else h.autoReverseOff();
        boolean now = h.autoReverse();
        for (int i = 1; i < AUTO_READ_TRIES && now != on; i++) {
            pause.ms(AUTO_READ_GAP_MS);
            now = h.autoReverse();
        }
        return now;
    }

    /**
     * Desk (10) or ceiling (11): stock ProjectionRepository.setProjectorPutModeV5: the put mode read once, the new one
     * keeps front / rear, then ProjectionManager.setAutoVerticalTurn(false) = MotionDetectionManager 8
     * setAutoReverse(false) (this is how stock leaves Auto through the desk / ceiling radios), then setProjectorPutMode.
     * Returns the put mode read back.
     */
    static int placement(Hal h, boolean ceiling) throws Exception {
        int cur = h.putMode();
        int b;
        if (cur == Hal.PUT_FRONT_DESK || cur == Hal.PUT_FRONT_CEILING) b = ceiling ? Hal.PUT_FRONT_CEILING : Hal.PUT_FRONT_DESK;
        else b = ceiling ? Hal.PUT_REAR_CEILING : Hal.PUT_REAR_DESK;
        h.autoReverseOff();
        h.putModeSet(b);
        return h.putMode();
    }

    /**
     * Stock ProjectionViewModel PROJECTION_SETTINGS_HOIST on the X50 (feature unsupported_inversion_functions =
     * 1_1_1_0_1_1: getHasNotSupportFunUnderHoisting true, getSupportTimelyAKUnderHoisting true): already on the
     * ceiling = no dialog; otherwise the confirm dialog's "change" = setProjectorPutModeV5(11) and then
     * setPushPullScreenOnOff(false) (setAccTriggerAK(false) is skipped: timely AK is supported). The dialog is the UI's.
     * The rule reads the put mode only, Auto or not: under Auto with the put mode on 1 / 3 the ceiling radio switches
     * at once (V5(11): Auto off, put mode kept), on 0 / 2 it asks first, as stock.
     */
    static boolean ceilingNeedsConfirm(int put) {
        return !isCeiling(put);
    }

    static int ceilingConfirmed(Hal h) throws Exception {
        int r = placement(h, true);
        h.pushPullScreenOff();
        return r;
    }

    /** Stock ProjectionRepository.setRearProjection(isTurn): desk 0 / 2, ceiling 1 / 3. Returns the put mode read back. */
    static int rear(Hal h, boolean on) throws Exception {
        int cur = h.putMode();
        int b = Hal.PUT_REAR_DESK;
        if (cur != Hal.PUT_FRONT_DESK && cur != Hal.PUT_REAR_DESK) b = on ? Hal.PUT_REAR_CEILING : Hal.PUT_FRONT_CEILING;
        else if (!on) b = Hal.PUT_FRONT_DESK;
        h.putModeSet(b);
        return h.putMode();
    }

    // ------------------------------------------------------------------ manual four-corner keystone

    /**
     * The stock arrow probe (KeyStoneWind.setCorrectKeystone(key, isCheck = true)): 16 read, the corner moved one step
     * ({@code stepX} / {@code stepY}: the screen's org.lumen.menu.KeystoneStep, stock or pixel), 64 check; nothing
     * applied. With pixel steps the probe asks for the pixel move, so a corner a stock step from the limit still moves.
     */
    static boolean cornerCanMove(Hal h, int corner, KeystoneDir d, float stepX, float stepY) throws Exception {
        Keystone.Grid g = h.keystoneGet();
        return h.keystoneCheck(Keystone.move(g, corner, d, stepX, stepY));
    }

    /**
     * One corner key: the stock arrow for that direction must be on (the probe above); then
     * KeyStoneWind.setCorrectKeystone(key, false): 16 read, the corner moved, 15 apply, 64 check (the stock "limit").
     * The same calls in pixel steps, only the coordinates move by 1 (DisplayManager 15 takes whole pixels).
     */
    static CornerResult cornerMove(Hal h, int corner, KeystoneDir d, float stepX, float stepY) throws Exception {
        if (!cornerCanMove(h, corner, d, stepX, stepY)) return CornerResult.LIMIT;
        Keystone.Grid m = Keystone.move(h.keystoneGet(), corner, d, stepX, stepY);
        h.keystoneApply(m);
        h.keystoneCheck(m);
        return CornerResult.MOVED;
    }

    /**
     * The stock reset key of the four-corner screen: newsettings KeyStoneWind.onKey, KEYCODE_MENU (82) on ACTION_UP with
     * feature support_laser_device false (the X50) = KeyStoneManager.setCorrectKeystoneReset() =
     * GmDisplayManager.setIChipReset(), the same calls as {@link #iChipReset} and nothing else (no
     * setLowConfigureKeyStoneValue, zoom or lens shift), then onKeyEnter(false): the focused corner stays and its
     * arrows are probed again (the UI's). On the X50 remote (persist.xgimi.rc.version B970C, SystemUtils.isNewRc) the
     * stock shows the gear-with-menu icon and long_press_reset "hold to restore the default picture": holding the gear
     * sends MENU.
     */
    static boolean cornerReset(Hal h) throws Exception {
        return iChipReset(h);
    }

    // ------------------------------------------------------------------ level angles (read only)

    /**
     * Stock newsettings AngleMonitorDialog.refreshAngle (X50 settings tree node angle_monitor, title
     * horizontal_level_installation_assistance): GmDeviceManager.getMotionAttitude() = MotionDetectionManager 25, a
     * value above 180 has 360 taken off, the horizontal angle (horizontal_angle) is the roll and the vertical angle
     * (vertical_angle, 俯仰角度) the pitch. Returns {horizontal, vertical}, null when the vendor has no reading.
     */
    static float[] levelAngles(Hal h) throws Exception {
        float[] a = h.attitude();
        if (a == null || a.length < 2) return null;
        return new float[] {wrapAngle(a[0]), wrapAngle(a[1])};
    }

    static float wrapAngle(float a) {
        return a > 180.0f ? a - 360.0f : a;
    }

    /** Stock AngleMonitorDialog.keepHeartBeat: setMotionACalEnable(true) again every 5 s while it is open. */
    static final long ANGLE_HEARTBEAT_MS = 5_000;

    /**
     * The calls stock newsettings AngleMonitorDialog sends around its level angles (approved for t14), one watch per
     * menu: {@link #start} when the angle rows come on screen = show(): getAccTriggerAK() (MotionDetectionManager 7)
     * and, when it reads on, temporarySwitchTrigger(2, false) (the move-triggered auto keystone paused), then
     * setMotionACalEnable(true); {@link #beat} every ANGLE_HEARTBEAT_MS = keepHeartBeat: setMotionACalEnable(true);
     * {@link #stop} when they leave the screen or the menu = dismiss(): setMotionACalEnable(false), then
     * temporarySwitchTrigger(2, true) only if start paused it. Plain Java, host-tested; the menu calls it on its one
     * worker thread.
     */
    static final class AngleWatch {
        private final Hal h;
        private boolean active;
        private boolean akPaused;

        AngleWatch(Hal h) {
            this.h = h;
        }

        boolean active() {
            return active;
        }

        void start() throws Exception {
            if (active) return;
            active = true;
            akPaused = h.get(HalToggle.MOVE_AK);
            if (akPaused) h.moveAkTriggerSet(false);
            h.motionCalSet(true);
        }

        void beat() throws Exception {
            if (active) h.motionCalSet(true);
        }

        void stop() throws Exception {
            if (!active) return;
            active = false;
            boolean resume = akPaused;
            akPaused = false;
            try {
                h.motionCalSet(false);
            } finally {
                if (resume) h.moveAkTriggerSet(true);
            }
        }
    }

    // ------------------------------------------------------------------ picture page

    /**
     * The picture modes the X50 stock offers for SDR / HDR / HDR10 pictures (Home, apps and HDMI), in its order: the
     * X50 settings tree (newsettings res raw/settings_tree_product_dianapro, ro.product.name Product_dianapro) node
     * image_mode_4_state with each node's "other" id from res raw/picture: AI 10, sport 9, soft 24, IMAX Enhanced 2
     * (offered for IMAX Enhanced and HDR10 pictures only, its support list), Filmmaker 27, ISF day 38, ISF night 39,
     * colour accuracy 29, office 25. Left out: performance 5 (stock asks first with its overheating warning and a
     * brightness-boost switch), HDR Vivid 26 (HDR Vivid pictures only) and the two Dolby Vision modes (separate Dolby
     * path).
     */
    static final int[] PICTURE_MODES = {10, 9, 24, 2, 27, 38, 39, 29, 25};

    /** The vendor id of the stock performance picture mode (res raw/picture "图像模式-性能(5)"). */
    static final int PERFORMANCE_MODE = 5;

    /**
     * The RS30 Ultra Max's picture modes for SDR / HDR / HDR10 pictures, in its order: settings_tree_product_athena35ultramax
     * node image_mode_4_state with each node's "other" id from res raw/picture: AI 10, sport 9, IMAX Enhanced 2, movie 1
     * (image_mode_movice_v3), colour accuracy 29, bright 40 (image_mode_light_athena3), performance 5
     * (image_mode_performance, hide_lumens_performance=false). Stock asks first with its plain overheating warning
     * (PictureRepository.choiceImageModeWithWarning: G0155 feature.xml support_brightness_boost=0, so no Boost switch and
     * no Boost held by the vendor), then sends the same setPictureMode as for any mode (Mt9681Features.confirmFor). Left out
     * as on the X50: HDR Vivid 26 and the two Dolby Vision modes.
     */
    static final int[] RS30_PICTURE_MODES = {10, 9, 2, 1, 29, 40, PERFORMANCE_MODE};

    /**
     * The Dangbei S9 Ultra Max's (G0153) picture modes for SDR / HDR / HDR10 pictures, in its order:
     * settings_tree_product_optimusprime node image_mode_4_state (newsettings of its stock v6.9.26, a user report,
     * apps/core/lumen-menu/test/stock/picture_image.json) with each node's "other" id from res raw: AI 10,
     * movie 1 (image_mode_movice_v3_db), sport 9, colour accuracy 29, bright 40 (image_mode_brights_db), performance 5.
     * No IMAX Enhanced (its feature.xml support_imax false); Dangbei's picture master 37 has no Lumen row; the two Dolby
     * Vision modes are left out as on the RS30.
     */
    static final int[] G0153_PICTURE_MODES = {10, 1, 9, 29, 40, PERFORMANCE_MODE};

    /**
     * MIRA 4K and 4K Pro (settings_tree_product_bollywood / bollywoodpro, v1.3.1): image_mode_4_state with each node's
     * "other" id from res raw/picture: AI 10, sport 9, cinema 29 (image_mode_cinema_bollywood), gorgeous 0, eye care 41
     * (image_mode_keep_eye), office 25 (image_mode_office_platform_9270), performance 5. Left out as on the X50: HDR Vivid
     * (a signal's own mode). No Dolby Vision modes (feature.xml support_dolby_vision false).
     */
    static final int[] MIRA_PICTURE_MODES = {10, 9, 29, 0, 41, 25, PERFORMANCE_MODE};

    /**
     * AURA 3 Max (settings_tree_product_oscar, v1.3.1): AI 10, sport 9, colour accuracy 29 (image_mode_prof_color_accuracy),
     * cinema 7 (image_mode_cinema), gorgeous 0, Filmmaker 27, IMAX Enhanced 2, office 25, performance 5. Left out as on
     * the X50: HDR Vivid (a signal mode); the two Dolby Vision modes follow ModelMenu.dolbyModes.
     */
    static final int[] AURA_PICTURE_MODES = {10, 9, 29, 7, 0, 27, 2, 25, PERFORMANCE_MODE};

    /**
     * The TITAN Noir Pro's (H0062) picture modes for SDR / HDR / HDR10 pictures, in its order: the overseas tree
     * settings_tree_product_dianahypro (ro.product.name Product_dianahypro, the same tree in V1.2.54, V1.2.99 and the
     * X50 1.2.64 build) node image_mode_4_state with each node's "other" id from res raw/picture: standard 35
     * (image_mode_standard_hw), movie 29 (image_mode_movie_oversea_xw: the id the X50 tree names colour accuracy),
     * sport 9, Filmmaker 27, IMAX Enhanced 2, ISF day 38, ISF night 39, performance 5 (image_mode_performance, behind the stock
     * overheating warning as on the RS30; the stock dialog's Boost switch is not ported, the X50 family has no Boost
     * step). Left out as on the X50: the two Dolby Vision modes (Dolby pictures only, ModelMenu.dolbyModes). The tree has no AI, soft, colour accuracy, office or HDR Vivid mode
     * (stock analysis).
     */
    static final int[] TITAN_PICTURE_MODES = {35, 29, 9, 27, 2, 38, 39, PERFORMANCE_MODE};

    /** X50 picture modes in which the vendor refuses the dynamic black enhancement: PC 6, office 25, HDR Vivid 26. */
    static final int[] NO_DYNAMIC_BLACK_MODES = {6, 25, 26};

    /**
     * The picture mode list of the menu (the stock image_mode_4_state sub-page): the model's modes in stock order, plus the
     * mode the vendor reports now when it is not one of them (performance, HDR Vivid, ...), last, so the current mode is
     * always in the list and marked. AI 10, the factory default, is the first entry.
     */
    static int[] pickerModes(ModelMenu m, int current) {
        int[] modes = m.pictureModes();
        if (current < 0 || m.offered(current)) return modes;
        int[] l = java.util.Arrays.copyOf(modes, modes.length + 1);
        l[modes.length] = current;
        return l;
    }

    /** How often 34 is read after 33 until it reports the new mode, and the gap between two reads. */
    static final int PICTURE_READ_TRIES = 8;
    static final long PICTURE_READ_GAP_MS = 150;

    /** The vendor id of IMAX Enhanced (res raw/picture, stock PictureUtils.isIMAXImageMode: getPictureMode() == 2). */
    static final int IMAX_MODE = 2;

    /**
     * The reads after 33 into or out of IMAX Enhanced (24 reads, 150 ms apart: about 3.5 s). libxgimi applies neither
     * at once: Gmhal_TvCtrl::setPictureMode hands both to ImaxScene::HandlePictureModeSet, whose gm_imax_thread sleeps
     * 200 ms, waits 500 ms, then (into IMAX on HDR10 content) sends TV event 18 IMAX_LOGO_OFF and sets mode 2 only when
     * switchDisplayImax(true) answers it ({@link #imaxEventAnswered}, ImaxAnswer); out of IMAX it closes by itself after its
     * 200 ms and restores the saved mode. Eight reads (about 1 s) ended before, the menu said the write failed.
     */
    static final int IMAX_READ_TRIES = 24;

    /** The vendor's IMAX Enhanced TV event (libxgimi ImaxScene::imaxPolicyEvent, stock VideoHorizonUI / IMaxHelper type 18). */
    static final int TV_EVENT_IMAX = 18;

    /**
     * True for the TV events stock SystemUI answers with GmTvManager 124 switchDisplayImax(true)
     * (IMaxHelper.handleEvent): type 18 with IMAX_LOGO_ON (IMAX content, stock also shows its logo) or IMAX_LOGO_OFF
     * (IMAX Enhanced picked on HDR10 content). IMAX_SWITCH_WINDOW is stock's opt-in prompt (at most 3 times, switch only
     * on OK): no prompt here, so no answer, as when the prompt is declined.
     */
    static boolean imaxEventAnswered(int type, String msg) {
        return type == TV_EVENT_IMAX && ("IMAX_LOGO_ON".equals(msg) || "IMAX_LOGO_OFF".equals(msg));
    }

    /** A pause between two reads (SystemClock::sleep on the device, a recorder in the tests). */
    interface Pause { void ms(long ms); }

    /**
     * Stock PictureRepository.setImageMode for the mode picked in the list: the mode read (GmDisplayManager.getPictureMode
     * = 34(0)), nothing sent when it is already that one (or a mode this menu does not offer), else choiceLedMode =
     * GmDisplayManager.setPictureMode -> XgimiService MtkVideo setPictureMode = 33(0, id), then 34 read back until it
     * reports the new mode (at most PICTURE_READ_TRIES reads, PICTURE_READ_GAP_MS apart): t14 live showed the old
     * mode once right after a change (29 twice in a row), so one read is not the truth; into or out of IMAX Enhanced
     * {@link #IMAX_READ_TRIES} reads (the vendor's IMAX thread). Returns the last read.
     */
    static int pictureModeChoose(Hal h, ModelMenu m, int id, Pause pause) throws Exception {
        int cur = h.pictureMode();
        if (cur == id || !m.offered(id)) return cur;
        h.pictureModeSet(id);
        h.pictureModeWritten(id);
        int now = h.pictureMode();
        int tries = id == IMAX_MODE || cur == IMAX_MODE ? IMAX_READ_TRIES : PICTURE_READ_TRIES;
        for (int i = 1; i < tries && now != id; i++) {
            pause.ms(PICTURE_READ_GAP_MS);
            now = h.pictureMode();
        }
        return now;
    }

    /** Stock PictureViewModel / PictureFactory: the switch is on only when 174 reads 1. */
    static boolean dynamicBlackOn(int read) {
        return read == 1;
    }

    /**
     * Whether the dynamic black row can act in this picture mode (34): the vendor refuses it in the office / PC mode
     * and in HDR Vivid (libxgimi "office_mode_not_support_black_enhancement", "HDR Vivid ... 动态黑位增强"); the row
     * is greyed there and nothing is sent.
     */
    static boolean dynamicBlackAllowed(int pictureMode) {
        for (int m : NO_DYNAMIC_BLACK_MODES) if (m == pictureMode) return false;
        return true;
    }

    /**
     * Stock PictureViewModel switch case PICTURE_IMAGE_DYNAMIC_BLACK_BIT_ENHANCEMENT: setDynamicBlackType(on ? 1 : 0)
     * (DisplayManager 172; the vendor keeps it per input source and picture mode: t14 live, after 10 -> 9 the vendor
     * reported m_bEnable:0 for the new mode) and the switch from 174 read back. Stock never stores or re-applies the
     * user's choice per mode itself: after a mode change PictureRepository only re-reads 174 (refreshBlackEnhance), the
     * vendor restores the state of the new mode (libxgimi "currPicMode=%d, targetPicMode=%d; check and %s
     * dynamicblack state"); so this menu re-reads it too and sends nothing. No level (173): the X50 dynamicBlack.ini
     * forces level 1 and the stock switch never writes it. Returns the read-back state.
     */
    static boolean dynamicBlackSet(Hal h, boolean on) throws Exception {
        h.dynamicBlackSet(on);
        return dynamicBlackOn(h.dynamicBlack());
    }

    /**
     * The user's own write of the DBLE row (the picture settings row, the dynamic black page's switch, the old menu's
     * row; the quick menu and the favourite keys write the same rows): stock's write and read back
     * ({@link #dynamicBlackSet}), then DbleSwitch.user on the family's shared switch, so his on pauses Dynamic laser and
     * his choice is the one given back. The vendor's own re-applies and Lumen's picture holds write DBLE without this.
     * Returns the read-back state.
     */
    static boolean dynamicBlackUserSet(Hal h, boolean on) throws Exception {
        boolean now = Sequences.dynamicBlackSet(h, on);           // the one 172 site outside the adapter
        org.lumen.projector.dble.DbleSwitch.SHARED.user(now);
        return now;
    }

    /**
     * Stock PictureViewModel case PICTURE_IMAGE_MODE_DYNAMIC_CONTRAST: setTvDynamicContrastEnable(0, isCheck)
     * (GmTvManager 113), then getTvDynamicContrastEnable(0) (114) for the switch.
     */
    static boolean dynamicContrastSet(Hal h, boolean on) throws Exception {
        h.dynamicContrastSet(on);
        return h.dynamicContrast();
    }

    // ------------------------------------------------------------------ picture and sound

    /**
     * A picture item, stock PictureViewModel (GmDisplayManager.setPictureItem(type, value) -> XgimiService
     * MtkVideo.setPictureItem -> GmTvManager.setX(0, value)): one step left / right inside 0..100, read back.
     */
    /**
     * The light source level, stock newsettings brightness_adjustment (X50 tree projector_brightness_title, page
     * brightness_adjustment_progress, type 54, itemListMin 1, itemListMax 10): BrightnessManager.getLedLevel = 11 when
     * the boost is on (feature support_brightness_boost 2, isBoostMode = DisplayManager 152 getLensDispMode() == 1),
     * else DisplayManager 7 getDlpLumensLevel(). A model without the Boost (StockLight.boost false: the RS30,
     * support_brightness_boost 0) never reads 152, as stock BrightnessCell. -1 = unknown (a value outside 1..10): the
     * row then changes nothing.
     */
    static int lightRead(Hal h, boolean boost) throws Exception {
        if (boost && h.lensDispMode() == Hal.LENS_DISP_BOOST) return Hal.LIGHT_BOOST;
        int v = h.lightLevel();
        return v >= Hal.LIGHT_MIN && v <= Hal.LIGHT_MAX ? v : -1;
    }

    /**
     * One LEFT / RIGHT on the shown level, stock BrightnessRepository.setLedLight: RIGHT +1 below itemListMax, LEFT -1
     * above itemListMin, the bounds stay. The boost (11) and an unknown level stay as they are: the Boost step is its
     * own two-press step (the shared menu's Boost edge, {@link #boostSet}).
     */
    static int lightNext(int shown, int dir) {
        if (shown < Hal.LIGHT_MIN || shown > Hal.LIGHT_MAX) return shown;
        return dir < 0 ? Math.max(Hal.LIGHT_MIN, shown - 1) : Math.min(Hal.LIGHT_MAX, shown + 1);
    }

    /** Stock jobDelay (BrightnessRepository C05252): the level is sent 200 ms after the last LEFT / RIGHT. */
    static final long LIGHT_SEND_DELAY_MS = 200;

    /**
     * The send after the delay: BrightnessManager.setLedLight(level) = DisplayManager 6 setDlpLumensLevel((byte) level),
     * only for 1..10 and, on a model with the Boost, only while 152 still reads it off, then the level is read back for
     * the row. Not sent:
     * MiddlewareManager.syncBrightness (SystemManager 230 setConsoleCmd(5, level), the RS232 mirror; Lumen sends no
     * RS232 sync) and setBrightnessAdapt(false) (the ambient light switch DisplayManager 59, banned; the owner keeps
     * the ambient light out).
     */
    static int lightSend(Hal h, int level, boolean boost) throws Exception {
        if (level < Hal.LIGHT_MIN || level > Hal.LIGHT_MAX) return lightRead(h, boost);
        if (boost && h.lensDispMode() == Hal.LENS_DISP_BOOST) return Hal.LIGHT_BOOST;
        h.lightLevelSet(level);
        return lightRead(h, boost);
    }

    /**
     * The stock Boost switch of a support_brightness_boost 2 model (newsettings BrightnessCell.startBoostMode /
     * exitBoostMode, X50 1.2.64, TITAN 1.2.99): GmDisplayManager.setLensDispMode(1 on / 0 off), then setLedLevel(11 / 10)
     * = 200 ms later (jobDelay, {@link #LIGHT_SEND_DELAY_MS}) BrightnessManager.setLedLight = DisplayManager 6. Read back
     * by 152; true = the Boost is on now. The refusals before it (3D on, an IMAX video when switching on) are the
     * caller's (X50PictureRows). Not sent, as for the level: MiddlewareManager.syncBrightness (the RS232 mirror).
     */
    static boolean boostSet(Hal h, boolean on, Pause pause) throws Exception {
        h.lensDispModeSet(on ? Hal.LENS_DISP_BOOST : Hal.LENS_DISP_NORMAL);
        pause.ms(LIGHT_SEND_DELAY_MS);
        h.lightLevelSet(on ? Hal.LIGHT_BOOST : Hal.LIGHT_MAX);
        return h.lensDispMode() == Hal.LENS_DISP_BOOST;
    }

    /**
     * The dynamic black level tuning as the stock slider shows it (VibrantCorrectDialog.getCurValue:
     * getVibrantHDRXCoeff() * 2000, a two-way slider -40..40): the step, or null outside it (no value invented).
     */
    static Integer blackTuningRead(Hal h) throws Exception {
        double d = h.blackTuning() * Hal.BLACK_TUNING_SCALE;
        if (Double.isNaN(d) || d < Hal.BLACK_TUNING_MIN - 0.5 || d > Hal.BLACK_TUNING_MAX + 0.5) return null;
        return (int) Math.round(d);
    }

    /**
     * One step of the tuning slider sent as stock does on each LEFT / RIGHT (setValue(step / 2000)), then read back.
     * Steps outside -40..40 are not sent.
     */
    static Integer blackTuningSend(Hal h, int step) throws Exception {
        if (step < Hal.BLACK_TUNING_MIN || step > Hal.BLACK_TUNING_MAX) return blackTuningRead(h);
        h.blackTuningSet(step / Hal.BLACK_TUNING_SCALE);
        return blackTuningRead(h);
    }

    /**
     * The stock iris values (picture.json map of the iris tree nodes picture_iris_ring_adjustment_diana and _athena3ultramax,
     * the same keys, StockLight holds each model's order): 0 dynamic, f/2.0, f/3.0, f/4.0, f/5.5, f/7.0, then the
     * single iris of picture_iris_ring_adjustment_athena3 (f/2.0, f/3.5, f/5.0, dynamic): f/3.5, f/5.0. The vendor
     * keeps one value for every picture mode but performance and office
     * (pq database settings_sto_mapping aperture_f_num_general, settings_field_info), factory default 0.
     */
    static final int[] IRIS_LEVELS = {0, 20, 30, 40, 55, 70, 35, 50};
    /** f/2.0, the iris every picture mode takes. */
    static final int IRIS_F2 = 20;

    static boolean isIrisLevel(int v) {
        for (int l : IRIS_LEVELS) if (l == v) return true;
        return false;
    }

    /**
     * A pick on the iris row, stock PictureViewModel ACTION_PICTURE_IRIS_RING_ADJUSTMENT_CHILD: PictureRepository
     * .setIrisRing(value) = GmTvManager 199 SetIrisLevel(value), then getIrisRing posts GetIrisLevel (200) for the row.
     * Only a stock value is sent.
     */
    static int irisSend(Hal h, int level) throws Exception {
        if (!isIrisLevel(level)) return h.irisLevel();
        h.irisLevelSet(level);
        return h.irisLevel();
    }

    /** Stock PictureUtils.isOfficeImageMode (office and PC) and isPerformanceImageMode, by vendor picture mode. */
    static final int[] OFFICE_MODES = {6, 25};

    /**
     * Why the iris may not take {@code level} in {@code pictureMode}, or null. Stock newsettings SettingMutexManager.mutex
     * refuses every iris node in the office and the performance picture mode with its own toast (the same code in the
     * X50 1.2.64, TITAN 1.2.99 and RS30 1.1.42 builds). After that the model's vendor rule (StockLight.irisOnlyF2: the
     * RS30 pq database takes only f/2.0 in its picture modes 5, 25 and 40, SystemUI then shows
     * display_aperture_blocked_by_picmode_tip). Nothing is sent when a reason is given.
     */
    static String irisRefusal(int pictureMode, int level, StockLight light) {
        for (int m : OFFICE_MODES) if (m == pictureMode) return X50MenuTokens.R_IRIS_OFFICE;
        if (pictureMode == PERFORMANCE_MODE) return X50MenuTokens.R_IRIS_PERFORMANCE;
        if (light != null && light.irisOnlyF2(pictureMode) && level != IRIS_F2) return X50MenuTokens.R_IRIS_PICTURE_MODE;
        return null;
    }

    /** {@link #irisLock}: no level in particular, the row as a whole. */
    private static final int ANY_IRIS = -1;

    /**
     * Why the iris row is closed as a whole in {@code pictureMode}, or null: stock SettingMutexManager.mutex refuses
     * every iris value in the office and the performance picture mode, and the model's vendor rule
     * (StockLight.irisOnlyF2, the RS30 bright mode 40) holds the iris at f/2.0. In each case the row (the page row and
     * the quick menu slider) is drawn closed and each press answers that toast (2026-11-18: greyed on the RS30
     * in the bright mode, never a step that snaps back).
     */
    static String irisLock(int pictureMode, StockLight light) {
        return irisRefusal(pictureMode, ANY_IRIS, light);
    }

    static int pictureStep(Hal h, PictureItem item, int dir) throws Exception {
        int v = h.pictureGet(item);
        int n = Math.max(Hal.PICTURE_MIN, Math.min(Hal.PICTURE_MAX, v + (dir < 0 ? -1 : 1)));
        if (n != v) h.pictureSet(item, n);
        return h.pictureGet(item);
    }

    /**
     * The sound modes the X50 stock offers, in its order: the X50 settings tree (newsettings res raw
     * settings_tree_product_dianapro = res/k0.json) node sound_effect lists sound_mode_ai, _music, _movie, _karaoke,
     * _sports, _standard, i.e. the stock SoundEnum values AI 3 (MODE_AUTO, text sound_mode_ai), music 2, movie 1,
     * karaoke 4, sports 12, standard 20 (SoundHelper.setSoundMode -> GmAudioManager.setSoundEffect(mode) -> gmuiapi V3
     * setSoundEffect((byte) mode) = GmAudioManager 6 setSoundeffect). The other SoundEnum values (news 5, vocal 21,
     * game 22) have no node on the X50 and are never sent: the vendor keeps the mode in the store stock shares.
     */
    static final int[] SOUND_MODES = {3, 2, 1, 4, 12, 20};

    static boolean isStockSoundMode(int m) {
        for (int s : SOUND_MODES) if (s == m) return true;
        return false;
    }

    /**
     * The next / previous X50 sound mode after the one the vendor reads, read back. A mode the X50 list does not have
     * (news, vocal, game written by an older build) steps to the first (next) or the last (previous) entry.
     */
    static int soundStep(Hal h, int dir) throws Exception {
        int cur = h.soundEffect();
        int i = -1;
        for (int k = 0; k < SOUND_MODES.length; k++) if (SOUND_MODES[k] == cur) i = k;
        int n;
        if (i < 0) n = SOUND_MODES[dir < 0 ? SOUND_MODES.length - 1 : 0];
        else n = SOUND_MODES[(i + (dir < 0 ? SOUND_MODES.length - 1 : 1)) % SOUND_MODES.length];
        h.soundEffectSet(n);
        return h.soundEffect();
    }
}
