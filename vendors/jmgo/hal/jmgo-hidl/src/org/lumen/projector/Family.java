// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.content.Context;

/**
 * What the JMGO HIDL family (the shark HAL vendor.hardware.jmgohwmanager@1.0, KD11CN) answers where a core class its
 * recipe takes asks its family (the list
 * devices/kd11cn/app/LumenProjector.core). It has the members of those core classes only: the process entry (App), the
 * remote keys (KeyReceiver), the menu owner (panel.ProjectorMenu, panel.QuickPanel) and the AK overlay entry; a feature
 * JMGO's stock has but Lumen does not drive yet answers "none" here (no row, no key action), never another brand's.
 */
public final class Family {
    private Family() {}

    /** Log tag and thread prefix of the core classes. */
    public static final String TAG_PREFIX = "Lumen";
    public static final String THREAD_PREFIX = "jmgo";

    /** App: the modules start at once (no direct boot split). */
    public static final boolean DIRECT_BOOT = false;

    /** App: no family tables to load. */
    public static void init(Context app, String model) {
    }

    /** App: the modules of this family in their start order (JmgoModules). */
    static void startModules(App app) {
        JmgoModules.start(app);
    }

    /** App at SCREEN_OFF: the modules' screen off (JmgoModules). */
    static void screenOff(Context c, HalController hal) {
        JmgoModules.screenOff(c);
    }

    /** App at SCREEN_ON: the modules' screen on (JmgoModules). */
    static void screenOn(Context c) {
        JmgoModules.screenOn(c);
    }

    /**
     * power.SleepRule: JMGO's stock has no such rule. PowerManagerService of the stock services.jar (KD11CN 1.1.52.6,
     * sha256 044a00e334804db67b7c994d84cc4bdec7c6ff5fca2249760c22a8d4d4484712, jadx on xgimi-ryzen
     * ~/work/kd11cn-features/out/services) has no getShutdownMode, no strSuspendCnt and no max_str_cnt property (none in
     * the whole com.android.server tree): goToSleepInternal :5030 hands every sleep to JmgoPowerManager.sleep :5039,
     * which writes /sys/power/power_wakeup_flag 0 :50 and calls hippo set(673, 1) :51 before Android sleeps. No sleep
     * becomes a power off, so none.
     */
    public static org.lumen.projector.power.SleepRule.Stock sleepRule() {
        return null;
    }

    /** mem.MemoryGuard: this boot's id. */
    public static String bootId() {
        return HalController.bootId();
    }

    // ---- KeyReceiver: the focus keys of JMGO's remotes are not mapped yet (manual focus needs the unit's end stops,
    // devices/kd11cn/README.md), so no focus key reaches these; the members keep the stock-safe answer

    /** KeyReceiver: no focus motor moves on this family. */
    static void motorStop(Context ctx) {
    }

    /** KeyReceiver: a focus step key does nothing (no manual focus on this family yet). */
    static void focusStep(Context ctx, int dir, boolean firstDown) {
    }

    /** KeyReceiver: the focus step keys are refused (feature off), no notice: the key is not on this remote. */
    static boolean focusStepRefused(Context ctx, boolean firstDown) {
        return true;
    }

    /** KeyReceiver: no autofocus on this family yet. */
    static void requestAutofocus(Context ctx) {
    }

    /** KeyReceiver: no manual focus screen on this family yet. */
    static void openManualFocus(Context ctx) {
    }

    /** KeyReceiver: Lumen OS installs do not run on a Lumen OS Live family. */
    static boolean installing() {
        return false;
    }

    /** KeyReceiver: no eye mask on this family yet (stock's eye guard runs in hippo and the camera app). */
    static boolean eyeKey(android.view.KeyEvent ev) {
        return false;
    }

    /** KeyReceiver: the shared Turn off screen rule; JMGO's light off for it is not wired yet, so it never turns off
     *  (the row stays off in the menu profile) and no key is eaten. */
    static org.lumen.menu.LampOff lampOff(Context ctx) {
        return org.lumen.projector.ui.LampOffHost.get(ctx, NO_SCREEN_OFF);
    }

