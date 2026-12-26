// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.source;

import android.util.Log;

import org.lumen.hdmi.SwitchBlank;
import org.lumen.projector.hal.Clients;
import org.lumen.projector.hal.HalThread;
import org.lumen.projector.model.Unit;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * The MT9681 driver of the stock HDMI player's screen blank around a source switch (lumen-hdmi {@link SwitchBlank}):
 * DisplayManager 168 setScreenOnOffWithAction(on, 4) on the HAL thread, its timers on the same thread. On only where
 * the unit's own stock feature.xml says so, read as stock GmFeatureSupportUtils does: the model folder of
 * the boot model (Unit.model) under {@value #CONFIG} (true on X50 Ultra, Ultra Max, TITAN and their variants; absent on
 * RS30 and MIRA; the same path as AidlFeatures). An unreadable file keeps the rule off (the behaviour before it).
 * Mt9681InputWindow calls {@link #onSwitch} right before every TV 3, lumen-hdmi TvEvents {@link #onTvEvent}.
 */
public final class Mt9681SwitchBlank {
    private static final String TAG = "LumenHdmi";
    static final String CONFIG = "/mnt/vendor/xgimiconfig";

    private static volatile SwitchBlank sRule = new SwitchBlank(false);
    private static volatile boolean sRead;

    private Mt9681SwitchBlank() {}

    /** The stock feature.xml of the unit's model, null when it cannot be read. */
    public static String featureXml(String model) {
        if (model == null || !model.matches("[A-Z][0-9]{4}")) return null;
        try {
            return new String(Files.readAllBytes(new File(CONFIG + "/" + model + "/feature/feature.xml").toPath()),
                    StandardCharsets.UTF_8);
        } catch (Throwable t) {
            Log.w(TAG, "feature.xml of " + model + ": " + t);
            return null;
        }
    }

    /** HAL thread: the rule, read once from the unit's feature.xml. */
    private static SwitchBlank rule() {
        if (!sRead) {
            sRead = true;
            String model = Unit.model();
            boolean on = SwitchBlank.featureOn(featureXml(model), SwitchBlank.FEATURE, false);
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
                try {
                    Log.i(TAG, head + " -> " + g.power.switchScreen(on));
                } catch (Throwable t) {
                    Log.w(TAG, head + " -> not delivered: " + t);
                }
            }

            @Override public void later(long delayMs, Runnable r) {
                HalThread.postDelayed("switch screen", x -> r.run(), delayMs);
            }
        };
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
