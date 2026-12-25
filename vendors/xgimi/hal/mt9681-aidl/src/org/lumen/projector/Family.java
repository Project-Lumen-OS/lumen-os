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

    /** recents.RecentsActivity, the voice: LumenEyeGuard's cover is in front, or nobody can say what is. */
    public static boolean eyeCovered(Context c) {
        return org.lumen.x50.projector.X50Menu.eyeCovered(c);
    }

    /** power.StandbyStateProvider "cec_wake": none (that request comes only during a lamp-only standby). */
    public static android.os.Bundle cecWake(Context ctx, android.os.Bundle extras) {
        return null;
    }

    /** panel.ProjectorMenu: the X50 adapter (Mt9681Features over Gmpf on the menu's HAL thread) with the host's Android side. */
    public static org.lumen.menu.ProjectorFeatures menuFeatures(Context app) {
        return org.lumen.x50.projector.X50Menu.newFeatures(app);
    }

    /** panel.ProjectorMenu: the X50 page inside the menu (HDMI-CEC). */
    public static org.lumen.x50.projector.X50MenuPages menuPages(Context app, org.lumen.menu.ProjectorFeatures f) {
        return new org.lumen.x50.projector.X50MenuPages(app);
    }

    /** panel.GameMenu: the game menu io of this family (the X50 calls). */
    public static org.lumen.projector.panel.X50GameIo gameIo(Context c) {
        return new org.lumen.projector.panel.X50GameIo();
    }

    /** panel.ProjectorMenu: the menu's windows in the app's one activity host (never over LumenEyeGuard's cover). */
    public static org.lumen.projector.ui.PanelHost menuHost(Context app) {
        return org.lumen.x50.projector.X50Menu.host(app);
    }
}
