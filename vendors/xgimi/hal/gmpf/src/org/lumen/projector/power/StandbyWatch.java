// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import android.content.Context;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;

import org.lumen.projector.Hal;
import org.lumen.projector.Ui;

import java.io.BufferedReader;
import java.io.FileReader;

/**
 * What is looked after while the lamp-only standby holds: the display is on and the lamp off, so anything of the vendor or of an app may
 * bring the light, the picture or the sound back. Main thread.
 *
 *  - the lamp: 196 every {@value #WATCH_MS} ms, relit -> 195(false), more than {@value #RELIGHTS_MAX} relights within an hour -> power off.
 *    After an event that may come with a light (a vendor auto keystone / autofocus, the eye protection, a covering window, HDMI) it is
 *    looked at at once and a few times more ({@link #LOOK_AGAIN_MS}), or it would shine up to 15 s;
 *  - the heat: THERMAL_STATUS_SEVERE or worse -> power off, and the temperatures go to the log;
 *  - the black screen: brought back when something covers it, at most {@value #REFRONTS_MAX} times a minute.
 *
 * None of it ever wakes the projector.
 */
public final class StandbyWatch {
    private static final String TAG = StandbyController.TAG;

    private static final long WATCH_MS = 15_000;
    private static final int RELIGHTS_MAX = 3;
    private static final long HOUR_MS = 3_600_000, MINUTE_MS = 60_000;
    /** After StandbyActivity's onStop: a covering app gets this long before the black screen returns. */
    private static final long COVER_SETTLE_MS = 1_000;
    private static final int REFRONTS_MAX = 3;
    /** Extra 196 re-checks (ms after the event). */
    private static final long[] LOOK_AGAIN_MS = {500, 1_000, 2_000, 4_000, 8_000};
    private static final Object LOOK_AGAIN = new Object();
    /** Temperatures are logged every this many watchdog ticks (15 s each). */
    private static final int TEMP_LOG_EVERY = 4;
    private static final String[] THERMAL_ZONES = {
            "/sys/class/thermal/thermal_zone0/temp", "/sys/class/thermal/thermal_zone1/temp"};

    private static Context sApp;
    private static PowerManager sPm;
    /** Uptime of the last enter. */
    private static long sEnteredAt;
    /** The lamp-off that is watched (LampControl). */
    private static LampControl.Request sLampOff;
    private static int sTicks;
    /** Vendor AK / AF / eye events seen during the current standby (diagnostic). */
    private static int sVendorEvents;
    private static PowerManager.OnThermalStatusChangedListener sThermal;
    private static final RecentCount sRelights = new RecentCount(HOUR_MS), sRefronts = new RecentCount(MINUTE_MS);

    private static final Runnable sTick = StandbyWatch::tick;

    private StandbyWatch() {}

    static void install(Context app, PowerManager pm) {
        sApp = app;
        sPm = pm;
    }

    // =================================================================== begin and end

    /** A standby begins; its lamp-off is not confirmed yet. */
    static void begin() {
        sEnteredAt = SystemClock.uptimeMillis();
        sVendorEvents = 0;
        sTicks = 0;
        sRelights.clear();
        sRefronts.clear();
    }

    static void lampOff(LampControl.Request off) { sLampOff = off; }

    static long sinceBeginMs() { return SystemClock.uptimeMillis() - sEnteredAt; }

    static int vendorEvents() { return sVendorEvents; }

    /** The lamp is off and the projector stays awake. */
    static void start() {
        Ui.main().removeCallbacks(sTick);
        Ui.main().postDelayed(sTick, WATCH_MS);
        registerThermal();
    }

    /** A power-off is on its way. */
    static void pause() { Ui.main().removeCallbacks(sTick); }

    static void stop() {
        Ui.main().removeCallbacksAndMessages(LOOK_AGAIN);
        pause();
        unregisterThermal();
    }

    // =================================================================== lamp

    private static void tick() {
        if (StandbyState.phase() != StandbyState.Phase.HELD) return;
        lookAtLamp("standby watchdog");
        refront("watchdog");                                // a covering app never keeps the front
        if (++sTicks % TEMP_LOG_EVERY == 1) logTemperatures();
        Ui.main().postDelayed(sTick, WATCH_MS);
    }

    private static void lookAtLamp(String why) {
        boolean queued = LampControl.recheckOff(sLampOff, why, relit -> {
            if (relit) Ui.main().post(StandbyWatch::onRelit);
        });
        if (!queued) Log.w(TAG, "lamp watchdog (" + why + "): HAL not available");
    }

    /** Now and {@link #LOOK_AGAIN_MS} later (a new trigger restarts the series). ENTERING: nothing, LampControl's own lamp-off still runs. */
    private static void lookAgain(final String why) {
        if (StandbyState.phase() != StandbyState.Phase.HELD) return;
        lookAtLamp(why);
        Ui.main().removeCallbacksAndMessages(LOOK_AGAIN);
        long now = SystemClock.uptimeMillis();
        for (final long d : LOOK_AGAIN_MS) {
            Ui.main().postAtTime(() -> {
                if (StandbyState.phase() == StandbyState.Phase.HELD) lookAtLamp(why + " +" + d + " ms");
            }, LOOK_AGAIN, now + d);
        }
    }

    private static void onRelit() {
        if (!StandbyState.entered()) return;
        int n = sRelights.add(SystemClock.uptimeMillis());
        Log.w(TAG, "lamp watchdog: lamp was on again in standby (" + n + " in the last hour)");
        if (n > RELIGHTS_MAX) PowerOff.now("lamp relit " + n + " times within an hour");
    }

