// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.os.SystemProperties;
import android.util.Log;

import org.lumen.projector.ak.AkOverlay;
import org.lumen.projector.geometry.GeometryOwner;
import org.lumen.projector.geometry.HeldMotor;
import org.lumen.projector.hal.AutoKstMode;
import org.lumen.projector.hal.Gmpf2Client;
import org.lumen.projector.hal.GmpfClient;
import org.lumen.projector.hal.ManualFocus;

import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Date;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Owner of the vendor's gmpf HAL in the app, one per process, for both families of XGIMI (HIDL: the Z9X and the RS 20 line,
 * AIDL: the Z9X HB): the connection, its death and its reconnect, the focus events, the keystone calls and the switches. What
 * a family's vendor expects at power-on is its {@link Handshake}; what its stock lacks, the family answers (Family.setupHas).
 *
 * Threads: "lumen-hal" (handshake, reconnect, getters/setters, callback-driven work, Hal.run/query
 * of the modules), "lumen-motor" (MotorController: manualFocus + watchdog), "lumen-kst" (blocking
 * autoKst/newAutoKst), "lumen-ak" (the acks of the AK overlay only, Hal.runAk).
 * Nothing here runs a HAL call on the main thread (the clients also refuse it).
 *
 * Focus events: the binder callback only posts the event to the MAIN thread (dispatchEvent): AK events 105-118 and 120 go to
 * AkOverlay.onFocusEvent first; 105 "AK_Curtain_Fit_Guide" opens the stock fit-to-screen hint window (core
 * CurtainAlignOverlay); then every Hal.FocusEventListener sees the event; unless AkOverlay handled it, the old handling
 * (AF toasts, motor-limit stop, curtain hint) runs on the "lumen-hal" thread.
 *
 * HAL death: reconnect with backoff, stop a flagged move, register for the focus events again, then send what the vendor lost
 * ({@link BootStates}). After every (re)connect the Hal.addConnectedListener hooks run (PowerPolicy: re-check the lamp and
 * send a lamp-on that is still pending while the screen is on).
 */
final class HalController {
    private static final String TAG = "LumenHal";

    /** Event 120: at most one offer per 10 s, none within 30 s after our own keystone, 5 per process. */
    private static final long CURTAIN_OFFER_GAP_MS = 10_000;
    private static final long CURTAIN_QUIET_AFTER_KST_MS = 30_000;
    private static final int MAX_CURTAIN_OFFERS = 5;
    private static final long RECONNECT_MIN_MS = 500;
    private static final long RECONNECT_MAX_MS = 10_000;
    private static final long AF_DEBOUNCE_MS = 1_000;
    private static final long AF_BUSY_MS = 15_000;
    private static final int MAX_EVENTS = 20;

    interface ToggleResult {
        /** Main thread. Value null = unknown (not connected / error). */
        void onToggles(Map<HalToggle, Boolean> values);
    }

    interface TextResult {
        void onText(String text);
    }

    private static volatile HalController sInstance;

    static synchronized HalController get(Context c) {
        if (sInstance == null) sInstance = new HalController(c.getApplicationContext());
        return sInstance;
    }

    /** The instance if App.onCreate created it, else null (used by the public Hal facade). */
    static HalController peek() {
        return sInstance;
    }

    private final Context app;
    private final SafeHandler hal = SafeHandler.newThread("lumen-hal");
    private final SafeHandler kst = SafeHandler.newThread("lumen-kst");
    private final SafeHandler ak = SafeHandler.newThread("lumen-ak");
    private final GmpfClient client;
    private final Gmpf2Client client2 = new Gmpf2Client();
    private final SharedPreferences state;
    private final AtomicBoolean kstInFlight = new AtomicBoolean();
    private final MotorController motor;
    private final Handshake handshake;
    /** What the handshake told the vendor of the boot, sent again to a vendor that lost it. */
    final BootStates bootStates = new BootStates();
    private final ArrayDeque<String> events = new ArrayDeque<>();

