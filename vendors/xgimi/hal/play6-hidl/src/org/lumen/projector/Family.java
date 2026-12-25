// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.content.Context;

import org.lumen.projector.host.KeyActions;
import org.lumen.projector.host.MenuParts;
import org.lumen.projector.host.ProjectorModules;
import org.lumen.projector.panel.Play6MenuParts;

/**
 * What the Play 6 HIDL family answers where a core class its recipe takes asks its family
 * (the core list devices/dragon_healthy/app/LumenProjector.aipq). It has
 * the members of those core classes; the other members of the gmpf families' Family join with the next folds.
 */
public final class Family {
    private Family() {}

    private static final ProjectorModules MODULES = new Play6Modules();
    private static final KeyActions KEYS = new Play6Keys();
    private static final MenuParts MENU = new Play6MenuParts();

    /** The parts of the app in their start order, behind the start gate. */
    public static ProjectorModules modules() { return MODULES; }

    /** What the keys of the remote do. */
    public static KeyActions keys() { return KEYS; }

    /** What the shared menu has here. */
    public static MenuParts menu() { return MENU; }

    /** The prefix of the core classes' log tags on this family. */
    public static final String TAG_PREFIX = "Lumen";
    /** The prefix of the core classes' thread names and preference files on this family. */
    public static final String THREAD_PREFIX = "p6";

    /**
     * game/GameMode: the t14 test build left the HDMI game mode type Manual; the HDMI input goes back to Auto, the stock
     * default, once (core game/GameTypeAuto, the move the gmpf families run per input).
     */
    public static final boolean GAME_TYPE_AUTO_ONCE = true;

    /** ManualFocusWindow: no mouse wheel on the lens (the Play 6 stock FocusAdjust has none). */
    public static final boolean FOCUS_WHEEL = false;

    /** ManualFocusWindow.open: true (and the notice shown) while the Hal facade is not ready (start gate, IGmpf). */
    static boolean focusOpenRefused(Context ctx) {
        if (!Hal.isReady()) { Ui.toast(ctx, R.string.toast_not_ready); return true; }
        return false;
    }

    /** ManualFocusWindow.onOpened: the same readiness check as {@link #focusOpenRefused}. */
    static boolean focusResumeRefused(Context ctx) {
        return focusOpenRefused(ctx);
    }

    /** ManualFocusWindow: the focus motor (thread p6-motor). */
    static MotorController focusMotor(Context ctx) {
        return Play6Motor.get(ctx);
    }

    /** power.StandbyStateProvider "cec_wake": the CEC wake request of org.lumen.tvinput, answered by the cec module. */
    public static android.os.Bundle cecWake(Context ctx, android.os.Bundle extras) {
        return org.lumen.projector.cec.CecPolicy.onWakeRequest(extras);
    }

    /** The NUI fifo reader of the Play 6 vendor service: 148 / 152 only with it up (eye/EyeGuard). */
    public static final String NUI_READY_PROP = org.lumen.projector.hal.Play6Gmpf.NUI_READY_PROP;

    public static boolean nuiReaderReady() {
        return org.lumen.projector.hal.Play6Gmpf.nuiReaderReady();
    }

    /** No vendor UI watchdog on the Play 6: 114 / 115 are banned there until its own review (Note A). */
    public static void eyeWatchdog(boolean on) {
    }

    /** mem.MemoryGuard: this boot's id (its once-per-boot work is stored with it). */
    public static String bootId() {
        return Hal.bootId();
    }

    /** recents.RecentsActivity, the voice: the window of the eye protection is over the picture. */
    public static boolean eyeCovered(Context c) {
        return org.lumen.projector.eye.EyeGuard.isActive();
    }

    /**
     * The auto-keystone overlay (ak/AkOverlay): the Play 6 vendor runs its real-time AK with no app, the overlay is
     * never up and the AK events (105-118, 120) are only logged with the time since the previous one of the same run
     * (a pause of {@value #AK_RUN_GAP_MS} ms starts a new run), so the log shows which events arrive and how far apart.
     */
    public static void akInstall(Context ctx) {}

    public static void akLocaleChanged() {}

    public static boolean akActive() {
        return false;
    }

    private static final long AK_RUN_GAP_MS = 10_000;
    /** Main thread state. */
    private static long sAkLastAt = -1;
    private static int sAkRunEvents;

