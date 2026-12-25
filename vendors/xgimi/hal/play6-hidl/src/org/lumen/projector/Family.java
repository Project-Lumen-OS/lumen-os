// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.content.Context;

/**
 * What the Play 6 HIDL family answers where a core class its recipe takes asks its family
 * (the core list devices/dragon_healthy/app/LumenProjector.aipq). It has
 * the members of those core classes; the other members of the gmpf families' Family join with the next folds.
 */
public final class Family {
    private Family() {}

    /** The prefix of the core classes' log tags on this family. */
    public static final String TAG_PREFIX = "Lumen";
    /** The prefix of the core classes' thread names and preference files on this family. */
    public static final String THREAD_PREFIX = "p6";

    /**
     * game/GameMode: the t14 test build left the HDMI game mode type Manual; the HDMI input goes back to Auto, the stock
     * default, once (core game/GameTypeAuto, the move the gmpf families run per input).
     */
    public static final boolean GAME_TYPE_AUTO_ONCE = true;

    /** voice.AssistantHost: the weak GPU of the Play 6, the assistant runs without its heavy animations. */
    public static final boolean ASSIST_LOW_POWER = true;
    /** lumen-hdmi InactiveSleep: sleep on the watched device's <Inactive Source> when it is not back in 5 s and no key
     *  was pressed. Off until the maintainer decides (2026-11-26); RelinkHost.inactiveSourceSleep reads it. */
    public static final boolean INACTIVE_SOURCE_SLEEP = false;