    // hal-thread state
    private boolean started;
    /** The handshake has connected once: from now on a death is followed by a reconnect. */
    private boolean linked;
    private boolean reconnecting;
    private long reconnectDelay = RECONNECT_MIN_MS;
    private long generation;
    private int curtainOffers;
    private long lastCurtainEventAt = -100_000L;

    private volatile boolean connected;
    private volatile long afBusyUntil;
    /** elapsedRealtime when our last autoKst/newAutoKst returned (kst thread writes). */
    private volatile long lastKstEndAt = -100_000L;
    private long lastAfRequestAt = -100_000L;   // main thread

    private final Runnable tick = this::tick;
    private final Runnable reconnectTick = this::reconnectTick;

    private HalController(Context app) {
        this.app = app;
        // a direct boot aware family starts its handshake before the user unlocks
        Context store = Family.DIRECT_BOOT ? app.createDeviceProtectedStorageContext() : app;
        this.state = store.getSharedPreferences("hal_state", Context.MODE_PRIVATE);
        // binder thread: only post
        this.client = new GmpfClient((type, value) -> Ui.main().post(() -> dispatchEvent(type, value)));
        MotorController.takeOver(app, state);
        this.motor = new MotorController(app, SafeHandler.newThread("lumen-motor"), HeldMotor.Written.BEFORE_THE_START, true,
                new MotorController.Vendor() {
                    @Override public boolean ready() { return client.isConnected(); }

                    @Override public boolean keystoneRuns() { return kstInFlight.get(); }

                    @Override public void send(ManualFocus value) throws Exception { client.manualFocus(value); }
                });
        GeometryOwner.keystone(() -> kstInFlight.get() || AkOverlay.isActive());
        this.handshake = Family.handshake(this);
        AfCardOverlay.install(new ControllerAfCardHost(this));   // the one autofocus card answers through this controller
    }

    MotorController motor() { return motor; }

    Context appContext() { return app; }

    /** 1.0.8: the user stopped the AF on the AF card (AfCardOverlay): the busy flag ends now. Any thread. */
    void noteAfEnded() { afBusyUntil = 0; }

    GmpfClient client() { return client; }

    Gmpf2Client client2() { return client2; }

    SafeHandler halHandler() { return hal; }

    SafeHandler akHandler() { return ak; }

    boolean isKeystoneInFlight() { return kstInFlight.get(); }

    boolean isConnected() { return connected; }

    /** v6.3.1: true once the boot handshake (incl. goToBootCompleted(1)) is complete. Any thread. */
    boolean isHandshakeDone() { return handshake.done(); }

    // ================================================================== start / handshake
    /** Idempotent. Called from Application.onCreate and BOOT_COMPLETED. */
    void start() {
        hal.post(() -> {
            if (started) return;
            started = true;
            handshake.start();
            hal.post(tick);
        });
    }

    void onBootCompleted() {
        start();
    }

    private void tick() {
        hal.removeCallbacks(tick);
        handshake.tick();
    }

    /** Handshake: its next turn in {@code ms}. */
    void again(long ms) { hal.postDelayed(tick, ms); }

    /** Handshake: connects, and runs the connect hooks; false = the vendor is not there. */
    boolean firstConnect() {
        if (!connect()) return false;
        linked = true;
        fireConnected();
        return true;
    }

    /** The wait before the next try to connect: twice the one before, up to 10 s. */
    long nextBackoff() {
        long d = reconnectDelay;
        reconnectDelay = Math.min(reconnectDelay * 2, RECONNECT_MAX_MS);
        return d;
    }

    /** The vendor's service with a link to its death, a flagged move stopped, the focus events registered. */
    private boolean connect() {
        final long mine = ++generation;
        if (!client.connect(() -> hal.post(() -> onHalDied(mine)))) return false;
        connected = true;
        reconnectDelay = RECONNECT_MIN_MS;
        motor.stopAndWait(3_000);                             // a move that an older process or connection left running
        handshake.register();
        return true;
    }

    /** The call behind {@code key} was delivered in this boot. An unreadable boot_id is no boot (the call goes out again). */
    boolean sentInThisBoot(String key) {
        String boot = bootId();
        return boot != null && boot.equals(state.getString(key, null));
    }