    public static boolean akEvent(int type, String value) {
        long now = android.os.SystemClock.elapsedRealtime();
        boolean newRun = sAkLastAt < 0 || now - sAkLastAt > AK_RUN_GAP_MS;
        sAkRunEvents = newRun ? 1 : sAkRunEvents + 1;
        android.util.Log.i("LumenFocus", "AK event type=" + type + (value == null || value.isEmpty() ? "" : " value=" + value)
                + (newRun ? " (new run)" : " (+" + (now - sAkLastAt) + " ms, #" + sAkRunEvents + ")"));
        sAkLastAt = now;
        return false;
    }

    /**
     * setup/SetupBridgeProvider: what the Play 6 Setup may ask (manual keystone, the real-time keystone toggle; no fit
     * to screen, no curtain state), the device names of its ping reply (the product model, else the stock names) and
     * its remote module, which starts after the start gate (remote_state says "starting" until then).
     */
    public static boolean setupHas(String what) {
        return "kst_manual".equals(what) || Hal.T_MOVE_AK.equals(what);
    }

    private static final String[] SETUP_NAMES = {"XGIMI Play 6", "Play 6"};
    private static final String SETUP_BRAND = "XGIMI ";

    public static String[] setupNames() {
        String model = setupName(android.os.SystemProperties.get("ro.product.model", ""));
        if (model == null || model.contains("Z9X")) return SETUP_NAMES.clone();
        String shortName = model.startsWith(SETUP_BRAND) ? setupName(model.substring(SETUP_BRAND.length())) : null;
        return shortName == null || shortName.equals(model) ? new String[] {model} : new String[] {model, shortName};
    }

    private static String setupName(String raw) {
        if (raw == null) return null;
        String n = raw.trim().replaceAll("\\s+", " ");
        return n.isEmpty() || n.length() > 32 ? null : n;
    }

    public static final boolean REMOTE_STARTS_LATE = true;

    /**
     * game/HdmiEventReceiver: on the Play 6 every HDMI event of org.lumen.tvinput goes to its source/Play6Hdmi
     * ("session": the input window connects HDMI or gives it back; "cec_added" / "cec_removed" run the
     * game mode console check again while HDMI is shown). Main thread, nothing here calls the HAL.
     */
    public static void hdmiEvent(Context ctx, android.content.Intent intent) {
        org.lumen.projector.source.Play6Hdmi.onEvent(intent);
    }

    /**
     * Play6Modules: the device names the stock firmware and the base image leave (never a user's own name), and the
     * stock Bluetooth names (its "my device" default 我的Play 6, INUI_TV, XGIMI TV): they become the model name once.
     */
    public static final java.util.Set<String> STOCK_DEVICE_NAMES = new java.util.HashSet<>(java.util.Arrays.asList(
            "", "XGIMI TV", "AOSP TV on ARM", "INUI_TV"));
    public static final java.util.Set<String> STOCK_BT_NAMES = new java.util.HashSet<>(java.util.Arrays.asList(
            "我的Play 6", "我的Play6", "INUI_TV", "XGIMI TV", "AOSP TV on ARM"));

    // ---- panel.RotatePanel (and the other adjustment cards): the family's HAL steps and how keys become steps
    /** Keys are queued and sent as few steps as possible: IGmpf2 138 is slow on the Play 6. */
    public static final boolean ADJUST_COALESCE = true;
    /** An adjustment card whose HAL open did not run within this time fails. */
    public static final long ADJUST_WATCHDOG_MS = 6_000;

    public static boolean adjustHalReady() { return Hal.isReady() && Hal.hasGmpf2(); }


    public static org.lumen.projector.panel.RotateIo rotateIo(Context app, org.lumen.projector.hal.Play6Gmpf g,
            org.lumen.projector.hal.Play6Gmpf2 g2) {
        return org.lumen.projector.panel.Play6PanelIo.rotate(app, g, g2);
    }

    /** The Play 6 cards recover through Play6AdjustSession.install. */
    public static void rotateInstall(Context app) { }

    // ---- device.DeviceStateProvider: what Lumen Home asks
    /** The state that Battery has agreed on last; {@code present} is false before the first read. */
    public static org.lumen.projector.device.BatteryFacts battery() {
        org.lumen.projector.battery.Battery.State s = org.lumen.projector.battery.Battery.current();
        if (s == null) return new org.lumen.projector.device.BatteryFacts(null, false, false, false, false);
        return new org.lumen.projector.device.BatteryFacts(Device.hasBattery() ? s.level : null, Boolean.TRUE.equals(s.adapter),
                s.charging(), Boolean.TRUE.equals(s.full), Boolean.TRUE.equals(s.eco));
    }

    public static String[] unsupportedHomeTiles(Context c) { return Device.unsupportedHomeTiles(c); }

}
