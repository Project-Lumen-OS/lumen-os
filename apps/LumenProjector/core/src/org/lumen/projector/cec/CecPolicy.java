// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.cec;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.hdmi.HdmiControlManager;
import android.hardware.hdmi.HdmiDeviceInfo;
import android.hardware.hdmi.HdmiTvClient;
import android.os.Bundle;
import android.os.PowerManager;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.Log;

import org.lumen.projector.SafeHandler;
import org.lumen.projector.Ui;
import org.lumen.projector.power.StandbyController;
import org.lumen.projector.power.StandbyState;

import java.util.List;

/**
 * MODULE "cec": the projector side of HDMI-CEC power on the Z9X, the RS 20 line and the Z9X HB. Who may turn the
 * projector on, what the projector tells the HDMI devices when it goes dark. Routing (which input to show, CEC child
 * inputs, key forwarding) belongs to org.lumen.tvinput. system_server's HdmiControlService (@SystemApi, HDMI_CEC),
 * PowerManager (DEVICE_POWER) and the vendor's own wake flag through the family adapter (Family.cecVendorWake) inside
 * CecSettings.
 *
 * <b>Turning on</b> is the stock one: HDMI-CEC on and "Turn on with an HDMI device" (framework
 * tv_wake_on_one_touch_play) on, nothing else.
 * <ul>
 *   <li><b>From STR</b> (the normal "off"): the vendor flag (stock setCecWakeUp, CecSettings / CecWakeFlag) is on
 *       exactly while both switches are on. libporting PlatformSys::setCecWakeUp sets bit 11 of the PM wakeup config
 *       (MI_PM_SetAttr), which mik.ko writes as pm_set_wakeup_config("cec0"): the same switch as
 *       /sys/mtk_pm/wakeup_source/cec0 (G0082, the RS 20 line and G0130 alike). The vendor keeps it in its own database
 *       and writes it again at every start of its TV service; this app writes it after every switch write and at
 *       every start ({@link #startup}). The PM51 wakes the SoC, Android wakes (vendor KEY_POWER), PowerPolicy lights
 *       the lamp at once, as on stock. {@link #onScreenOn} asks the vendor for the wake source (stock
 *       getWakeUpSource, {@link WakeRules#wokeByHdmi}): a CEC wake marks the viewing as an HDMI device's
 *       ({@link #cecWakeActive}: no remote prompt).</li>
 *   <li><b>Framework wake in the blocked sleep</b> (STR blocked, CPU awake): org.lumen.tvinput's "cec_wake" call (the
 *       source's &lt;Active Source&gt;) within {@value #CEC_AFTER_WAKE_MS} ms of SCREEN_ON, with no remote key in
 *       between, marks the wake as a CEC wake too.</li>
 *   <li><b>From the lamp-only standby</b> (STR blocked, e.g. USB host on the cable; Android awake): org.lumen.tvinput
 *       sees the source's &lt;Active Source&gt; (InputChangeListener) and calls StandbyStateProvider "cec_wake" ->
 *       {@link #onWakeRequest}: the two switches plus the device type (playback / tuner / recorder only), then
 *       StandbyController.exit("cec_otp:...").</li>
 *   <li><b>After a CEC wake</b> the projector stays on, picture or not, remote key or not, as on every stock system
 *       (stock services.jar, XRMService, the vendor service and newsettings have no timer that puts it back to
 *       sleep).</li>
 * </ul>
 *
 * <b>Going dark</b>: a real STR sleep is an Android sleep, so HdmiControlService itself broadcasts &lt;Standby&gt;
 * (tv_send_standby_on_sleep); {@link #onScreenOff} only keeps the CPU up {@value #TX_HOLD_MS} ms so that message
 * leaves before the suspend. The lamp-only standby keeps Android awake, so {@link #onLampOnlyStandby} sends it: the TV
 * takes the active source back (an echoed &lt;Standby&gt; from the old source is then "not from the active source"),
 * 300 ms later a directed &lt;Standby&gt; to every known device, the audio system first. A real power-off
 * (ACTION_SHUTDOWN) switches the framework OTP wake and the vendor flag off (both back at the next start): no CEC cold
 * boot (decision PLAN Q13). The vendor drops a received &lt;Standby&gt; while its flag is off ("Alice, turn
 * off").
 *
 * <b>Console off</b>: &lt;Standby&gt; from the watched source makes HdmiControlService call goToSleep(HDMI); that is a
 * foreign sleep and goes through PowerPolicy's sleep path (lamp off, STR gate). Logged here.
 *
 * <b>Waking up</b> from the lamp-only standby (Android stayed awake): 4 s later, with "Turn on the soundbar with
 * the projector" on and an audio system known but system audio off: &lt;System Audio Mode Request&gt;
 * (HdmiTvClient.setSystemAudioMode), then once &lt;User Control Pressed&gt; Power On (powerOnDevice). After an Android
 * wake the framework asks the soundbar itself when its discovery is done, as on stock; an app request during that
 * discovery turned System Audio off and ended ARC (WakeRules.appSystemAudioRequest).
 *
 * Threading: entry points on the main thread except {@link #onWakeRequest} (provider binder thread);
 * binder / HAL work on "lumen-cec". Every entry point is shielded.
 */