    void markSentInThisBoot(String key) {
        String boot = bootId();
        if (boot == null) return;                             // unreadable boot_id: never persist a placeholder
        if (!state.edit().putString(key, boot).commit()) Log.e(TAG, "could not persist " + key);
    }

    /** /proc/sys/kernel/random/boot_id, or null when unreadable (also exposed as Hal.bootId). */
    static String bootId() {
        try (InputStream in = new FileInputStream("/proc/sys/kernel/random/boot_id")) {
            byte[] buf = new byte[64];
            int n = in.read(buf);
            if (n <= 0) return null;
            String s = new String(buf, 0, n, StandardCharsets.US_ASCII).trim();
            return s.length() >= 16 ? s : null;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    // ================================================================== death / reconnect
    private void onHalDied(long of) {
        if (of != generation) return;                         // stale notice of an older connection
        Log.w(TAG, "vendor gmpf service died");
        connected = false;
        client.dropConnection();
        client2.dropConnection();                             // same vendor process
        motor.onHalDied();
        if (!linked) {
            hal.post(tick);
            return;
        }
        reconnecting = true;
        reconnectDelay = RECONNECT_MIN_MS;
        hal.removeCallbacks(reconnectTick);
        hal.postDelayed(reconnectTick, RECONNECT_MIN_MS);
    }

    private void reconnectTick() {
        if (!reconnecting) return;
        if (!connect()) {
            hal.postDelayed(reconnectTick, nextBackoff());
            return;
        }
        reconnecting = false;
        Log.i(TAG, "reconnected to the vendor gmpf service");
        bootStates.restore(client);
        fireConnected();
        if (!handshake.done()) hal.post(tick);                // resume an unfinished handshake
    }

    /** hal thread: Hal.addConnectedListener hooks (e.g. PowerPolicy re-checks the lamp). */
    private void fireConnected() {
        firedHooks.clear();
        for (Runnable r : Hal.CONNECT_LISTENERS) {
            firedHooks.add(r);
            try { r.run(); } catch (Throwable t) { Log.w(TAG, "connected listener: " + t); }
        }
    }

    /**
     * The hooks that ran on the last connect (hal thread only). On a restart within a boot (crash, APK update) and with the
     * direct boot split the HAL connects before the modules are installed (DreamLamp, TimerLamp, ManualKeystonePanel,
     * OpticalZoomPanel, EarcLink...): their hooks would wait for the next reconnect, and their recovery is for this case
     * (seen on a Z9X HB: a dim lamp stayed dim after a reboot).
     */
    private final java.util.Set<Runnable> firedHooks =
            java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());

    /** Runs, once, the connect hooks added after the last connect fired (end of App.startModules). Any thread. */
    void runLateConnectHooks() {
        hal.post(() -> {
            if (!connected) return;
            int n = 0;
            for (Runnable r : Hal.CONNECT_LISTENERS) {
                if (!firedHooks.add(r)) continue;
                n++;
                try { r.run(); } catch (Throwable t) { Log.w(TAG, "late connected listener: " + t); }
            }
            Log.i(TAG, "late connect hooks: " + n + " run (" + firedHooks.size() + " in all)");
        });
    }

    // ================================================================== focus events
    /** AK overlay event range forwarded to AkOverlay first (stock spec 1.1 / 2.6, 120 = curtain). */
    static boolean isAkEvent(int type) {
        return (type >= 105 && type <= 118) || type == 120;
    }

    /** MAIN thread, in arrival order. */
    private void dispatchEvent(int type, String value) {
        String line = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date()) + "  " + type
                + (value == null || value.isEmpty() ? "" : " \"" + value + "\"");
        Log.i(TAG, "focusEvent type=" + type + " value=" + value);
        synchronized (events) {
            events.addLast(line);
            while (events.size() > MAX_EVENTS) events.removeFirst();
        }
        boolean handled = false;
        // Lumen 1.0.8: the AF card (stock AutoMaticFA) opens on 4/8/10/333/334/335 and sends sendFocusStatus(4) after its
        // first frame (without it the vendor waits 3 s and ends the AF with an error); it closes on 5/7/2
        try {
            AfCardOverlay.onFocusEvent(type);
        } catch (Throwable t) {
            Log.w(TAG, "AfCardOverlay.onFocusEvent(" + type + "): " + t);
        }
        // optical zoom: every AK runs XGIMI's zoomReset (106 = AK start, 303 = its walk back failed), and the
        // AK report (116) says whether it was a screen fit (logs/z9x_zoom_103/live_full3.txt)
        try {
            if (type == 106 || type == 303) org.lumen.projector.panel.OpticalZoomPanel.onVendorZoomReset(app, type);
            else if (type == 116) org.lumen.projector.panel.OpticalZoomPanel.onAkReport(app, value);
        } catch (Throwable t) {
            Log.w(TAG, "zoom hook " + type + ": " + t);
        }
        if (isAkEvent(type)) {
            try {
                handled = AkOverlay.onFocusEvent(type, value);
            } catch (Throwable t) {
                Log.w(TAG, "AkOverlay.onFocusEvent(" + type + "): " + t);
            }
        }
        // the stock fit-to-screen hint window: "Fit to screen now" (newAutoKst(11)) with fit on makes the vendor reset
        // the keystone, send 105 "AK_Curtain_Fit_Guide" and wait for newAutoKst(12), forever without the window
        if (CurtainAlignOverlay.onFocusEvent(type, value)) handled = true;
        for (Hal.FocusEventListener l : Hal.LISTENERS) {
            try { l.onFocusEvent(type, value); } catch (Throwable t) { Log.w(TAG, "focus listener: " + t); }
        }
        if (!handled) hal.post(() -> onFocusEvent(type, value));
    }

