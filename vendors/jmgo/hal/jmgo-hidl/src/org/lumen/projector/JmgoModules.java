// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.content.Context;
import android.util.Log;

import org.lumen.jmgo.power.DlpLight;
import org.lumen.projector.ui.OverlayHost;

/**
 * The modules of the persistent process on the JMGO HIDL family, in their start order, and what they do at
 * SCREEN_OFF / SCREEN_ON (the core's App asks Family.startModules, screenOff, screenOn). The shared ones this stock has
 * (the overlay windows, the menu's remote keys, the Cast receiver rule) and JMGO's own: the DLP light of stock's sleep
 * and wake (org.lumen.jmgo.power.DlpLight). A module JMGO's stock has that Lumen does not drive yet is not here.
 */
final class JmgoModules {
    private static final String TAG = Family.TAG_PREFIX + "Projector";

    private JmgoModules() {}

    /** App.startModules (main thread, once). */
    static void start(App app) {
        try { OverlayHost.get(app); } catch (Throwable t) { Log.e(TAG, "OverlayHost", t); }
        try { org.lumen.projector.panel.ProjectorMenu.installKeys(app); } catch (Throwable t) { Log.e(TAG, "ProKeys", t); }
        try { org.lumen.projector.sys.CastOff.install(app); } catch (Throwable t) { Log.e(TAG, "CastOff.install", t); }
        try { DlpLight.get(app); } catch (Throwable t) { Log.e(TAG, "DlpLight", t); }
    }

    /** SCREEN_OFF (main thread): the panels close, then the light goes off (stock: before Android sleeps). */
    static void screenOff(Context c) {
        try { OverlayHost.get(c).onScreenOff(); } catch (Throwable t) { Log.w(TAG, "screen off overlays: " + t); }
        try { DlpLight.get(c).onScreenOff(); } catch (Throwable t) { Log.w(TAG, "screen off light: " + t); }
    }

    /** SCREEN_ON (main thread): the light comes back after the stock delay. */
    static void screenOn(Context c) {
        try { DlpLight.get(c).onScreenOn(); } catch (Throwable t) { Log.w(TAG, "screen on light: " + t); }
    }
}
