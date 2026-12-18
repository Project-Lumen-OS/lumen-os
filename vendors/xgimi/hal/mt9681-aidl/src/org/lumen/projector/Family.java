// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.content.Context;

import java.io.BufferedReader;
import java.io.FileReader;

/**
 * What the MT9681 AIDL family (the X50 line) answers where a core class its recipe takes asks its family
 * (the list vendors/xgimi/platforms/mt9681/app/LumenProjector.core). It has the
 * members of those core classes; the other members of the gmpf families' Family join with the next folds.
 */
public final class Family {
    private Family() {}

    /** cec.EarcLink: the log tag and the thread of the eARC link watch. */
    public static final String EARC_TAG = "LumenEarc", EARC_THREAD = "lumen-earc";
    /** lumen-hdmi InactiveSleep: sleep on the watched device's <Inactive Source> when it is not back in 5 s and no key
     *  was pressed. Off until the maintainer decides (2026-11-26); RelinkHost.inactiveSourceSleep reads it. */
    public static final boolean INACTIVE_SOURCE_SLEEP = false;

    /** cec.EarcLink: one getEARCStatus read (TV 79) on "lumen-hal", its value to status there. */
    public static void earcStatus(java.util.function.IntConsumer status) {
        org.lumen.x50.projector.HalThread.earcStatus(status);
    }

    /** cec.EarcLink: the calls of "lumen-hal" wait for the vendor service themselves, no connect hook. */
    public static void whenHalConnected(Runnable r) {
    }

    /** cec.EarcLink: the first read may go at once. */
    public static boolean halReady() {
        return true;
    }

    /** cec.EarcLink: this boot's id (the output it connected is stored with it). */
    public static String bootId() {
        try (BufferedReader r = new BufferedReader(new FileReader("/proc/sys/kernel/random/boot_id"))) {
            String s = r.readLine();
            return s == null ? null : s.trim();
        } catch (Throwable t) {
            return null;
        }
    }

    /** cec.EarcLink: the link moved to or from eARC, the output format is sent again (AudioPath, as after a path switch). */
    public static void earcFormatAgain(String why) {
        org.lumen.x50.projector.AudioPath.earcFormatAgain(why);
    }

    /** power.StandbyStateProvider: no lamp-only standby on this family (the power key and the sleep timer put the whole
     * projector into standby, the screen goes off with it), so Lumen Home and org.lumen.tvinput read false. */
    public static boolean standbyActive() {
        return false;
    }

    /** power.StandbyStateProvider "cec_wake": none (that request comes only during a lamp-only standby). */
    public static android.os.Bundle cecWake(Context ctx, android.os.Bundle extras) {
        return null;
    }

    /** power.SleepAlarm: the log tag of the timer's lines (the app's own). */
    public static final String SLEEP_TAG = "LumenProj";

    /**
     * power.SleepRule: the stock sleep or power off of this family's framework. PowerManagerService (jadx of the
     * stock services.jar, build-host ~/sleeprule-1206/pms): X50 G0111 and TITAN H0063 v1.3.38 (sha256 8729729b)
     * strMaxCount = SystemProperties.getInt("persist.xgimi.max_str_cnt", 15) :684, strSuspendCnt = 1 :685, ++ in
     * xgimiPrepareSleep :5193, getShutdownMode :5206 (user_setup_complete, strSuspendCnt >= strMaxCount), asked by
     * goToSleep(100) :4995; the same getShutdownMode in TITAN H0062 v1.2.99, RS30 G0155 v1.1.42, G0169 v1.1.66, G0170
     * v1.2.5, G0171 v1.2.11, MIRA v1.3.1 and the RS30 v1 line v1.2.27. Every sleep that is no light standby reaches
     * goToSleep(100): XgimiWindowManagerDomestic.xgimiGotoSleep, after needGotoSleep (X50Sleep asks the rule there).
     * No model sets the property (vendor/etc/xgimimodelname: only the factory boards AA222 / AA233 set 0).
     */
    public static org.lumen.projector.power.SleepRule.Stock sleepRule() {
        return new org.lumen.projector.power.SleepRule.Stock("persist.xgimi.max_str_cnt", 15);
    }

    /** power.SleepAlarm: the stock offsets of its warnings, their notices and the power key at the end (the host's). */
    public static org.lumen.projector.power.SleepHost sleepHost() {
        return new org.lumen.x50.projector.TimerHost();
    }

    /** panel.ProjectorMenu: the X50 adapter (Mt9681Features over Gmpf on the menu's HAL thread) with the host's Android side. */
    public static org.lumen.menu.ProjectorFeatures menuFeatures(Context app) {
        return org.lumen.x50.projector.X50Menu.newFeatures(app);
    }

    /** panel.ProjectorMenu: the X50 pages inside the menu (sleep timer, HDMI-CEC). */
    public static org.lumen.x50.projector.X50MenuPages menuPages(Context app, org.lumen.menu.ProjectorFeatures f) {
        return new org.lumen.x50.projector.X50MenuPages(app);
    }

    /** panel.ProjectorMenu: the game menu io of this family (the X50 calls). */
    public static org.lumen.projector.panel.X50GameIo gameIo(Context c) {
        return new org.lumen.projector.panel.X50GameIo();
    }

    /** panel.ProjectorMenu: the menu's windows in the app's one activity host (never over LumenEyeGuard's cover). */
    public static org.lumen.projector.ui.PanelHost menuHost(Context app) {
        return org.lumen.x50.projector.X50Menu.host(app);
    }

    /** panel.ProjectorMenu: no owner rebuilds the menu on a locale change here, the first use in the new locale does. */
    public static final boolean MENU_LOCALE_REBUILD = true;
}