    /** "lumen-hal" thread: the v6 handling of events nobody else consumed. */
    private void onFocusEvent(int type, String value) {
        long now = SystemClock.elapsedRealtime();
        switch (type) {
            case 4: case 8: case 10: case 333: case 334: case 335:
                afBusyUntil = now + AF_BUSY_MS;
                // no toast over the AF card (the vendor's camera measures the card); a toast only when the card
                // could not be shown (the auto keystone overlay is up, or the window was refused)
                Ui.main().post(() -> { if (!AfCardOverlay.isShown()) Ui.toast(app, R.string.toast_af_running); });
                break;
            case 5:
                afBusyUntil = 0;
                break;
            case 2:
                afBusyUntil = 0;
                Ui.toast(app, R.string.toast_af_failed);
                break;
            case 7:
                // the AF could not start (stock says so in both families). The card closes on 7 without a stop, so the
                // 15 s busy window must end here, or the focus key is ignored ("AF running") with nothing on screen
                afBusyUntil = 0;
                Ui.toast(app, R.string.af_init_failed);
                break;
            case 18:
                // stock of both families: AF done and fine-tuning offered
                if (value != null && value.contains("AF_Success_Into_Adjust")) Ui.toast(app, R.string.af_done_fine_tune);
                break;
            case 0: case 1:
                motor.stop();                                  // motor limit reached
                break;
            case 120:
                onCurtainEvent(now);
                break;
            default:
                break;
        }
    }

    /**
     * Event 120 (curtain adapt). Stock only OFFERS the re-fit here (CurtainGuideDialog; newAutoKst(11)
     * runs only on the user's click), so this never calls a keystone itself: if "Fit to the screen"
     * is on the family shows its offer (Family.offerCurtainFit). Ignored while a
     * keystone runs and for 30 s after ours returned; at most one offer per 10 s and 5 per process.
     * hal thread.
     */
    private void onCurtainEvent(long now) {
        if (kstInFlight.get() || now - lastKstEndAt < CURTAIN_QUIET_AFTER_KST_MS) {
            Log.i(TAG, "curtain event ignored: keystone running or just finished");
            return;
        }
        if (now - lastCurtainEventAt < CURTAIN_OFFER_GAP_MS || curtainOffers >= MAX_CURTAIN_OFFERS) return;
        lastCurtainEventAt = now;
        try {
            if (client.getCurtainFit()) {
                curtainOffers++;
                Log.i(TAG, "curtain event: offering fit-to-screen (" + curtainOffers + "/" + MAX_CURTAIN_OFFERS + ")");
                Family.offerCurtainFit(app);
            }
        } catch (Throwable t) {
            Log.w(TAG, "curtain event: " + t);
        }
    }

