// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

import org.lumen.projector.hal.HalToggle;

import java.util.function.LongConsumer;

/**
 * What the stock sends for the focus, the auto keystone, the resets, the placement and the level angles, in its order. Plain Java, one sequence at a time, never on
 * the main thread.
 */
public final class GeometrySequences {
    private GeometrySequences() {}

    /** Auto focus now: stock SystemUI FocusUIV2.autoFocus = sendFocusStatus(44) (the remote's focus key path). */
    public static void autoFocus(GeometryHal h) throws Exception {
        h.autoFocusKey();
    }

    /** The autofocus card is on screen: stock AutoMaticFA.initFocusAdjustView, after the first layout, sendFocusStatus(4). */
    public static void afCardOpen(GeometryHal h) throws Exception {
        h.focusCardStatus(GeometryHal.FOCUS_STATUS_CARD_OPEN);
    }

    /** A card that sent 4 went away (vendor event 5 / 7 / 2, the 20 s timeout, a key): stock hideAutoMaticFaView 5 then 3. */
    public static void afCardClosed(GeometryHal h) throws Exception {
        h.focusCardStatus(GeometryHal.FOCUS_STATUS_CARD_CLOSED);
        h.focusCardStatus(GeometryHal.FOCUS_STATUS_CARD_DONE);
    }

    /**
     * The auto keystone screen drew step {@code type}: stock AK2Window uiDisplay(type) = uiAkDisplay(type), one per drawn
     * step (the core AkScreen decides when, AkSteps which).
     */
    public static void akShown(GeometryHal h, int type) throws Exception {
        h.uiAkDisplay(type);
    }

    /** The user stopped the autofocus on the card (BACK, LEFT, RIGHT): stock newVontrolAf sendFocusStatus(3) first. */
    public static void afStop(GeometryHal h) throws Exception {
        h.focusCardStatus(GeometryHal.FOCUS_STATUS_CARD_DONE);
    }

    /**
     * Auto keystone now: stock newsettings KeyStoneManager.autoKeystone (settings caller, ACTION_AUTO_KEYSTONE) =
     * GmDisplayManager.autoKst(), nothing before or after it. The vendor's auto keystone runs an auto focus of its
     * own inside.
     */
    public static int autoKeystone(GeometryHal h) throws Exception {
        return h.autoKeystone();
    }

    /**
     * The byte autoKst() returns when the vendor took the request and the correction runs (X50 libxgimi
     * AK3_Process::startAutoKeystone; the HB with the same stock caller; stock ignores it). Any other: it did not start.
     */
    public static final int AK_STARTED = 1;

    /** What {@link #autoKeystoneIfFree} answers when it sent nothing; the vendor answers a byte. */
    public static final int AK_TAKEN = Integer.MIN_VALUE;

    /** {@link #autoKeystone}, which runs the focus and the zoom motor, only while nobody else has them (GeometryOwner). */
    public static int autoKeystoneIfFree(GeometryHal h) throws Exception { return ifFree(() -> autoKeystone(h)); }

    /** {@link GeometryHal#screenFit} from its start, an auto keystone that looks for the screen, by the same rule. The stock ignores the byte. */
    public static int screenFitIfFree(GeometryHal h) throws Exception { return ifFree(() -> h.screenFit(GeometryHal.FIT_START)); }

    private interface Run { int start() throws Exception; }

    private static int ifFree(Run r) throws Exception {
        Object run = new Object();
        if (!GeometryOwner.take(GeometryOwner.Tool.KEYSTONE, run)) return AK_TAKEN;
        try {
            return r.start();
        } finally {
            GeometryOwner.closed(run);
        }
    }

