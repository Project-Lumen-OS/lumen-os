// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemProperties;
import android.util.Log;

import org.lumen.projector.ak.AkOverlay;
import org.lumen.projector.geometry.GeometryOwner;
import org.lumen.projector.geometry.HeldMotor;
import org.lumen.projector.hal.Gmpf2Client;
import org.lumen.projector.hal.GmpfClient;
import org.lumen.projector.hal.ManualFocus;
import org.lumen.projector.panel.GmpfCorners;
import org.lumen.projector.power.MotionHold;

import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.EnumMap;
import java.util.Map;

/**
 * Owner of the vendor's gmpf HAL in the app, one per process, for both families of XGIMI (HIDL: the Z9X and the RS 20 line,
 * AIDL: the Z9X HB): the connection, its death and its reconnect, and the switches. Autofocus and keystone are {@link GmpfFocus}'s. What
 * a family's vendor expects at power-on is its {@link Handshake}; what its stock lacks, the family answers (Family.setupHas).
 *
 * Threads: "lumen-hal" (handshake, reconnect, getters/setters, callback-driven work, Hal.run/query
 * of the modules), "lumen-motor" (MotorController: manualFocus + watchdog), "lumen-kst" (blocking
 * autoKst/newAutoKst, GmpfFocus), "lumen-ak" (the acks of the AK overlay only, Hal.runAk).
 * Nothing here runs a HAL call on the main thread (the clients also refuse it).
 *
 * Focus events: the binder callback only posts the event to the MAIN thread (GmpfFocus.event): AK events 105-118 and 120 go to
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

    private static final long RECONNECT_MIN_MS = 500;
    private static final long RECONNECT_MAX_MS = 10_000;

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
    private final GmpfFocus focus = new GmpfFocus(this);
    private final SafeHandler ak = SafeHandler.newThread("lumen-ak");
    private final GmpfClient client;
    private final Gmpf2Client client2 = new Gmpf2Client();
    private final SharedPreferences state;
    private final MotorController motor;
    private final Handshake handshake;
    /** What the handshake told the vendor of the boot, sent again to a vendor that lost it. */
    final BootStates bootStates = new BootStates();

    // hal-thread state
    private boolean started;
    /** The handshake has connected once: from now on a death is followed by a reconnect. */
    private boolean linked;
    private boolean reconnecting;
    private long reconnectDelay = RECONNECT_MIN_MS;
    private long generation;
    private boolean bootOver, refusalTold;

    private volatile boolean connected;

    private final Runnable tick = this::tick;
    private final Runnable reconnectTick = this::reconnectTick;

    private HalController(Context app) {
        this.app = app;
        // a direct boot aware family starts its handshake before the user unlocks
        Context store = Family.DIRECT_BOOT ? app.createDeviceProtectedStorageContext() : app;
        this.state = store.getSharedPreferences("hal_state", Context.MODE_PRIVATE);
        // binder thread: only post
        this.client = new GmpfClient((type, value) -> Ui.main().post(() -> focus.event(type, value)));
        MotorController.takeOver(app, state);
        this.motor = new MotorController(app, SafeHandler.newThread("lumen-motor"), HeldMotor.Written.BEFORE_THE_START, true,
                new MotorController.Vendor() {
                    @Override public boolean ready() { return client.isConnected(); }

                    @Override public boolean keystoneRuns() { return focus.isKeystoneInFlight(); }

                    @Override public void send(ManualFocus value) throws Exception { client.manualFocus(value); }
                });
        GeometryOwner.keystone(() -> focus.isKeystoneInFlight() || AkOverlay.isActive());
        this.handshake = Family.handshake(this);
        AfCardOverlay.install(new ControllerAfCardHost(this));   // the one autofocus card answers through this controller
    }

    MotorController motor() { return motor; }

    Context appContext() { return app; }

    /** Autofocus and keystone: whether one runs, and what may start. */
    GmpfFocus focus() { return focus; }

    GmpfClient client() { return client; }

    Gmpf2Client client2() { return client2; }

    SafeHandler halHandler() { return hal; }

    SafeHandler akHandler() { return ak; }

    boolean isConnected() { return connected; }

    /** True once the boot handshake (incl. goToBootCompleted(1)) is complete. Any thread. */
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
        hal.post(() -> {
            bootOver = true;
            tellRefusal();
        });
    }

    /** Handshake: the vendor is one that this Lumen OS does not know ({@link GmpfClient#refused}). */
    void vendorRefused() { tellRefusal(); }

    /** The user reads it once in a boot, when there is a screen to read it on. */
    private void tellRefusal() {
        if (!bootOver || refusalTold || !client.refused()) return;
        refusalTold = true;
        Ui.main().post(() -> UnknownFirmware.show(app));
    }

    /** What a press hears that cannot reach the vendor: that it is not there yet, or that Lumen OS does not know it. Any thread. */
    void sayNotReady() {
        if (client.refused()) Ui.main().post(() -> UnknownFirmware.show(app));
        else Ui.toast(app, R.string.toast_not_ready);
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
     * direct boot split the HAL connects before the modules are installed (DreamLamp, TimerLamp, GmpfCorners,
     * GmpfZoom, EarcLink...): their hooks would wait for the next reconnect, and their recovery is for this case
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

    /** Result of a user request (the SetupBridge reports it; the other callers ignore it). */
    static final int REQ_OK = 0, REQ_BUSY = 1, REQ_NOT_READY = 2, REQ_UNSUPPORTED = 3;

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
                sayNotReady();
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
                case MOVE_AK: return GmpfCorners.pausedForAngles(app) || client.getMoveAk();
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
                MotionHold.userSetFocus();
                client.setMoveAf(on);
                break;
            case MOVE_AK:                                       // on every mount, the ceiling too, as stock
                MotionHold.userSetKeystone();
                GmpfCorners.resumeAfterAngles(app, client);
                client.setMoveAk(on);
                break;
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
            sb.append(focus.log);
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