    List<String> recentEvents() {
        synchronized (events) {
            return new ArrayList<>(events);
        }
    }

    // ================================================================== user actions
    /** Result of a user request (Lumen OS 1.0: the SetupBridge reports it; the other callers ignore it). */
    static final int REQ_OK = 0, REQ_BUSY = 1, REQ_NOT_READY = 2, REQ_UNSUPPORTED = 3;

    /** An autofocus is running (vendor focus events) right now. Any thread. */
    boolean isAfBusy() {
        return SystemClock.elapsedRealtime() < afBusyUntil;
    }

    /** Remote focus key (UP) or settings: sendFocusStatus(44). Main thread (or the bridge's binder thread). */
    int requestAutofocus() {
        long now = SystemClock.elapsedRealtime();
        if (now - lastAfRequestAt < AF_DEBOUNCE_MS) return REQ_BUSY;
        lastAfRequestAt = now;
        if (now < afBusyUntil) { Log.i(TAG, "autofocus key ignored: AF running"); return REQ_BUSY; }
        if (AkOverlay.isActive()) { Log.i(TAG, "autofocus key ignored: auto keystone overlay active"); return REQ_BUSY; }
        if (!connected) { Ui.toast(app, R.string.toast_not_ready); return REQ_NOT_READY; }
        if (kstInFlight.get() || motor.isMoving()) { Log.i(TAG, "autofocus ignored: keystone or motor busy"); return REQ_BUSY; }
        // 1.0.8 (parity focus item 10): the focus key closes the manual focus window first, as stock FocusAdjust
        // does; its exit then sends no manualFocus(2), which would interrupt the AF just started
        ManualFocusWindow.closeForAutofocus();
        Ui.toast(app, R.string.toast_af);
        hal.post(() -> {
            if (kstInFlight.get() || motor.isMoving() || AkOverlay.isActive()) {
                Log.i(TAG, "autofocus skipped: keystone (ours or the vendor's) or motor busy");
                return;
            }
            try {
                client.sendRemoteAutofocus();
                Log.i(TAG, "sendFocusStatus(44)");
            } catch (Throwable t) {
                Log.w(TAG, "sendFocusStatus(44): " + t);
                Ui.toast(app, R.string.toast_failed);
            }
        });
        return REQ_OK;
    }

    /**
     * "Auto keystone now" (autoKst) or "Fit to screen now" (newAutoKst(11)). User action only; the remote, voice and Setup
     * paths reach here without a row of a menu, so a keystone that the family lacks is refused here.
     * The busy flag is claimed HERE, on the calling thread, so a second request while one is
     * queued or running shows "Please wait: auto keystone is running" instead of running again, and a
     * manual move started after this point is refused by MotorController.
     */
    int requestKeystone(boolean fit) {
        if (!Family.setupHas(fit ? "kst_fit" : "kst_auto")) {
            Log.i(TAG, (fit ? "fit" : "keystone") + " request refused: this family has none");
            return REQ_UNSUPPORTED;
        }
        if (!connected) { Ui.toast(app, R.string.toast_not_ready); return REQ_NOT_READY; }
        if (AkOverlay.isActive() || SystemClock.elapsedRealtime() < afBusyUntil) {
            Ui.toast(app, R.string.toast_kst_busy);
            return REQ_BUSY;
        }
        if (!kstInFlight.compareAndSet(false, true)) {
            Ui.toast(app, R.string.toast_kst_busy);
            return REQ_BUSY;
        }
        if (!kst.post(() -> runKeystone(fit))) {
            kstInFlight.set(false);
            return REQ_NOT_READY;
        }
        return REQ_OK;
    }

