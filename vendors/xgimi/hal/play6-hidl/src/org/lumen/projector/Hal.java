// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.content.Context;
import android.os.IHwBinder;
import android.os.SystemClock;
import android.util.Log;

import org.lumen.projector.ak.AkOverlay;
import org.lumen.projector.geometry.GeometryOwner;
import org.lumen.projector.hal.Play6Gmpf2;
import org.lumen.projector.hal.Play6Gmpf;
import org.lumen.projector.hal.Play6MusicPlayerCallback;
import org.lumen.projector.hal.Play6PowerCallback;

import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Public entry point to the vendor HAL of the XGIMI Play 6 for the module packages
 *. The Play 6 counterpart of LumenProjector Hal + HalController, typed
 * on the Play 6 clients: hal/Play6Gmpf (IGmpf) and hal/Play6Gmpf2 (IGmpf2, Play 6 codes, identity
 * guard). The stock boot handshake (org.lumen.play6.BootHandshake) has its own Play6Gmpf instance and
 * thread and is not part of this class; the handshake is never re-sent from here (OQ 18).
 *
 * Closed until Play6Modules opens the start gate (boot completed, boot animation gone, user unlocked, the
 * handshake thread "lumen-boot" ended, 2 s more), and on every device that is not a Play 6
 * (Device.isPlay6). While closed every call is refused and dropped ("refused (gate closed)" in the log)
 * and a user action shows R.string.toast_not_ready: a Focus key, a Home tile or a Source key during
 * the boot animation sends nothing.
 *
 * Threads (plan 2.2):
 *  - "p6-hal": {@link #run}, {@link #query} and the connection; FIFO, short calls, never the main
 *    thread (the clients refuse the main thread too);
 *  - "p6-long": {@link #runLong}, one short-lived thread per call and one at a time, for the calls that
 *    take seconds inside the HAL (326 autoKst through {@link #requestKeystone}, 404 getAllFeatureList).
 *    The vendor holds a global mutex, so a long call still delays other HAL calls inside the HAL, but the
 *    p6-hal queue keeps moving and the panels show cached values meanwhile;
 *  - "p6-motor": the manual focus motor (MotorController), created on first use.
 *
 * Connection: getService + linkToDeath after the gate; then the IGmpf2 identity check (all or nothing:
 * {@link #hasGmpf2}), the focus listener (298 then 306, the client's one focus callback) and the vendor power
 * listener (235 then 242, one Play6PowerCallback; stock analysis 6.1 B3
 * a project decision reversed). After an IGmpf death: reconnect with backoff, identity, 298 / 306 and 235 / 242
 * again, then the connected listeners.
 *
 * Power events (Play6PowerCallback replies at once and posts here): MAIN thread, in arrival order, to
 * every PowerEventListener (battery/Battery logs one P6Battery line per event and reads). Nothing here
 * acts on them: they are only triggers for reads and cards, never a reason to turn anything off. Kill
 * switch {@value #POWER_LISTENER_SWITCH} (default 1; 0 = no 235 / 242 at the next connect, the battery
 * then falls back to its 30 s watchdog read).
 *
 * Focus events (the focus callback replies at once and posts here): MAIN thread, in arrival order. AK
 * events (105-118, 120) go to AkOverlay first (P1: logged with their timing, AkOverlay.isActive() is
 * false); every other event is logged once (tag P6Focus). Then every FocusEventListener, then the AF
 * busy window as on the Z9X: 4 / 8 / 333..335 busy, 5 done, 2 failed.
 */
public final class Hal {
    private static final String TAG = "LumenHal";
    private static final long RECONNECT_MIN_MS = 500;
    private static final long RECONNECT_MAX_MS = 10_000;
    private static final long REFUSED_NOTICE_GAP_MS = 2_000;
    private static final String POWER_TAG = "LumenPower";
    private static final String MUSIC_TAG = "LumenMusic";
    /**
     * Kill switch of the music-player listener (IGmpf 215 / 227, stock parity 2026-10-21: the ambient speaker's
     * device-closed event): anything but "0" registers (default 1).
     */
    public static final String MUSIC_LISTENER_SWITCH = "persist.lumen.p6.music_listener";
    /** Kill switch of the vendor power listener (235 / 242): "0" = off; read at every IGmpf connect. */
    public static final String POWER_LISTENER_SWITCH = "persist.lumen.p6.power_listener";

    private Hal() {}

    /** Work on the p6-hal (or p6-long) thread with both clients. */
    public interface Task {
        void run(Play6Gmpf gmpf, Play6Gmpf2 gmpf2) throws Exception;
    }

    /** A read on the p6-hal thread. */
    public interface Query<T> {
        T run(Play6Gmpf gmpf, Play6Gmpf2 gmpf2) throws Exception;
    }

    /** Main-thread result of {@link #query}; value null = failed / refused / not connected. */
    public interface Result<T> {
        void onResult(T value);
    }

    /** Focus / AK / eye events from the vendor, on the MAIN thread in arrival order. Must not block. */
    public interface FocusEventListener {
        void onFocusEvent(int type, String value);
    }

    /** Vendor music-player events (type 4 = the projector closed (status 1) / opened), on the MAIN thread. */
    public interface MusicPlayerEventListener {
        void onMusicPlayerEvent(int type, int keycode, int status);
    }

    /** Vendor power events (IPowerCallback.powerEvent), on the MAIN thread in arrival order. Must not block. */
    public interface PowerEventListener {
        void onPowerEvent(int type, String value);
    }

    /** Request results (as the Z9X Hal). */
    public static final int REQ_OK = 0, REQ_BUSY = 1, REQ_NOT_READY = 2, REQ_UNSUPPORTED = 3;

    private static final CopyOnWriteArrayList<PowerEventListener> POWER_LISTENERS = new CopyOnWriteArrayList<>();
    private static final CopyOnWriteArrayList<MusicPlayerEventListener> MUSIC_LISTENERS = new CopyOnWriteArrayList<>();
    private static final CopyOnWriteArrayList<Runnable> CONNECT_LISTENERS = new CopyOnWriteArrayList<>();
    private static final Play6Gmpf GMPF = new Play6Gmpf((type, value) -> Ui.main().post(() -> Play6Focus.event(type, value)));
    private static final Play6Gmpf2 GMPF2 = new Play6Gmpf2();
    private static final AtomicBoolean LONG_IN_FLIGHT = new AtomicBoolean();
    /** Kept here for as long as the process lives: the vendor holds only a binder reference. */
    private static final Play6PowerCallback POWER_CALLBACK = new Play6PowerCallback((type, value) -> Ui.main().post(() -> dispatchPowerEvent(type, value)));
    private static final Play6MusicPlayerCallback MUSIC_CALLBACK = new Play6MusicPlayerCallback((type, key, status) -> Ui.main().post(() -> dispatchMusicEvent(type, key, status)));
    /** The events of the vendor, in the order in which their calls are sent at every connection. */
    private static final Registration FOCUS = new Registration("LumenFocus", "298", GMPF::connectFocusManager, "306", GMPF::setFocusListener, null),
            POWER = new Registration(POWER_TAG, "235", () -> GMPF.connectPowerManager(POWER_CALLBACK), "242", () -> GMPF.setPowerListener(POWER_CALLBACK), POWER_LISTENER_SWITCH),
            MUSIC = new Registration(MUSIC_TAG, "215", () -> GMPF.connectMusicPlayer(MUSIC_CALLBACK), "227", () -> GMPF.setMusicPlayerListener(MUSIC_CALLBACK), MUSIC_LISTENER_SWITCH);
    private static final IHwBinder.DeathRecipient DEATH = cookie -> worker().post(() -> onDied(cookie));

    private static SafeHandler sHal;
    private static SafeHandler sMotor;
    private static volatile Context sApp;
    private static volatile boolean sGateOpen;
    private static volatile boolean sConnected;
    // p6-hal thread state
    private static long sGeneration;
    private static long sReconnectDelay = RECONNECT_MIN_MS;
    private static Runnable sFirstConnected;
    // main thread state
    private static long sLastRefusedNoticeAt = -100_000L;

    // ================================================================== start (Play6Modules)
    /** Play6Modules.processStart: the application context. No thread, no HAL. */
    static void init(Context app) {
        sApp = app.getApplicationContext();
        GeometryOwner.keystone(() -> isKeystoneRunning() || AkOverlay.isActive());
    }

    /** The p6-hal thread (also runs Play6Modules' start gate). */
    static synchronized SafeHandler worker() {
        if (sHal == null) sHal = SafeHandler.newThread("p6-hal");
        return sHal;
    }

    /** The p6-motor thread of the focus motor (Play6Motor), created on first use. */
    static synchronized SafeHandler motorWorker() {
        if (sMotor == null) sMotor = SafeHandler.newThread("p6-motor");
        return sMotor;
    }

    /**
     * Play6Modules, p6-hal, once: the start gate is open. Connects IGmpf (retrying with backoff), checks the
     * IGmpf2 identity, registers the focus listener and the power listener, then runs {@code firstConnected}
     * once (power/UiReady17) and the connected listeners.
     */
    static void openGate(Runnable firstConnected) {
        if (sGateOpen) return;
        sGateOpen = true;
        sFirstConnected = firstConnected;
        connectTick();
    }

    private static void connectTick() {
        if (!connectOnce()) {
            worker().postDelayed(Hal::connectTick, nextBackoff());
            return;
        }
        Runnable first = sFirstConnected;
        sFirstConnected = null;
        if (first != null) {
            try { first.run(); } catch (Throwable t) { Log.w(TAG, "first connect: " + t); }
        }
        fireConnected();
    }

    /**
     * p6-hal: getService + linkToDeath, then the IGmpf2 identity, the focus listener (298, 306) and the
     * power listener (235, 242).
     */
    private static boolean connectOnce() {
        long gen = ++sGeneration;
        if (!GMPF.connect(DEATH, gen)) {
            Log.w(TAG, "IGmpf not available (try " + gen + ")");
            return false;
        }
        sConnected = true;
        sReconnectDelay = RECONNECT_MIN_MS;
        Log.i(TAG, "connected (IGmpf, generation " + gen + ")");
        if (GMPF2.verifyIdentity()) Log.i(TAG, "IGmpf2 guard open");
        else Log.w(TAG, "IGmpf2 guard closed: every IGmpf2 feature stays unavailable");
        FOCUS.connected(gen);
        POWER.connected(gen);
        MUSIC.connected(gen);
        Context app = sApp;
        if (app != null) {
            try { Play6Motor.onConnected(app); } catch (Throwable t) { Log.w(TAG, "motor: " + t); }
        }
        return true;
    }

    private static long nextBackoff() {
        long d = sReconnectDelay;
        sReconnectDelay = Math.min(RECONNECT_MAX_MS, sReconnectDelay * 2);
        return d;
    }

    /** p6-hal: the vendor is still the one of the {@code gen}th connection. */
    static boolean connectedAs(long gen) { return sConnected && gen == sGeneration; }

    /** MAIN thread, in arrival order. */
    private static void dispatchMusicEvent(int type, int key, int status) {
        Log.i(MUSIC_TAG, "event type " + type + " keycode " + key + " status " + status);
        for (MusicPlayerEventListener l : MUSIC_LISTENERS) {
            try { l.onMusicPlayerEvent(type, key, status); } catch (Throwable e) { Log.w(MUSIC_TAG, "listener: " + e); }
        }
    }

    public static void addMusicPlayerEventListener(MusicPlayerEventListener l) { MUSIC_LISTENERS.addIfAbsent(l); }

    private static void fireConnected() {
        for (Runnable r : CONNECT_LISTENERS) {
            try { r.run(); } catch (Throwable t) { Log.w(TAG, "connected listener: " + t); }
        }
    }

    /** p6-hal: IGmpf died. Reconnect with backoff; the handshake is not re-sent (OQ 18). */
    private static void onDied(long cookie) {
        if (cookie != sGeneration) return;                     // a stale notice of an older binder
        Log.w(TAG, "IGmpf died");
        sConnected = false;
        FOCUS.lost();                                          // registered again after the reconnect
        POWER.lost();
        MUSIC.lost();
        GMPF.dropConnection();
        GMPF2.dropConnection();                                // same vendor process (gmpfHw)
        Play6Motor.onHalDied();                                // the stop stays owed for the reconnect
        sReconnectDelay = RECONNECT_MIN_MS;
        worker().postDelayed(Hal::reconnectTick, RECONNECT_MIN_MS);
    }

    private static void reconnectTick() {
        if (sConnected) return;
        if (!connectOnce()) {
            worker().postDelayed(Hal::reconnectTick, nextBackoff());
            return;
        }
        Log.i(TAG, "reconnected to IGmpf");
        fireConnected();
    }

    // ================================================================== state
    /** True once the start gate is open (Play6Modules). Any thread. */
    public static boolean isGateOpen() {
        return sGateOpen;
    }

    /** True while the gate is open and IGmpf is connected. Any thread. */
    public static boolean isReady() {
        return sGateOpen && sConnected;
    }

    /** IGmpf2-dependent features (all or nothing): the identity guard is open on a connected HAL. Any thread. */
    public static boolean hasGmpf2() {
        return isReady() && GMPF2.isIdentityOpen();
    }

    /** A long call (runLong: 326, 404) is queued or running. Any thread. */
    public static boolean isLongRunning() {
        return LONG_IN_FLIGHT.get();
    }

    /** An auto keystone (326, {@link #requestKeystone}) is queued or running. Any thread. */
    public static boolean isKeystoneRunning() {
        return Play6Focus.keystoneRuns();
    }

    static boolean isConnected() { return sConnected; }

    /** The application, null before {@link #init}. */
    static Context app() { return sApp; }

    /** The IGmpf client of this facade, for Play6Focus and for Play6Motor (it runs on its own thread p6-motor). */
    static Play6Gmpf client() {
        return GMPF;
    }

    /** An autofocus is running (vendor focus events). Any thread. */
    public static boolean isAfBusy() {
        return Play6Focus.isBusy();
    }

    /** /proc/sys/kernel/random/boot_id of this boot, or null when unreadable. Any thread. */
    public static String bootId() {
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

    /**
     * True while the vendor sends us its power events: IGmpf is connected and 235 and 242 both returned
     * normally on this connection. Any thread.
     */
    public static boolean isPowerListenerRegistered() {
        return isReady() && POWER.done();
    }

    /** One line for Projector settings > Diagnostics. Any thread. */
    public static String describePowerListener() {
        if (isPowerListenerRegistered()) return "registered (235, 242), " + POWER_LISTENER_SWITCH + "=1";
        String why = POWER.missing();
        return "not registered: " + (why != null ? why : isReady() ? "unknown" : "IGmpf not connected");
    }

    /** {@code r} runs on p6-hal after every successful IGmpf (re)connect. Cheap only. */
    public static void addConnectedListener(Runnable r) { CONNECT_LISTENERS.addIfAbsent(r); }

    public static void addPowerEventListener(PowerEventListener l) { POWER_LISTENERS.addIfAbsent(l); }

    public static void addFocusEventListener(FocusEventListener l) { Play6Focus.LISTENERS.addIfAbsent(l); }

    public static void removeFocusEventListener(FocusEventListener l) { Play6Focus.LISTENERS.remove(l); }

    // ================================================================== work
    /** Runs {@code t} on p6-hal. False when refused (gate closed, not a Play 6) or not queued. */
    public static boolean run(Task t) {
        if (!admit("run")) return false;
        return worker().post(() -> exec(t, "run"));
    }

    /** Runs {@code t} on p6-hal after {@code delayMs}. False when refused or not queued. */
    public static boolean runDelayed(Task t, long delayMs) {
        return runDelayed(t, delayMs, null);
    }

    /** Like runDelayed, {@code ifSkipped} runs on p6-hal when the task was dropped (IGmpf not connected then). */
    public static boolean runDelayed(Task t, long delayMs, Runnable ifSkipped) {
        if (!admit("runDelayed")) return false;
        return worker().postDelayed(() -> {
            if (!exec(t, "runDelayed") && ifSkipped != null) {
                try { ifSkipped.run(); } catch (Throwable e) { Log.w(TAG, "ifSkipped: " + e); }
            }
        }, delayMs);
    }

    /** Reads on p6-hal; {@code r} gets the value (or null) on the main thread. */
    public static <T> void query(Query<T> q, Result<T> r) {
        if (!admit("query")) {
            Ui.main().post(() -> deliver(r, null));
            return;
        }
        boolean queued = worker().post(() -> {
            T v = null;
            if (sConnected) {
                try {
                    v = q.run(GMPF, GMPF2);
                } catch (Throwable e) {
                    Log.w(TAG, "query: " + e);
                }
            }
            final T out = v;
            Ui.main().post(() -> deliver(r, out));
        });
        if (!queued) Ui.main().post(() -> deliver(r, null));
    }

    /**
     * Runs {@code t} on its own short-lived "p6-long" thread (326 autoKst, 404 getAllFeatureList), one at
     * a time. False when refused, when another long call is still running, or when not connected.
     */
    public static boolean runLong(Task t) {
        return runLong(t, null);
    }

    /**
     * {@link #runLong(Task)}; {@code after} (may be null) runs on the p6-long thread when the call ended,
     * also when the task was skipped because IGmpf dropped meanwhile. Not called when this returns false.
     */
    static boolean runLong(Task t, Runnable after) {
        if (!admit("runLong")) return false;
        if (!sConnected) return false;
        if (!LONG_IN_FLIGHT.compareAndSet(false, true)) {
            Log.i(TAG, "runLong: a long call is still running");
            return false;
        }
        try {
            new Thread(() -> {
                try {
                    exec(t, "runLong");
                } finally {
                    LONG_IN_FLIGHT.set(false);
                    if (after != null) {
                        try { after.run(); } catch (Throwable e) { Log.w(TAG, "runLong after: " + e); }
                    }
                }
            }, "p6-long").start();
            return true;
        } catch (Throwable e) {
            LONG_IN_FLIGHT.set(false);
            Log.w(TAG, "runLong: " + e);
            return false;
        }
    }

    private static <T> void deliver(Result<T> r, T v) {
        try { r.onResult(v); } catch (Throwable e) { Log.w(TAG, "query result: " + e); }
    }

    /** Returns false when the task was skipped because IGmpf is not connected. */
    private static boolean exec(Task t, String what) {
        if (!sConnected) {
            Log.i(TAG, what + ": IGmpf not connected, task skipped");
            return false;
        }
        try {
            t.run(GMPF, GMPF2);
        } catch (Throwable e) {
            Log.w(TAG, what + ": " + e);
        }
        return true;
    }

    /**
     * False (refused, dropped) on another device or while the start gate is closed; then logs and shows
     * toast_not_ready (at most every 2 s, so a burst of reads shows one notice). Any thread.
     */
    static boolean admit(String what) {
        if (!Device.isPlay6()) {
            Log.w(TAG, "refused (not a Play 6): " + what);
            return false;
        }
        if (sGateOpen) return true;
        Log.i(TAG, "refused (gate closed): " + what);
        Ui.main().post(() -> {
            long now = SystemClock.elapsedRealtime();
            Context app = sApp;
            if (app == null || now - sLastRefusedNoticeAt < REFUSED_NOTICE_GAP_MS) return;
            sLastRefusedNoticeAt = now;
            Ui.toast(app, R.string.toast_not_ready);
        });
        return false;
    }

    // ================================================================== user actions
    /** Remote-style autofocus: the Focus key, the Home tile, the panel ({@link Play6Focus#autofocus}). Main thread. Returns REQ_*. */
    public static int requestAutofocus(Context ctx) { return Play6Focus.autofocus(ctx); }

    /** The light level of the lamp (177 read, 176 write) for a page that dims it (power/LampLevel), on p6-hal. */
    public static org.lumen.projector.power.LampLevel lampLevel(Play6Gmpf g) {
        return new org.lumen.projector.power.LampLevel() {
            @Override public int get() throws android.os.RemoteException { return g.getLampLevel(); }

            @Override public void set(int level) throws android.os.RemoteException { g.setLampLevel(level); }
        };
    }

    /** The keystone reset to the full frame (207(0), 130), on p6-hal; returns what 130 reads. */
    public static int keystoneReset(Play6Gmpf g) throws android.os.RemoteException {
        return g.resetKeystone();
    }

    /** The setup bridge's kst_auto / kst_fit: this family has no fit to screen. */
    public static int requestKeystone(Context ctx, boolean fit) {
        return fit ? REQ_UNSUPPORTED : requestKeystone(ctx);
    }

    /** The setup bridge's ready: the start gate of this family waits for its boot handshake (isReady covers it). */
    public static boolean isHandshakeDone() {
        return true;
    }

    /** The setup bridge toggle of the real-time keystone (585 set / 586 read). */
    public static final String T_MOVE_AK = "MOVE_AK";

    /** setup bridge toggles_get: every toggle of this family by name on p6-hal; null when the read failed. */
    public static void readToggles(Context ctx, java.util.function.Consumer<java.util.Map<String, Boolean>> cb) {
        query((g, g2) -> g.getMoveAk(), v -> cb.accept(v == null ? null : java.util.Collections.singletonMap(T_MOVE_AK, v)));
    }

    /** setup bridge toggle_set: false for a toggle this family does not have. */
    public static boolean setToggle(Context ctx, String name, boolean on,
                                    java.util.function.Consumer<java.util.Map<String, Boolean>> cb) {
        if (!T_MOVE_AK.equals(name)) return false;
        query((g, g2) -> {
            boolean r = g.setMoveAk(on);                   // 585
            Log.i("LumenBridge", "585 real-time keystone " + on + " -> " + r);
            return g.getMoveAk();                          // 586
        }, v -> cb.accept(v == null ? null : java.util.Collections.singletonMap(T_MOVE_AK, v)));
        return true;
    }

    /** "Auto keystone now" ({@link Play6Focus#keystone}). User action only, main thread. Returns REQ_*. */
    public static int requestKeystone(Context ctx) { return Play6Focus.keystone(ctx); }

    /** Stops a manual focus move (screen off, power key): posts to p6-motor, sends 2 only if moving. Any thread. */
    public static void stopMotor() {
        Play6Motor.stop();
    }

    /** Opens the manual focus overlay (MotorController sends 300 with 17 / 1 / 0 / 2 only). Main thread. */
    public static void openManualFocus(Context ctx) {
        ManualFocusWindow.open(ctx);
    }

    /** Smart autofocus: one switch for two calls ({@link Play6Focus#setSmartAutofocus}). p6-hal only (inside a Task). */
    public static void setSmartAutofocus(Play6Gmpf g, Play6Gmpf2 g2, boolean on) throws Exception { Play6Focus.setSmartAutofocus(g, g2, on); }

    // ================================================================== power events
    /** MAIN thread, in arrival order: every PowerEventListener (they log and read; nothing here acts). */
    private static void dispatchPowerEvent(int type, String value) {
        for (PowerEventListener l : POWER_LISTENERS) {
            try { l.onPowerEvent(type, value); } catch (Throwable t) { Log.w(POWER_TAG, "power listener: " + t); }
        }
    }
}