    /**
     * PowerUi: the vendor started auto keystone / autofocus (focus events 105-118, 120, 333-335, 1003/1004) although the motion triggers
     * are off (another vendor path). It may light the lamp for its pattern only after its first event.
     */
    static void onVendorMotionEvent(int type) { onVendorEvent("vendor AK/AF focus event " + type, "vendor AK/AF " + type); }

    /**
     * PowerUi: an eye-protection focus event (500 / 501 / 601 / 608). The vendor's own restore path (setHumanDetectScreenOnOff(1), the ToF
     * HumDet thread keeps running in standby) may relight the lamp.
     */
    static void onVendorLampEvent(int type) { onVendorEvent("vendor eye-protection event " + type, "vendor eye " + type); }

    private static void onVendorEvent(String event, String why) {
        if (!StandbyState.entered()) return;
        sVendorEvents++;
        Log.w(TAG, event + " during standby (#" + sVendorEvents + ")");
        lookAgain(why);
    }

    // =================================================================== heat

    /**
     * Read-only thermal log of the display-on, lamp-off standby (its thermal behaviour was
     * never measured): thermal zones 0/1 (sysfs, on lumen-standby) and IGmpf 438 getSystemTemperature
     * (lumen-hal), once a minute, plus PowerManager's thermal status.
     */
    private static void logTemperatures() {
        final long mins = sinceBeginMs() / 60_000;
        PowerMarks.worker().post(() -> {
            StringBuilder sb = new StringBuilder("standby temperatures after " + mins + " min:");
            for (String z : THERMAL_ZONES) {
                try (BufferedReader r = new BufferedReader(new FileReader(z))) {
                    String s = r.readLine();
                    sb.append(' ').append(z.substring(z.indexOf("zone") + 4, z.lastIndexOf('/'))).append('=')
                            .append(s == null ? "?" : s.trim());
                } catch (Throwable t) {
                    sb.append(" zone?=err");
                }
            }
            try { sb.append(" thermalStatus=").append(sPm.getCurrentThermalStatus()); } catch (Throwable t) { sb.append(" thermalStatus=?"); }
            final String zones = sb.toString();
            boolean queued = Hal.run((g, g2) -> {
                String sys;
                try { sys = String.valueOf(g.getSystemTemperature()); } catch (Throwable t) { sys = "err"; }
                Log.i(TAG, zones + " system(438)=" + sys);
            });
            if (!queued) Log.i(TAG, zones + " system(438)=HAL not available");
        });
    }

    private static void registerThermal() {
        if (sThermal != null || sPm == null) return;
        PowerManager.OnThermalStatusChangedListener l = status -> {
            if (sThermal == null || !StandbyState.entered()) return;
            Log.i(TAG, "standby: thermal status " + status);
            if (status >= PowerManager.THERMAL_STATUS_SEVERE) PowerOff.now("thermal status " + status + " during standby");
        };
        try {
            sThermal = l;
            sPm.addThermalStatusListener(r -> Ui.main().post(r), l);
        } catch (Throwable t) {
            sThermal = null;
            Log.w(TAG, "thermal listener: " + t);
        }
    }

    private static void unregisterThermal() {
        PowerManager.OnThermalStatusChangedListener l = sThermal;
        sThermal = null;
        if (l == null || sPm == null) return;
        try { sPm.removeThermalStatusListener(l); } catch (Throwable t) { Log.w(TAG, "thermal listener remove: " + t); }
    }

    // =================================================================== the black screen

    /** StandbyActivity left the front without a wake (another activity covered it). */
    static void onActivityCovered() {
        if (!StandbyState.entered()) return;
        // not at once: the covering app's sound is already handled by the focus loss + mute; the lamp
        // is re-checked at once (a covering vendor / HDMI window may come with a lamp-on)
        lookAgain("standby screen covered");
        Ui.main().postDelayed(() -> refront("covered"), COVER_SETTLE_MS);
    }

    private static void refront(String why) {
        if (!StandbyState.entered() || StandbyActivity.isShownOnTop()) return;
        long now = SystemClock.uptimeMillis();
        if (sRefronts.count(now) >= REFRONTS_MAX) {
            Log.w(TAG, "standby screen covered (" + why + "): re-front budget used up this minute, next try "
                    + "from the watchdog (lamp off, sound paused + muted)");
            return;
        }
        sRefronts.add(now);
        Log.i(TAG, "standby screen covered (" + why + "): bringing it back to the front");
        QuietSession.pause("covered");
        StandbyActivity.show(sApp);
        lookAgain("re-front (" + why + ")");
    }

    /**
     * tvinput's HDMI_EVENT. NEVER a wake: tvinput opens its viewer on its own for a cable plug, an HPD / +5V re-assert or any CEC
     * &lt;Active Source&gt;, with no user action. "session" active=true during standby: logged, media
     * paused (its sound is also held by the mute and our audio focus) and the black standby screen
     * brought back over the viewer; the lamp stays off.
     */
    public static void onHdmiEvent(int port, boolean active, String reason) {
        if (!StandbyState.isActive() || !active || !"session".equals(reason)) return;
        Log.w(TAG, "HDMI " + port + " session started during standby (" + sinceBeginMs() + " ms after enter): "
                + "not a wake (no user action), lamp stays off");
        if (!StandbyState.entered()) return;                         // restore pending: the re-enter covers it
        QuietSession.pause("HDMI session");
        lookAgain("HDMI " + port + " session");
        refront("HDMI " + port + " session");
    }
}