    /**
     * The chip half of the keystone reset: stock gmuiapi V3DisplayManager.setIChipReset() = correctKeystoneReset(0),
     * then switchKeystoneMode(0, 0) only if getCurrentKeystoneMode() reads 6. Alone it is the four-corner screen's
     * reset key ({@link #cornerReset}) and the top speed of a game (Gmpf.cornerReset); the menu's Reset row
     * sends the whole stock reset ({@link #keystoneReset}).
     */
    public static boolean iChipReset(GeometryHal h) throws Exception {
        h.keystoneReset();
        if (h.keystoneMode() == GeometryHal.KEYSTONE_MODE_SWITCH_BACK) {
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
     * DisplayManager 11 and ProjectorFocusManager 88 are allowed for LumenProjector only (devices/g0111/research/unbanned_lumenprojector.tsv). The return value is the switch back of the chip half.
     */
    public static boolean keystoneReset(GeometryHal h) throws Exception {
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
    public static boolean toggle(GeometryHal h, HalToggle t, boolean on) throws Exception {
        h.set(t, on);
        if (t == HalToggle.SMART_AF) h.moveAfSet(on);
        return h.get(t);
    }

    /** MotionDetectionManager 9 read back after an Auto change: up to AUTO_READ_TRIES reads AUTO_READ_GAP_MS apart. */
    public static final int AUTO_READ_TRIES = 8;
    public static final long AUTO_READ_GAP_MS = 150;

    /**
     * Stock ProjectionRepository.setAutoVerticalTurnV5(on): ProjectionManager.setAutoVerticalTurn(on) =
     * MotionDetectionManager 8 setAutoReverse(on) and nothing else (no put mode, no dialog; the radios then show Auto,
     * or desk / ceiling from the put mode when off). The only sender of setAutoReverse(true). Lumen reads 9 back (no
     * stock call: stock posts the value it sent) until it reports the target. Returns the state read back.
     */
    public static boolean autoTurn(GeometryHal h, boolean on, LongConsumer pause) throws Exception {
        if (on) h.autoReverseOn();
        else h.autoReverseOff();
        boolean now = h.autoReverse();
        for (int i = 1; i < AUTO_READ_TRIES && now != on; i++) {
            pause.accept(AUTO_READ_GAP_MS);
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
    public static int placement(GeometryHal h, boolean ceiling) throws Exception {
        int b = (ceiling ? Placement.CEILING : Placement.DESK).putMode(h.putMode());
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
    public static boolean ceilingNeedsConfirm(int put) {
        return !Placement.isCeiling(put);
    }

    public static int ceilingConfirmed(GeometryHal h) throws Exception {
        int r = placement(h, true);
        h.pushPullScreenOff();
        return r;
    }

    /** Stock ProjectionRepository.setRearProjection(isTurn): desk 0 / 2, ceiling 1 / 3. Returns the put mode read back. */
    public static int rear(GeometryHal h, boolean on) throws Exception {
        h.putModeSet(Placement.rearPutMode(h.putMode(), on));
        return h.putMode();
    }

    /**
     * The stock reset key of the four-corner screen: newsettings KeyStoneWind.onKey, KEYCODE_MENU (82) on ACTION_UP with
     * feature support_laser_device false (the X50) = KeyStoneManager.setCorrectKeystoneReset() =
     * GmDisplayManager.setIChipReset(), the same calls as {@link #iChipReset} and nothing else (no
     * setLowConfigureKeyStoneValue, zoom or lens shift); the focused corner stays. On the X50 remote (persist.xgimi.rc.version B970C, SystemUtils.isNewRc) the
     * stock shows the gear-with-menu icon and long_press_reset "hold to restore the default picture": holding the gear
     * sends MENU.
     */
    public static boolean cornerReset(GeometryHal h) throws Exception {
        return iChipReset(h);
    }

    /**
     * Stock newsettings AngleMonitorDialog.refreshAngle (X50 settings tree node angle_monitor, title
     * horizontal_level_installation_assistance): GmDeviceManager.getMotionAttitude() = MotionDetectionManager 25, a
     * value above 180 has 360 taken off, the horizontal angle (horizontal_angle) is the roll and the vertical angle
     * (vertical_angle, 俯仰角度) the pitch. Returns {horizontal, vertical}, null when the vendor has no reading.
     */
    public static float[] levelAngles(GeometryHal h) throws Exception {
        float[] a = h.attitude();
        if (a == null || a.length < 2) return null;
        return new float[] {wrapAngle(a[0]), wrapAngle(a[1])};
    }

    static float wrapAngle(float a) {
        return a > 180.0f ? a - 360.0f : a;
    }

    /** Stock AngleMonitorDialog reads the angles every 500 ms while it is open. */
    public static final long ANGLE_REFRESH_MS = 500;

    /** Stock AngleMonitorDialog.keepHeartBeat: setMotionACalEnable(true) again every 5 s while it is open. */
    public static final long ANGLE_HEARTBEAT_MS = 5_000;

    /**
     * The calls stock newsettings AngleMonitorDialog sends around its level angles, one watch per
     * menu: {@link #start} when the angle rows come on screen = show(): getAccTriggerAK() (MotionDetectionManager 7)
     * and, when it reads on, temporarySwitchTrigger(2, false) (the move-triggered auto keystone paused), then
     * setMotionACalEnable(true); {@link #beat} every ANGLE_HEARTBEAT_MS = keepHeartBeat: setMotionACalEnable(true);
     * {@link #stop} when they leave the screen or the menu = dismiss(): setMotionACalEnable(false), then
     * temporarySwitchTrigger(2, true) only if start paused it. Plain Java, host-tested; the menu calls it on its one
     * worker thread.
     */
    public static final class AngleWatch {
        private final GeometryHal h;
        private boolean active;
        private boolean akPaused;

        public AngleWatch(GeometryHal h) {
            this.h = h;
        }

        public boolean active() {
            return active;
        }

        public void start() throws Exception {
            if (active) return;
            active = true;
            akPaused = h.get(HalToggle.MOVE_AK);
            if (akPaused) {
                GeometryOwed.pauseMoveAk(GeometryOwed.ANGLES_AK);
                h.moveAkTriggerSet(false);
            }
            h.motionCalSet(true);
        }

        public void beat() throws Exception {
            if (active) h.motionCalSet(true);
        }

        public void stop() throws Exception {
            if (!active) return;
            active = false;
            boolean resume = akPaused;
            akPaused = false;
            try {
                h.motionCalSet(false);
            } finally {
                if (resume) GeometryOwed.resumeMoveAk(GeometryOwed.ANGLES_AK, () -> h.moveAkTriggerSet(true));
            }
        }
    }
}
