// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.content.Context;
import android.os.Bundle;

import org.lumen.projector.ak.AkScreen;
import org.lumen.projector.host.KeyActions;
import org.lumen.projector.host.MenuParts;
import org.lumen.projector.host.ProjectorModules;
import org.lumen.projector.panel.GameMenuIo;
import org.lumen.x50.projector.EyeCover;
import org.lumen.x50.projector.HalThread;
import org.lumen.x50.projector.Mt9681Keys;
import org.lumen.x50.projector.Mt9681Menu;
import org.lumen.x50.projector.Mt9681Modules;
import org.lumen.x50.projector.X50AkHost;
import org.lumen.x50.projector.X50GameMenu;

import java.io.BufferedReader;
import java.io.FileReader;
import java.util.function.IntConsumer;

/**
 * What the MT9681 AIDL family (the X50 line and its relatives) answers where a class of the core asks its family (the list
 * vendors/xgimi/platforms/mt9681/app/LumenProjector.core).
 */
public final class Family {
    private Family() {}

    private static final ProjectorModules MODULES = new Mt9681Modules();
    private static final KeyActions KEYS = new Mt9681Keys();
    private static final MenuParts MENU = new Mt9681Menu();

    /** The parts of the app in their start order. */
    public static ProjectorModules modules() { return MODULES; }

    /** What the keys of the remote do. */
    public static KeyActions keys() { return KEYS; }

    /** What the shared menu has here. */
    public static MenuParts menu() { return MENU; }

    /** cec.EarcLink: the log tag and the thread of the eARC link watch. */
    public static final String EARC_TAG = "LumenEarc", EARC_THREAD = "lumen-earc";

    /** cec.EarcLink: one getEARCStatus read (TV 79) on "lumen-hal", its value to status there. */
    public static void earcStatus(IntConsumer status) { HalThread.earcStatus(status); }

    /** cec.EarcLink: the calls of "lumen-hal" wait for the vendor service themselves, no connect hook. */
    public static void whenHalConnected(Runnable r) {}

    /** cec.EarcLink: the first read may go at once. */
    public static boolean halReady() { return true; }

    /** This boot's id (what is done once per boot is stored with it), null when unreadable. */
    public static String bootId() {
        try (BufferedReader r = new BufferedReader(new FileReader("/proc/sys/kernel/random/boot_id"))) {
            String s = r.readLine();
            return s == null ? null : s.trim();
        } catch (Throwable t) {
            return null;
        }
    }

    /** LumenEyeGuard's cover is in front, or nobody can say what is. */
    public static boolean eyeCovered(Context c) { return EyeCover.covered(c); }

    /** power.StandbyStateProvider "cec_wake": none (that request comes only during a lamp-only standby). */
    public static Bundle cecWake(Context ctx, Bundle extras) { return null; }

    /** panel.GameMenu: the projector for the game menu. */
    public static GameMenuIo gameIo(Context c) { return X50GameMenu.io(c); }

    // ---- ak.AkOverlay: the stock's auto keystone screen, with the measured boards as the pattern
    public static void akInstall(Context c) { AkScreen.install(c, new X50AkHost()); }

    public static void akLocaleChanged() { AkScreen.onLocaleChanged(); }

    public static boolean akActive() { return AkScreen.isActive(); }

    public static boolean akEvent(int type, String value) { return AkScreen.onFocusEvent(type, value); }
}
