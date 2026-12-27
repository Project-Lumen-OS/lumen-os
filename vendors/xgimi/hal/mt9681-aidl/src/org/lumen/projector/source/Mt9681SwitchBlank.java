// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.source;

import android.content.Context;
import android.os.SystemProperties;
import android.util.Log;

import org.lumen.hdmi.SwitchBlank;
import org.lumen.projector.hal.Clients;
import org.lumen.projector.hal.HalThread;
import org.lumen.projector.model.FeatureFile;
import org.lumen.projector.model.Unit;
import org.lumen.projector.power.ScreenState;

/**
 * The MT9681 driver of the stock HDMI player's screen blank around a source switch (lumen-hdmi {@link SwitchBlank}):
 * DisplayManager 168 setScreenOnOffWithAction(on, 4) on the HAL thread, its timers on the same thread. On only where
 * the unit's own {@link FeatureFile} says so, as stock GmFeatureSupportUtils (true on X50 Ultra, Ultra Max, TITAN and their
 * variants; absent on RS30 and MIRA). An unreadable file keeps the rule off.
 * Mt9681InputWindow calls {@link #onSwitch} right before every TV 3, lumen-hdmi TvEvents {@link #onTvEvent}.
 */
public final class Mt9681SwitchBlank {
    private static final String TAG = "LumenHdmi";
    /** "1" while the screen is dark for a switch: the app may die in between, and nothing else would light it. Gone with a restart, whose light the vendor gives. */
    static final String DARK = "sys.lumen.switch_blank";

    private static volatile SwitchBlank sRule = new SwitchBlank(false);
    private static volatile boolean sRead;
    /** A black picture has to end: a vendor that does not take the light on is asked again for this long. */
    private static final long LIGHT_MAX_MS = 30_000;
    /** The calls so far: a later one ends the tries of the one before it. HAL thread. */
    private static int sCalls;

    private Mt9681SwitchBlank() {}

    /** HAL thread: the rule, read once from the unit's feature.xml. */
    private static SwitchBlank rule() {
        if (!sRead) {
            sRead = true;
            String model = Unit.model();
            boolean on = FeatureFile.on(FeatureFile.of(model), SwitchBlank.FEATURE);
            sRule = new SwitchBlank(on);
            Log.i(TAG, SwitchBlank.FEATURE + "=" + on + " (" + model + "): the screen blank around a source switch "
                    + (on ? "on, as stock" : "off, as stock"));
        }
        return sRule;
    }

    private static SwitchBlank.Out out(Clients g) {
        return new SwitchBlank.Out() {
            @Override public void screen(boolean on) {
                String head = "DM 168 setScreenOnOffWithAction(" + on + ", " + SwitchBlank.ACTION_SWITCH_SOURCE + ")";
                int mine = ++sCalls;
                try {
                    if (!on) SystemProperties.set(DARK, "1");
                    Log.i(TAG, head + " -> " + g.power.switchScreen(on));
                    if (on) SystemProperties.set(DARK, "0");
                } catch (Throwable t) {
                    Log.w(TAG, head + " -> not delivered: " + t);
                    if (on) light(head, mine);
                }
            }

            @Override public void later(long delayMs, Runnable r) {
                HalThread.postDelayed("switch screen", x -> r.run(), delayMs);
            }
        };
    }

    /** The light on, asked until the vendor takes it. A later call ends it. */
    private static void light(String head, int mine) {
        HalThread.until(head, LIGHT_MAX_MS, x -> {
            if (mine != sCalls) return;
            x.power.switchScreen(true);
            SystemProperties.set(DARK, "0");
        });
    }

    /** The start of the app: a screen that the one before it has left dark in the middle of a switch comes back. While Android sleeps the wake does that. */
    public static void onStart(Context c) {
        if (!"1".equals(SystemProperties.get(DARK, ""))) return;
        if (!ScreenState.now(c).isOn()) SystemProperties.set(DARK, "0");
        else HalThread.post("switch screen after a restart of the app", g -> light("the screen that a switch has left dark", ++sCalls));
    }

    /** HAL thread, right before TV 3 switchInputSource(source). */
    static void onSwitch(Clients g, int source) {
        rule().onSwitch(source, out(g));
    }

    /** A GmTvManager event on the vendor's binder thread: the signal events go to the HAL thread. */
    public static void onTvEvent(int type, String msg) {
        if (type != 0 || sRead && !sRule.enabled()) return;
        HalThread.post("switch screen event", g -> rule().onTvEvent(type, msg, out(g)));
    }
}