    private static final org.lumen.menu.LampOff.Light NO_SCREEN_OFF = new org.lumen.menu.LampOff.Light() {
        @Override
        public void off(java.util.function.Consumer<Boolean> done) {
            done.accept(false);
        }

        @Override
        public void on() {
        }
    };

    /** KeyReceiver: no deep sleep notice on this family. */
    static void strNoticeKey(Context ctx, android.view.KeyEvent ev) {
    }

    /** KeyReceiver: the remote power key is Android's own (KEYCODE_POWER), the light follows the sleep (JmgoModules). */
    static boolean powerKey(Context ctx, android.content.Intent intent, android.view.KeyEvent ev) {
        return false;
    }

    static boolean isShortcutKey(android.view.KeyEvent ev) {
        return false;
    }

    static void shortcutKey(Context ctx) {
    }

    /** KeyReceiver: the gear long press of the menu. */
    static void gearLong(Context ctx, Runnable fallback) {
        org.lumen.projector.panel.ProjectorMenu.gearLong(ctx, fallback);
    }

    /** KeyReceiver: no Lumen screensaver switch on this family yet: the Ambient key starts none. */
    static boolean dreamEnabled(Context ctx) {
        return false;
    }

    /** power.StandbyStateProvider: no lamp-only standby on this family (Lumen Home and org.lumen.tvinput read false). */
    public static boolean standbyActive() {
        return false;
    }

    /** power.StandbyStateProvider "cec_wake": none (that request comes only during a lamp-only standby). */
    public static android.os.Bundle cecWake(Context ctx, android.os.Bundle extras) {
        return null;
    }

    /** game.HdmiEventReceiver: no HDMI event of Lumen's TV input is acted on by this family yet. */
    public static void hdmiEvent(Context ctx, android.content.Intent intent) {
    }

    // ---- ak.AkOverlay: no auto keystone screen on this family yet

    public static void akInstall(Context ctx) {
    }

    public static void akLocaleChanged() {
    }

    public static boolean akActive() {
        return false;
    }

    public static boolean akEvent(int type, String value) {
        return false;
    }

    // ---- panel.ProjectorMenu and panel.QuickPanel: the shared menu in its own overlay host, owned by the core's
    // ProjectorMenu (no family owner): built on first use, rebuilt in a new locale by the next use

    /** panel.ProjectorMenu: the JMGO adapter of the shared menu. */
    public static org.lumen.menu.ProjectorFeatures menuFeatures(Context app) {
        return new org.lumen.projector.panel.JmgoFeatures(app);
    }

    /** panel.ProjectorMenu: no page of its own beyond the shared menu's. */
    public static org.lumen.projector.panel.NoFamilyPages menuPages(Context app, org.lumen.menu.ProjectorFeatures f) {
        return new org.lumen.projector.panel.NoFamilyPages();
    }

    /** panel.ProjectorMenu: the menu's windows in the menu's own overlay host. */
    public static org.lumen.projector.ui.PanelHost menuHost(Context app) {
        return null;
    }

    /** panel.ProjectorMenu: no owner rebuilds the menu on a locale change here, the first use in the new locale does. */
    public static final boolean MENU_LOCALE_REBUILD = true;

    /** panel.ProjectorMenu: no game menu on this family (null of the io type the menu asks for, a package type of the
     *  menu module). */
    public static <T> T gameIo(Context c) {
        return null;
    }

    public static void menuToggle(Context c) {
        org.lumen.projector.panel.ProjectorMenu.get(c).toggle();
    }

    public static void menuGearShort(Context c) {
        org.lumen.projector.panel.ProjectorMenu.get(c).onGearShort();
    }

    public static void menuShow(Context c, String section) {
        org.lumen.projector.panel.ProjectorMenu.get(c).show(section);
    }

    /** panel.QuickPanel: no HAL event of this family changes a shown row. */
    public static void menuRefresh() {
    }

    public static Runnable menuRestorer() {
        return null;
    }

    /** panel.QuickPanel: no module of this family adds rows to a section. */
    public static void menuExtension(String section, org.lumen.projector.panel.QuickPanel.Extension ext) {
    }

    public static void menuLocaleChanged(Context c) {
    }

    /** Settings > About hours: the JMGO shark HAL has no usage counter. */
    public static org.lumen.about.UsageHours usageHours(Context app) { return org.lumen.about.UsageHours.NONE; }
}