public final class CecPolicy {
    private static final String TAG = "LumenCec";

    /** CPU kept up after SCREEN_OFF so the framework's &lt;Standby&gt; leaves before the suspend. */
    static final long TX_HOLD_MS = 2_000;
    static final long AVR_FALLBACK_MS = 4_000;
    static final long INTERNAL_TO_STANDBY_MS = 300;
    private static final long STARTUP_DELAY_MS = 15_000;
    /** The start's vendor flag write, retried this often while the vendor service is not up, at most this often. */
    static final long START_RETRY_MS = 2_000;
    static final int START_RETRIES = 60;
    /** tvinput's &lt;Active Source&gt; this soon after SCREEN_ON (no remote key between) = a CEC wake. */
    static final long CEC_AFTER_WAKE_MS = 10_000;

    private static Context sApp;
    private static SafeHandler sWorker;
    private static PowerManager sPm;
    private static PowerManager.WakeLock sTxLock;

    // ---- main thread
    /** Uptime of the last accepted CEC wake, -1 = none pending. */
    private static long sCecWakeAt = -1;
    private static String sCecWakeWho = "";
    private static long sLastUserKeyAt;
    // ---- lumen-cec
    /** The start's vendor flag write went through; its tries so far. */
    private static boolean sStarted;
    private static int sStartTries;
    // ---- any thread
    /** The two switches let HDMI devices wake the projector at the last sleep. */
    private static volatile boolean sWakeAllowedAtSleep;
    /** elapsedRealtime - uptimeMillis at the last SCREEN_OFF (grows only while the SoC is suspended); -1 = unknown. */
    private static volatile long sSuspendedMsAtOff = -1;
    private static volatile long sScreenOnAt = -CEC_AFTER_WAKE_MS;

    private static final Object AVR_TOKEN = new Object();

    private CecPolicy() {}

    // =================================================================== install

