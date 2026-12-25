// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.hdmi;

/**
 * The screen blank around an HDMI source switch, the stock HDMI player's rule (xhplayer InputActivity, X50 1.3.38 and
 * TITAN H0063, behind the model's feature {@value #FEATURE}, default false):
 * <ul>
 *   <li>checkInSignal (the player tunes an input): cancel the pending screen-on, setScreenOnOffWithAction(false,
 *       {@value #ACTION_SWITCH_SOURCE}) ("screen off, waiting for signal") and a screen-on after
 *       {@value #NO_SIGNAL_ON_MS} ms ("3s no signal, screen on"; SIGNAL_DIALOG_SHOW_TIME);</li>
 *   <li>signal in (GmTv event 0 "status:3", signalIn): cancel the pending screen-on, then a screen-on after
 *       {@value #SIGNAL_ON_MS} ms (a job of its own that nothing cancels);</li>
 *   <li>signal out ("status:1"): screen off, cancel the pending screen-on, a new one after {@value #NO_SIGNAL_ON_MS} ms;
 *       an unstable signal ("status:2") does nothing to the screen;</li>
 *   <li>exitSignal (the player leaves the input): screen on at once.</li>
 * </ul>
 * Stock reads the feature from the model's feature.xml at run time (GimiConfigManager, Feature.isTrue: exactly
 * "true"); in the mt9681 xgimiconfig of fw 1.1.66 it is true on G0100, G0111, G0112, G0177, G0178, H0061, H0062,
 * H0063, H0113, H0114 and absent (false) on every other model (RS30, MIRA, RS 20, Z9X, HB; the Z9X player has no such
 * code at all). Plain Java (host-tested): the model's host makes the HAL call and the timers ({@link Out}),
 * all on one thread.
 */
public final class SwitchBlank {
    /** The stock feature.xml key that turns the rule on. */
    public static final String FEATURE = "support_screen_on_off_when_switchsource";
    /** setScreenOnOffWithAction's action of the source switch (xhplayer passes 4). */
    public static final int ACTION_SWITCH_SOURCE = 4;
    /** xhplayer SIGNAL_DIALOG_SHOW_TIME: the screen comes back this long after a switch or a lost signal. */
    public static final long NO_SIGNAL_ON_MS = 3_000;
    /** xhplayer signalIn: launchGlobalIO(500) then the screen on. */
    public static final long SIGNAL_ON_MS = 500;

    /** What the model does: one HAL call and one timer of the same thread. */
    public interface Out {
        /** setScreenOnOffWithAction(on, ACTION_SWITCH_SOURCE). */
        void screen(boolean on);
        /** Runs {@code r} on the same thread after {@code delayMs}. */
        void later(long delayMs, Runnable r);
    }

    private final boolean enabled;
    /** The vendor shows an HDMI input (a switch to a port came last). */
    private boolean onHdmi;
    /** Generation of the cancellable screen-on (stock screenOnJob): a newer one or a cancel makes the old one stale. */
    private int job;

    public SwitchBlank(boolean enabled) {
        this.enabled = enabled;
    }

    public boolean enabled() {
        return enabled;
    }

    /**
     * Right before the vendor source switch: to an HDMI port (source &gt; 0) the screen goes off until the signal (stock
     * checkInSignal), to the home source (0) it comes on at once (stock exitSignal). Nothing without the feature.
     */
    public void onSwitch(int source, Out o) {
        if (!enabled) return;
        if (source > 0) {
            onHdmi = true;
            o.screen(false);
            armScreenOn(o);
        } else {
            boolean was = onHdmi;
            onHdmi = false;
            job++;
            if (was) o.screen(true);
        }
    }

    /** A GmTvManager event (the model's HAL thread): the signal status of the shown input. */
    public void onTvEvent(int type, String msg, Out o) {
        if (!enabled || !onHdmi || type != TvEvents.SIGNAL || msg == null) return;
        if (msg.equals("status:3")) {
            job++;
            o.later(SIGNAL_ON_MS, () -> o.screen(true));
        } else if (msg.equals("status:1")) {
            o.screen(false);
            armScreenOn(o);
        }
    }

    private void armScreenOn(Out o) {
        final int mine = ++job;
        o.later(NO_SIGNAL_ON_MS, () -> {
            if (mine == job) o.screen(true);
        });
    }

    /**
     * The feature's value in a stock feature.xml text ({@code <feature key="K" value="V"/>} lines), {@code def} when
     * the key is absent or the text is null; only the exact value "true" is true (stock Feature.isTrue:
     * Intrinsics.areEqual("true", GmFeatureSupportUtils.getFeatureValue(key, "false"))).
     */
    public static boolean featureOn(String featureXml, String key, boolean def) {
        if (featureXml == null) return def;
        String k = "key=\"" + key + "\"";
        for (String line : featureXml.split("\n")) {
            int i = line.indexOf(k);
            if (i < 0 || line.trim().startsWith("<!--")) continue;
            int v = line.indexOf("value=\"", i);
            if (v < 0) continue;
            int e = line.indexOf('"', v + 7);
            if (e < 0) continue;
            return "true".equals(line.substring(v + 7, e));
        }
        return def;
    }
}