    /**
     * "Continue" (OK) on the stock fit-to-screen hint window (core CurtainAlignOverlay): newAutoKst(12), as stock
     * AuxiliaryCurtainAlignDialog.onKeyUp. Stock sends it at once; Lumen keeps its keystone interlock (one keystone at a
     * time, confirmed motor stop). Any thread.
     */
    void requestCurtainAlign() {
        if (!Family.setupHas("kst_fit")) {
            Log.i(TAG, "curtain align refused: this family has none");
            return;
        }
        if (!connected) { Ui.toast(app, R.string.toast_not_ready); return; }
        if (!kstInFlight.compareAndSet(false, true)) {
            Log.w(TAG, "curtain align: a keystone is still running");
            Ui.toast(app, R.string.toast_kst_busy);
            return;
        }
        if (!kst.post(this::runCurtainAlign)) kstInFlight.set(false);
    }

    /** kst thread: newAutoKst(12) after a confirmed motor stop. The caller claimed kstInFlight. */
    private void runCurtainAlign() {
        try {
            if (!motor.stopAndWait(2_000) || !motor.isIdleConfirmed()) {
                Log.w(TAG, "curtain align refused: motor stop not confirmed (" + motor.describe() + ")");
                Ui.toast(app, R.string.toast_failed);
                return;
            }
            try {
                byte r = client.newAutoKst(AutoKstMode.CURTAIN_ALIGN);
                Log.i(TAG, "newAutoKst(12) -> " + r);
            } finally {
                lastKstEndAt = SystemClock.elapsedRealtime();
            }
        } catch (Throwable t) {
            Log.w(TAG, "curtain align: " + t);
            Ui.toast(app, R.string.toast_failed);
        } finally {
            kstInFlight.set(false);
            try { org.lumen.projector.setup.SetupEvents.kst(app); } catch (Throwable ignored) { }
        }
    }

    /**
     * kst thread. The caller has claimed kstInFlight; it is released here in finally.
     * Blocking HAL calls; gated on systemUIState 1 and bootAnimState 2 right now, and on a confirmed motor stop.
     */
    private void runKeystone(boolean fit) {
        try {
            if (!connected) return;
            int ui = client.getSystemUiState();
            int anim = client.getBootAnimState();
            if (ui != 1 || anim != 2) {
                Log.w(TAG, "keystone refused: systemUIState=" + ui + " bootAnimState=" + anim);
                Ui.toast(app, R.string.toast_wait_boot);
                return;
            }
            if (fit && !client.getCurtainFit()) {
                Ui.toast(app, R.string.toast_need_curtain);
                return;
            }
            if (!fit && Family.keystoneRefused(app, client, client2)) return;
            // Always go through the motor thread: this queues behind a startNow that is already
            // posted (it then sees the stop), sends manualFocus(2) only if something may be moving,
            // and every later startNow sees kstInFlight and refuses. Then require a confirmed idle
            // motor: not moving and no stop owed (a failed stop keeps both).
            if (!motor.stopAndWait(2_000) || !motor.isIdleConfirmed()) {
                Log.w(TAG, "keystone refused: motor stop not confirmed (" + motor.describe() + ")");
                Ui.toast(app, R.string.toast_failed);
                return;
            }
            Ui.toast(app, fit ? R.string.toast_fit : R.string.toast_kst);
            try {
                byte r = fit ? client.newAutoKst(AutoKstMode.CURTAIN_REFIT) : client.autoKst();
                Log.i(TAG, (fit ? "newAutoKst(11)" : "autoKst()") + " -> " + r);
            } finally {
                lastKstEndAt = SystemClock.elapsedRealtime();
            }
        } catch (Throwable t) {
            Log.w(TAG, "keystone: " + t);
            Ui.toast(app, R.string.toast_failed);
        } finally {
            kstInFlight.set(false);
            try { org.lumen.projector.setup.SetupEvents.kst(app); } catch (Throwable ignored) { }
        }
    }

    // ================================================================== toggles
    /** A switch that the family's stock lacks is neither read (its value stays null = unknown) nor written, whoever asks. */
    private static boolean has(HalToggle t) { return Family.setupHas(t.name()); }