    /** App.onCreate (main thread); idempotent, also called lazily by every entry point. */
    public static synchronized void install(Context ctx) {
        if (sApp != null) return;
        sApp = ctx.getApplicationContext();
        sWorker = SafeHandler.newThread("lumen-cec");
        CecSettings.useVendorWake(org.lumen.projector.Family.cecVendorWake());
        try {
            sPm = sApp.getSystemService(PowerManager.class);
            if (sPm != null) {
                sTxLock = sPm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "z9x:cecstandby");
                sTxLock.setReferenceCounted(false);
            }
        } catch (Throwable t) {
            Log.w(TAG, "wakelock: " + t);
        }
        try {
            BroadcastReceiver r = new BroadcastReceiver() {
                @Override public void onReceive(Context c, Intent i) {
                    if (i != null && Intent.ACTION_SHUTDOWN.equals(i.getAction())) onShutdown();
                }
            };
            // handled on lumen-cec, synchronously inside onReceive (ShutdownThread waits for receivers)
            sApp.registerReceiver(r, new IntentFilter(Intent.ACTION_SHUTDOWN), null, sWorker, Context.RECEIVER_EXPORTED);
        } catch (Throwable t) {
            Log.w(TAG, "shutdown receiver: " + t);
        }
        sWorker.postDelayed(CecPolicy::startup, STARTUP_DELAY_MS);
    }

    static SafeHandler worker() {
        return sWorker;
    }

    /**
     * lumen-cec, once per process: the one-time stock CEC defaults of an update (CecStockDefaults: on the HB a wake
     * switch the old image stored by itself goes back to stock off, and a pending restore of it is dropped), the
     * framework OTP wake back after a power-off, the values of removed settings dropped, then the vendor flag
     * ({@link #startVendorWake}).
     */
    private static void startup() {
        try {
            CecStockDefaults.applyOnce(sApp);
            restoreOtp("start");
            CecSettings.forgetRemoved(sApp);
            Log.i(TAG, "installed: CEC " + CecSettings.masterOn(sApp) + ", turn on with device " + CecSettings.wakeOn(sApp)
                    + ", send standby " + CecSettings.sendStandbyOn(sApp));
        } catch (Throwable t) {
            Log.w(TAG, "startup: " + t);
        }
        startVendorWake();
    }

    /**
     * lumen-cec: the vendor flag follows the switches at every start (or gets their value back after a power-off), as
     * the stock TV service writes its stored value at its start. Retried while the vendor service is not up.
     */
    private static void startVendorWake() {
        if (sStarted) return;
        try {
            sStarted = CecSettings.startVendorWake(sApp, "start of the projector app");
        } catch (Throwable t) {
            Log.w(TAG, "vendor wake start: " + t);
        }
        if (!sStarted && sStartTries++ < START_RETRIES) sWorker.postDelayed(CecPolicy::startVendorWake, START_RETRY_MS);
    }

    // =================================================================== guards

    /** Null when a CEC wake is allowed right now, else the reason (the two switches, as on stock). Any thread. */
    static String wakeBlock() {
        return WakeRules.wakeBlock(CecSettings.masterOn(sApp), CecSettings.wakeOn(sApp));
    }

    private static boolean isSourceType(int type) {
        return type == HdmiDeviceInfo.DEVICE_PLAYBACK || type == HdmiDeviceInfo.DEVICE_TUNER
                || type == HdmiDeviceInfo.DEVICE_RECORDER;
    }

    private static boolean interactive() {
        try {
            return sPm == null || sPm.isInteractive();
        } catch (Throwable t) {
            return true;
        }
    }

    // =================================================================== tvinput: <Active Source>

    /**
     * StandbyStateProvider call "cec_wake" from org.lumen.tvinput (binder thread): a CEC source became the
     * active source. Extras port, la, type, vendor, osd. Returns {accepted, standby}: accepted = the
     * projector is (or is now becoming) on for this device, so tvinput may open its input.
     */
    public static Bundle onWakeRequest(Context ctx, Bundle ex) {
        install(ctx);
        Bundle r = new Bundle();
        boolean standby = StandbyState.isActive();
        r.putBoolean("standby", standby);
        r.putBoolean("accepted", false);
        try {
            int port = ex == null ? -1 : ex.getInt("port", -1);
            int la = ex == null ? -1 : ex.getInt("la", -1);
            int type = ex == null ? -1 : ex.getInt("type", -1);
            String osd = ex == null ? null : ex.getString("osd");
            final String who = TextUtils.isEmpty(osd) ? "" : osd.trim();
            String what = "src=" + la + " type=" + type + " port=" + port + " '" + who + "'";
            boolean asleep = !standby && !interactive();
            if (!standby && !asleep) {
                r.putBoolean("accepted", true);                 // projector on: tvinput's own switch rule
                final long onAt = sScreenOnAt;
                if (sWakeAllowedAtSleep && SystemClock.uptimeMillis() - onAt < CEC_AFTER_WAKE_MS && isSourceType(type)) {
                    // the framework woke Android on <Image/Text View On> in a blocked sleep: only the bookkeeping
                    // (no remote prompt)
                    Ui.main().post(() -> {
                        if (sCecWakeAt >= 0 || sLastUserKeyAt > onAt || sScreenOnAt != onAt) return;
                        Log.i(TAG, "wake by HDMI-CEC (" + what + " right after SCREEN_ON, no remote key)");
                        noteCecWake(who);
                    });
                }
                return r;
            }
            String block = !isSourceType(type) || la <= 0 || la >= 15 ? "not a source device" : wakeBlock();
            if (block == null && StandbyState.shutdownInFlight()) block = "power-off in progress";
            if (block != null) {
                Log.i(TAG, "wake cec_as " + what + " ignored: " + block);
                return r;
            }
            if (standby) {
                Log.i(TAG, "wake cec_as " + what + " accepted: leaving standby");
                Ui.main().post(() -> {
                    noteCecWake(who);
                    StandbyController.exit("cec_otp:" + (who.isEmpty() ? "src " + la : who));
                });
            } else {
                Log.i(TAG, "wake cec_as " + what + " accepted: Android asleep, waking it");
                Ui.main().post(() -> noteCecWake(who));
                sPm.wakeUp(SystemClock.uptimeMillis(), PowerManager.WAKE_REASON_HDMI, "z9x:cec");
            }
            r.putBoolean("accepted", true);
        } catch (Throwable t) {
            Log.w(TAG, "wake request: " + t);
        }
        return r;
    }

    // =================================================================== screen hooks (App, main thread)

    /** SCREEN_OFF: hold the CPU for the &lt;Standby&gt; TX; note what the wake will be compared with. */
    public static void onScreenOff(Context ctx) {
        try {
            install(ctx);
            noteSleep();
            sSuspendedMsAtOff = suspendedMs();
            acquireTx();
            sWorker.post(CecPolicy::sleepWork);
        } catch (Throwable t) {
            Log.w(TAG, "screen off: " + t);
        }
    }

    /** lumen-cec, right after SCREEN_OFF (the "z9x:cecstandby" wakelock is held). */
    private static void sleepWork() {
        try {
            if (lastSleepReasonHdmi()) {
                Log.i(TAG, "sleep: HdmiControlService put Android to sleep (the watched device sent <Standby> or a"
                        + " CEC power key): the projector's sleep path runs (lamp off, STR)");
            }
            startVendorWake();                              // only until the start's write went through
            sWakeAllowedAtSleep = wakeBlock() == null;
            boolean tx = Boolean.TRUE.equals(CecSettings.masterOn(sApp)) && Boolean.TRUE.equals(CecSettings.sendStandbyOn(sApp))
                    && CecDevices.any(sApp);
            if (!tx) releaseTx();                           // nothing to send: suspend at once
        } catch (Throwable t) {
            Log.w(TAG, "sleep work: " + t);
            releaseTx();
        }
    }

    /** SCREEN_ON: a CEC wake (the vendor names cec0) is marked, any other wake is the user's (soundbar on). */
    public static void onScreenOn(Context ctx) {
        try {
            install(ctx);
            releaseTx();
            sScreenOnAt = SystemClock.uptimeMillis();
            final long atOff = sSuspendedMsAtOff;
            final long now = suspendedMs();
            sWorker.post(() -> {
                try {
                    restoreOtp("wake");                     // a power-off restore that failed at the start
                    boolean suspended = atOff >= 0 && now - atOff >= WakeRules.SUSPENDED_MIN_MS;
                    Integer source = suspended ? CecSettings.vendorWakeSource() : null;
                    if (WakeRules.wokeByHdmi(suspended, source)) {
                        Log.i(TAG, "wake from STR by HDMI-CEC (vendor wake source " + source + ")");
                        Ui.main().post(() -> {
                            noteCecWake("");
                            avrOnLater("cec wake", true);
                        });
                        return;
                    }
                    Ui.main().post(() -> avrOnLater("screen on", true));
                } catch (Throwable t) {
                    Log.w(TAG, "screen on: " + t);
                }
            });
        } catch (Throwable t) {
            Log.w(TAG, "screen on: " + t);
        }
    }

    // =================================================================== StandbyController hooks (main thread)

    /**
     * The lamp-only standby holds (STR blocked, Android stays awake): no framework &lt;Standby&gt; comes,
     * so send it ourselves (tv_send_standby_on_sleep is the single setting for both paths).
     */
    public static void onLampOnlyStandby(Context ctx, final String reason) {
        try {
            install(ctx);
            noteSleep();
            sWorker.post(() -> sendStandbyToDevices(reason));
        } catch (Throwable t) {
            Log.w(TAG, "lamp-only standby: " + t);
        }
    }

    /** StandbyController.exit (any wake from the lamp-only standby; noteCecWake of a cec_otp exit ran already). */
    public static void onStandbyExit(Context ctx, String why) {
        try {
            install(ctx);
            avrOnLater(why, false);
        } catch (Throwable t) {
            Log.w(TAG, "standby exit: " + t);
        }
    }

    /**
     * Main thread: this wake was accepted from an HDMI device over CEC and no remote key came since
     * (Lumen OS 1.0: RemoteAutoPair does not ask for the remote then; the user may only watch HDMI).
     */
    public static boolean cecWakeActive() {
        return sCecWakeAt >= 0 && sLastUserKeyAt <= sCecWakeAt;
    }

    /** Any global remote key (PowerUi -> StandbyController.noteUserActivity). */
    public static void onUserKey() {
        sLastUserKeyAt = SystemClock.uptimeMillis();
    }

    // =================================================================== shutdown (lumen-cec, inside onReceive)

    private static void onShutdown() {
        try {
            if (Boolean.TRUE.equals(CecSettings.wakeOn(sApp))) {
                // the vendor HAL arms its own OTP wake from this setting (enableWakeupByOtp); a real
                // power-off must never end in a CEC cold boot
                CecSettings.setRestoreOtpPending(sApp, true);
                if (!CecSettings.setWake(sApp, false)) CecSettings.setRestoreOtpPending(sApp, false);
            }
            // the vendor arms the PM CEC wake source from its own flag (no step of its sleep or shutdown path clears
            // it): off for the power-off, back at the next start
            CecSettings.holdVendorWakeOff(sApp);
        } catch (Throwable t) {
            Log.w(TAG, "shutdown: " + t);
        }
    }

    // =================================================================== wake bookkeeping (main thread)

    private static void noteCecWake(String who) {
        sCecWakeAt = SystemClock.uptimeMillis();
        sCecWakeWho = who == null ? "" : who;
        Log.i(TAG, "CEC wake" + (sCecWakeWho.isEmpty() ? "" : " by '" + sCecWakeWho + "'") + ": stays on (stock)");
    }

    /** The projector goes dark: the CEC wake of this viewing is over. */
    private static void noteSleep() {
        sCecWakeAt = -1;
    }

    // =================================================================== lumen-cec work

    private static void sendStandbyToDevices(String reason) {
        try {
            if (!Boolean.TRUE.equals(CecSettings.masterOn(sApp)) || !Boolean.TRUE.equals(CecSettings.sendStandbyOn(sApp))) return;
            if (!CecDevices.any(sApp)) return;
            HdmiControlManager m = CecSettings.hm(sApp);
            HdmiTvClient tv = m == null ? null : m.getTvClient();
            if (tv == null) return;
            // the TV takes the active source back first (F9: an echoed <Standby> is then ignored)
            tv.selectDevice(HdmiDeviceInfo.ADDR_INTERNAL, Runnable::run,
                    (result, la) -> Log.i(TAG, "standby: internal source selected -> " + result));
            SystemClock.sleep(INTERNAL_TO_STANDBY_MS);
            if (!StandbyState.isActive()) return;          // woken meanwhile
            // directed <Standby> from the TV (LA 0) to every known device, the audio system first
            // (HdmiTvClient.sendStandby; HdmiControlManager.powerOffDevice would send from the
            // "remote control source" address, which a TV does not have)
            List<CecDevices.Dev> devs = CecDevices.read(sApp);
            int sent = 0;
            for (int pass = 0; pass < 2; pass++) {
                for (CecDevices.Dev d : devs) {
                    if (d.isAudioSystem() != (pass == 0)) continue;
                    try {
                        tv.sendStandby(d.id);
                        sent++;
                    } catch (Throwable t) {
                        Log.w(TAG, "sendStandby " + d.la + ": " + t);
                    }
                }
            }
            Log.i(TAG, "standby: <Standby> to " + sent + " HDMI device(s) (lamp-only standby, " + reason + ")");
        } catch (Throwable t) {
            Log.w(TAG, "standby to devices: " + t);
        }
    }

    private static void avrOnLater(String why, boolean androidWoke) {
        sWorker.removeCallbacksAndMessages(AVR_TOKEN);
        if (!WakeRules.appSystemAudioRequest(androidWoke)) {
            Log.i(TAG, "soundbar: the framework asks it after its discovery (" + why + ", Android wake)");
            return;
        }
        sWorker.postDelayed(() -> avrOn(why, false), AVR_TOKEN, WakeRules.AVR_ON_DELAY_MS);
    }

    private static void avrOn(String why, boolean fallback) {
        try {
            if (!interactive() || StandbyState.isActive()) return;
            if (!CecSettings.avrOn(sApp)) return;
            if (!Boolean.TRUE.equals(CecSettings.masterOn(sApp)) || !Boolean.TRUE.equals(CecSettings.soundbarOn(sApp))) return;
            HdmiDeviceInfo avr = CecDevices.audioSystem(sApp);
            if (avr == null) return;
            HdmiControlManager m = CecSettings.hm(sApp);
            if (m == null) return;
            if (m.getSystemAudioMode()) {
                if (fallback) Log.i(TAG, "soundbar on (system audio active)");
                return;
            }
            HdmiTvClient tv = m.getTvClient();
            if (!fallback) {
                if (tv == null) return;
                Log.i(TAG, "soundbar: <System Audio Mode Request> (" + why + ")");
                tv.setSystemAudioMode(true, result -> Log.i(TAG, "soundbar: system audio mode -> " + result));
                sWorker.postDelayed(() -> avrOn(why, true), AVR_TOKEN, AVR_FALLBACK_MS);
            } else {
                Log.i(TAG, "soundbar still off: <User Control Pressed> Power On to " + avr.getLogicalAddress());
                m.powerOnDevice(avr);
            }
        } catch (Throwable t) {
            Log.w(TAG, "soundbar on: " + t);
        }
    }

    /** lumen-cec: the framework OTP wake back after the power-off switched it off. */
    private static void restoreOtp(String why) {
        try {
            if (!CecSettings.restoreOtpPending(sApp)) return;
            if (CecSettings.setWake(sApp, true)) {
                CecSettings.setRestoreOtpPending(sApp, false);
                Log.i(TAG, "turn on with an HDMI device: back on after the power-off (" + why + ")");
            }
        } catch (Throwable t) {
            Log.w(TAG, "restore OTP: " + t);
        }
    }

    /** Time the SoC spent suspended since boot (elapsedRealtime counts it, uptimeMillis does not). */
    private static long suspendedMs() {
        return SystemClock.elapsedRealtime() - SystemClock.uptimeMillis();
    }

    private static boolean lastSleepReasonHdmi() {
        try {
            return sPm != null && sPm.getLastSleepReason() == PowerManager.GO_TO_SLEEP_REASON_HDMI;
        } catch (Throwable t) {
            return false;
        }
    }

    private static void acquireTx() {
        try { if (sTxLock != null) sTxLock.acquire(TX_HOLD_MS); } catch (Throwable t) { Log.w(TAG, "tx wakelock: " + t); }
    }

    private static void releaseTx() {
        try { if (sTxLock != null && sTxLock.isHeld()) sTxLock.release(); } catch (Throwable t) { Log.w(TAG, "tx wakelock release: " + t); }
    }
}