    /** voice.AssistantHost: the keystone the assistant asks for (326 autoKst through the Hal facade). */
    public static void assistKeystone(Context c) {
        Hal.requestKeystone(c);
    }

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
        return MotorController.get(ctx);
    }

    // ---- power.StandbyStateProvider (apps/LumenProjector/core): the lamp-only standby state and the CEC wake request
    /** power.StandbyStateProvider: the lamp-only standby is on (also while a standby of this boot waits to re-enter). */
    public static boolean standbyActive() {
        return org.lumen.projector.power.LampStandby.isActive();
    }

    /** remote/ProjectorRemoteHost: a power off from the lamp-only standby path is under way. */
    public static boolean standbyShutdownInFlight() {
        return org.lumen.projector.power.LampStandby.shutdownInFlight();
    }

    /** power.StandbyStateProvider "cec_wake": the CEC wake request of org.lumen.tvinput, answered by the cec module. */
    public static android.os.Bundle cecWake(Context ctx, android.os.Bundle extras) {
        return org.lumen.projector.cec.CecFrameworkWake.onWakeRequest(ctx, extras);
    }

    /** The NUI fifo reader of the Play 6 vendor service: 148 / 152 only with it up (eye/EyeGuard). */
    public static final String NUI_READY_PROP = org.lumen.projector.hal.Play6Gmpf.NUI_READY_PROP;

    public static boolean nuiReaderReady() {
        return org.lumen.projector.hal.Play6Gmpf.nuiReaderReady();
    }

    /** No vendor UI watchdog on the Play 6: 114 / 115 are banned there until its own review (Note A). */
    public static void eyeWatchdog(boolean on) {
    }

    /** power.SleepTimer: no lamp step during the timer fade on the Play 6 (the Z9X TimerLamp is plan P2). */
    public static final boolean TIMER_LAMP = false;

    public static void timerLampDown(Context app, int level, long ms) {
    }

    public static void timerLampRestore() {
    }

    /** KeyReceiver: stop a manual focus move (no-op unless something moves). */
    static void motorStop(Context ctx) {
        MotorController.stopIfAny();
    }

    /** KeyReceiver: a focus step key down (dir: stock LEFT 1, RIGHT 0) on the focus motor (p6-motor; nothing moves
     *  before the start gate): the first press starts it, a repeat feeds its 700 ms watchdog. */
    static void focusStep(Context ctx, int dir, boolean firstDown) {
        MotorController motor = MotorController.get(ctx);
        if (firstDown) motor.start(dir);
        else motor.feed();
    }

    /** mem.MemoryGuard: this boot's id (its once-per-boot work is stored with it). */
    public static String bootId() {
        return Hal.bootId();
    }

    /** KeyReceiver: the eye mask's key rule (eye.EyeGuard): true = the key is the mask's. */
    static boolean eyeKey(android.view.KeyEvent ev) {
        return org.lumen.projector.eye.EyeGuard.onGlobalKey(ev);
    }

    /** KeyReceiver: the stock Turn off screen of this family (the menu's LampOff over power/LampOffHal). */
    static org.lumen.menu.LampOff lampOff(Context ctx) {
        return org.lumen.projector.power.LampOffHal.get(ctx);
    }

    /** KeyReceiver: the Focus key's manual focus screen. */
    static void openManualFocus(Context ctx) {
        ManualFocusWindow.open(ctx);
    }

    /** KeyReceiver: a focus step key while the start gate is closed or the HAL is not connected: "not ready", true. */
    static boolean focusStepRefused(Context ctx, boolean firstDown) {
        if (Hal.isReady()) return false;
        if (firstDown) Ui.toast(ctx, R.string.toast_not_ready);
        return true;
    }

    /** KeyReceiver: autofocus on the Focus key (1 s debounce inside). */
    static void requestAutofocus(Context ctx) {
        Hal.requestAutofocus(ctx);
    }

    /** KeyReceiver: the Play 6 installs from a PC only, no install guard. */
    static boolean installing() {
        return false;
    }

    /** KeyReceiver: no deep sleep notice on the Play 6. */
    static void strNoticeKey(Context ctx, android.view.KeyEvent ev) {
    }

    /** KeyReceiver: the remote power key (power/PowerKey: Android sleep only, no lamp-only standby). */
    static boolean powerKey(Context ctx, android.content.Intent intent, android.view.KeyEvent ev) {
        return org.lumen.projector.power.Play6PowerKey.onGlobalKey(ctx, intent, ev);
    }

    /**
     * KeyReceiver: the Play 6 key layout sends the remote's shortcut key (scancode 184) as the Ambient code; stock's
     * default for it on the Play 6 is "ambient light switch": the ambient speaker, then the next colour (Lumen 1.0.6).
     */
    static boolean isShortcutKey(android.view.KeyEvent ev) {
        return org.lumen.projector.speaker.SpeakerMode.isShortcutKey(ev);
    }

    static void shortcutKey(Context ctx) {
        org.lumen.projector.speaker.SpeakerMode.shortcutKey(ctx);
    }

    /** KeyReceiver: the gear long press (the menu profile's keys.gear_long; no game menu: the fallback). */
    static void gearLong(Context ctx, Runnable fallback) {
        org.lumen.projector.panel.Play6Menu.gearLong(ctx, fallback);
    }

    /** KeyReceiver: Android's screensaver switch (Settings.Secure.SCREENSAVER_ENABLED, default on as in the framework). */
    static boolean dreamEnabled(Context ctx) {
        return android.provider.Settings.Secure.getInt(ctx.getContentResolver(), "screensaver_enabled", 1) == 1;
    }

    /** audio.AudioOutputChoice: a plug of the 3.5 mm jack is reported by the kernel (an Auto candidate). */
    public static final boolean JACK_SENSED = true;
    /** audio.AudioOutputChoice: no digital output format on the Play 6 (no ARC output, no format row). */
    public static final boolean DIGITAL_FORMAT = false;
    /** audio.AudioOutputChoice: the selected row is the stored output while it is listed. */
    public static final boolean SELECTION_ROUTED = false;
    /** audio.AudioOutputChoice: the Play 6 boot receiver is frozen (check_handshake), so the boot re-apply is timed. */
    public static final long AUDIO_REAPPLY_MS = 30_000L;

    public static void registerAudioDevices(Context app, android.media.AudioDeviceCallback cb, android.os.Handler h,
            String tag) {
        app.getSystemService(android.media.AudioManager.class).registerAudioDeviceCallback(cb, h);
    }

    /** audio.AudioOutputChoice: nothing to wait for on the jack (the kernel reports its plug). */
    public static boolean jackKeep(android.media.AudioManager am, android.media.audiopolicy.AudioProductStrategy media, org.lumen.projector.audio.AudioOutputKind chosen, String why) {
        return false;
    }

    public static void jackSettle(android.media.AudioManager am, android.media.audiopolicy.AudioProductStrategy media, org.lumen.projector.audio.AudioOutputKind chosen, String why) {
    }

    public static boolean earcLinked() {
        return false;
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
     * game/HdmiEventReceiver: on the Play 6 every HDMI event of org.lumen.tvinput goes to its source/HdmiSource
     * ("session": IGmpf 698 connects HDMI to the video window or gives it back; "cec_added" / "cec_removed" run the
     * game mode console check again while HDMI is shown). Main thread, nothing here calls the HAL.
     */
    public static void hdmiEvent(Context ctx, android.content.Intent intent) {
        org.lumen.projector.source.HdmiSource.onHdmiEvent(ctx, intent);
    }

    /**
     * cec/CecFrameworkWake (lumen-cec CecSettings): the vendor's own "turn on with an HDMI device" flag, IGmpf 645 / 646
     * (devices/dragon_healthy/hal/codes.tsv), the stock calls of newsettings SignalRepository.
     */
    public static org.lumen.cec.CecWakeFlag.Vendor cecVendorWake() {
        return org.lumen.projector.cec.Play6CecWake.INSTANCE;
    }

    /** remote/ProjectorRemoteHost: this wake came from an HDMI device over CEC (cec/CecFrameworkWake). */
    public static boolean cecWakeActive() {
        return org.lumen.projector.cec.CecFrameworkWake.cecWakeActive();
    }

    /**
     * Play6App: the device names the stock firmware and the base image leave (never a user's own name), and the
     * stock Bluetooth names (its "my device" default 我的Play 6, INUI_TV, XGIMI TV): they become the model name once.
     */
    public static final java.util.Set<String> STOCK_DEVICE_NAMES = new java.util.HashSet<>(java.util.Arrays.asList(
            "", "XGIMI TV", "AOSP TV on ARM", "INUI_TV"));
    public static final java.util.Set<String> STOCK_BT_NAMES = new java.util.HashSet<>(java.util.Arrays.asList(
            "我的Play 6", "我的Play6", "INUI_TV", "XGIMI TV", "AOSP TV on ARM"));

    // ---- panel.QuickPanel and home.PanelRequestReceiver: this family's menu and what Lumen Home's tiles do
    /** Runs {@code use} on the menu, built on first use and dropped when its last window closes (Play6Menu). */
    public static void menu(Context app, java.util.function.Consumer<org.lumen.projector.panel.MenuController> use) {
        org.lumen.projector.panel.Play6Menu.use(app, use);
    }

    /** The menu if it is built now, else null. */
    public static org.lumen.projector.panel.MenuController menuBuilt() {
        return org.lumen.projector.panel.Play6Menu.built();
    }

    /** The screen of the four corners; BACK goes to the keystone page of the menu. */
    public static void openManualKeystone(Context app) {
        org.lumen.projector.panel.Play6KeystonePanel.open(app,
                () -> org.lumen.projector.panel.QuickPanel.show(app, org.lumen.menu.MenuSpec.KEYSTONE));
    }

    /** Milliseconds since the user ended the lamp-only standby. */
    public static long msSinceStandbyWake() {
        return org.lumen.projector.power.LampStandby.msSinceWake();
    }

    /** The power menu with its sleep timer tile focused. */
    public static void openSleepTimer(Context app) {
        org.lumen.projector.power.PowerMenu.show(app, true);
    }

    // ---- the power actions of the shared power menu, sleep timer and Home tile (Play6PowerKey.PowerActions)
    public static final long POWER_FADE_SHORT_MS = org.lumen.projector.power.Play6PowerKey.PowerActions.FADE_SHORT_MS;

    public static boolean powerBusy() { return org.lumen.projector.power.Play6PowerKey.PowerActions.isBusy(); }

    public static void powerSleepNow(Context c, String why) { org.lumen.projector.power.Play6PowerKey.PowerActions.sleepNow(c, why); }

    public static void powerSleepWithFade(Context c, String why) { org.lumen.projector.power.Play6PowerKey.PowerActions.sleepWithFade(c, why); }

    public static void powerOff(Context c) { org.lumen.projector.power.Play6PowerKey.PowerActions.powerOff(c); }

    public static void powerRestart(Context c) { org.lumen.projector.power.Play6PowerKey.PowerActions.restart(c); }

    /**
     * power.SleepRule: the stock sleep or power off of this family's framework. PowerManagerService (the
     * stock services.jar): Play 6 v1.8.127 (sha256 86fd9824) strMaxCount =
     * SystemProperties.getInt("persist.xgimi.max_str_cnt", 15) :571, strSuspendCnt = 1 :572, ++ in goToSleepInternal
     * :1292, getShutdownMode :4228 (user_setup_complete, strSuspendCnt >= strMaxCount), asked by goToSleep(100) :3628.
     * Every sleep reaches goToSleep(100): XgimiWindowManager.xgimiGotoSleep :366. No Play 6 model sets the property
     * (vendor/etc/xgimimodelname: only the factory boards AA222 / AA233 and G0059 set 0).
     */
    public static org.lumen.projector.power.SleepRule.Stock sleepRule() {
        return new org.lumen.projector.power.SleepRule.Stock("persist.xgimi.max_str_cnt", 15);
    }

    // ---- panel.RotatePanel (and the other adjustment cards): the family's HAL steps and how keys become steps
    /** Keys are queued and sent as few steps as possible: IGmpf2 138 is slow on the Play 6. */
    public static final boolean ADJUST_COALESCE = true;
    /** An adjustment card whose HAL open did not run within this time fails. */
    public static final long ADJUST_WATCHDOG_MS = 6_000;

    public static boolean adjustHalReady() { return Hal.isReady() && Hal.hasGmpf2(); }

    public static boolean adjustOpen() { return org.lumen.projector.panel.Play6AdjustSession.anyOpen(); }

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

    /** Settings > About hours: the Play 6 stock HAL has no usage counter (getMachineUsageTime / getLightUsageInfo). */
    public static org.lumen.about.UsageHours usageHours(Context app) { return org.lumen.about.UsageHours.NONE; }
}