    void readToggles(ToggleResult cb) {
        hal.post(() -> {
            Map<HalToggle, Boolean> m = new EnumMap<>(HalToggle.class);
            for (HalToggle t : HalToggle.values()) m.put(t, connected && has(t) ? safeGet(t) : null);
            Ui.main().post(() -> cb.onToggles(m));
        });
    }

    /** Called only on a user click. Sets, then reads back. */
    void setToggle(HalToggle t, boolean on, ToggleResult cb) {
        hal.post(() -> {
            if (!connected) {
                Ui.toast(app, R.string.toast_not_ready);
            } else if (!has(t)) {
                Log.i(TAG, "toggle " + t + " refused: this family has none");
            } else {
                try {
                    set(t, on);
                    Log.i(TAG, "toggle " + t + " -> " + on);
                } catch (Throwable e) {
                    Log.w(TAG, "toggle " + t + ": " + e);
                    Ui.toast(app, R.string.toast_failed);
                }
            }
            Map<HalToggle, Boolean> m = new EnumMap<>(HalToggle.class);
            for (HalToggle x : HalToggle.values()) m.put(x, connected && has(x) ? safeGet(x) : null);
            Ui.main().post(() -> cb.onToggles(m));
        });
    }

    private Boolean safeGet(HalToggle t) {
        try {
            switch (t) {
                case POWER_ON_AF: return client.getPowerOnAf();
                case POWER_ON_AK: return client.getPowerOnAk();
                case MOVE_AF: return client.getMoveAf();
                case MOVE_AK: return client.getMoveAk();
                case CURTAIN_FIT: return client.getCurtainFit();
                case OBSTACLE: return client.getObstacleAvoid();
                case POWER_ON_MUSIC: return client.getPowerOnMusic();
                default: return null;
            }
        } catch (Throwable e) {
            Log.w(TAG, "get " + t + ": " + e);
            return null;
        }
    }

    /** Fit to screen and obstacle avoidance go together: the shared Hal helpers (same sequence as the quick panel). */
    private void set(HalToggle t, boolean on) throws Exception {
        switch (t) {
            case POWER_ON_AF: client.setPowerOnAf(on); break;
            case POWER_ON_AK: client.setPowerOnAk(on); break;
            case MOVE_AF:
                client.setMoveAf(on);
                Ui.main().post(org.lumen.projector.power.StandbyController::noteUserMoveAf);
                break;
            case MOVE_AK: client.setMoveAk(on); break;         // on every mount, the ceiling too, as stock
            case CURTAIN_FIT: Hal.setCurtainFitCoupled(client, on); break;      // ON also obstacle ON
            case OBSTACLE: Hal.setObstacleAvoidCoupled(client, on); break;      // OFF also fit OFF
            case POWER_ON_MUSIC: client.setPowerOnMusic(on); break;
            default: break;
        }
    }

    // ================================================================== diagnostics
    void readDiagnostics(TextResult cb) {
        hal.post(() -> {
            StringBuilder sb = new StringBuilder();
            line(sb, "ro.lumen.version", prop("ro.lumen.version"));
            line(sb, "vendor.xgimi.ledOn", prop("vendor.xgimi.ledOn"));
            handshake.describe(sb);
            if (connected) {
                try {
                    line(sb, "systemUIState / bootAnimState", client.getSystemUiState() + " / " + client.getBootAnimState());
                } catch (Throwable t) {
                    line(sb, "systemUIState / bootAnimState", "error");
                }
            }
            line(sb, "Focus motor", motor.describe());
            List<String> ev = recentEvents();
            sb.append("Recent focus events:");
            if (ev.isEmpty()) sb.append(" none");
            for (int i = ev.size() - 1, n = 0; i >= 0 && n < 8; i--, n++) sb.append('\n').append("  ").append(ev.get(i));
            String text = sb.toString();
            Ui.main().post(() -> cb.onText(text));
        });
    }

    static void line(StringBuilder sb, String k, String v) {
        sb.append(k).append(": ").append(v == null || v.isEmpty() ? "—" : v).append('\n');
    }

    static String prop(String k) {
        try {
            return SystemProperties.get(k);
        } catch (Throwable t) {
            return "";
        }
    }
}
