// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.hdmi;

import android.content.Context;
import android.content.SharedPreferences;
import android.hardware.hdmi.HdmiControlManager;
import android.hardware.hdmi.HdmiDeviceInfo;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;

import java.util.List;

/**
 * Lumen OS 1.0.11: the HDMI cable replug, made by the projector, the same on every model (one per-model
 * {@link RelinkHost}: its HAL thread, its codes, its stock EDID values). On 2026-11-14 the maintainer's PS5 woke after the
 * Z9X rebooted and never got a picture (the vendor's getSignalStatus said no picture, getHdmiInfo failed with
 * fail[3], CEC worked: power on, Active Source, remote keys) until the cable was pulled out and put back. Stock has no
 * call that pulses HPD on its own (HdmiLink): its HDMI player only switches the source, which Lumen does too
 * (HdmiSource). The vendor pulls HPD low when it writes another EDID, so this class writes the other stock EDID
 * version and, {@value HdmiLink#FLIP_HOLD_MS} ms later, the user's version again: the source sees two HPD pulses,
 * reads the EDID again and authenticates again, as after a replug.
 *
 * <p>While tvinput shows an HDMI port and the picture is not known to be stable, getSignalStatus (Z9X IGmpf 592, HB and
 * X50 family TV 106) is read every {@value #TICK_MS} ms on the host's HAL thread. A stable read pauses the reads until
 * the vendor's signal event ({@link #onTvEvent}) reports another status, a new session or a wake, as the stock HDMI
 * player does ({@link HdmiLink#readDue}). One relink per session, at most {@value HdmiLink#MAX_PER_BOOT} per
 * boot, only when {@link HdmiLink#relinkNow}: no picture for {@value HdmiLink#NO_LOCK_MS} ms and a CEC device behind
 * the port reporting power on for as long (read every tick while there is no picture, so a console that just woke
 * gets its own 10 s and a source that is off or not there gets nothing), the screen on and out of the lamp-only
 * standby, tvinput still showing the port. The user's version is saved before the flip (commit) and written back
 * after every HAL connect and at the start of every HDMI session, so a crash or a HAL restart in between leaves no
 * foreign EDID; a relink while it is still owed writes it back first and never saves the flipped one (EdidFlip). Sessions come from tvinput's
 * HDMI_EVENT broadcast ({@link #onSessionEvent}, Z9X and HB) or from its polled port provider ({@link #onShownPort},
 * X50 family). Log tag: the host's.
 */
public final class HdmiRelink {
    static final long TICK_MS = 2_000;
    private static final String PREFS = "hdmi_relink";
    private static final String K_PENDING = "pending", K_USER = "user";

    private static volatile Context sApp;
    private static volatile RelinkHost sHost;
    private static Handler sMain, sWork;
    // main thread state
    private static int sPort;
    /** sPort for other threads */
    private static volatile int sShown;
    private static int sGen;
    private static long sNoPictureSince;
    private static long sSourceOnSince;
    private static int sSessionRelinks;
    private static int sBootRelinks;
    private static int sLastStatus = Integer.MIN_VALUE;
    /** The last status a read or a vendor signal event gave in this session; UNKNOWN = not known, read again. */
    private static int sKnown = HdmiLink.UNKNOWN;
    private static boolean sChecking;

    private HdmiRelink() {}

    /** App.onCreate (main thread): the model's host, and the connect hook that writes back a user EDID left flipped. */
    public static void install(Context ctx, RelinkHost host) {
        if (sApp != null || host == null) return;
        sHost = host;
        sMain = new Handler(Looper.getMainLooper());
        HandlerThread t = new HandlerThread("lumen-relink");
        t.start();
        sWork = new Handler(t.getLooper());
        sApp = ctx.getApplicationContext();
        host.onConnect(v -> restorePending(v, "HAL connect"));
        final Context app = sApp;
        work(() -> {                                            // a session opened before this process started
            final int[] ports = host.shownPorts(app);
            if (ports != null && ports.length > 0) sMain.post(() -> {
                if (sPort == 0) begin(ports[0]);
                SourceFollow.onSession(app, ports[0], true);
            });
        });
        Log.i(tag(), "armed: one EDID flip when a powered CEC source gives no picture for " + HdmiLink.NO_LOCK_MS / 1000
                + " s");
    }

    // ================================================================== events (main thread)

    /** game/HdmiEventReceiver: tvinput's session took (active) or released the HDMI hardware of {@code port}. */
    public static void onSessionEvent(int port, boolean active) {
        if (sApp == null) return;
        SourceFollow.onSession(sApp, port, active);             // the watched device turning off puts us to sleep
        if (active) {
            if (port == sPort) return;
            begin(port);
        } else if (port == sPort) {
            sGen++;
            sPort = 0;
            sShown = 0;
            sMain.removeCallbacks(TICK);
        }
    }

    /**
     * A vendor GmTvManager event (any thread, the host's TV event sink): a signal report other than stable makes the
     * next tick read again, a stable one pauses the reads. The clock of "no picture" follows both: until 2026-12-25 a stable
     * report left it running, and the next short pause of the source, such as the switch of the game mode, was "no picture for
     * 54 s" at once and got a relink in the middle of the vendor's own EDID change (RS30, PS5: a black screen).
     */
    public static void onTvEvent(int type, String msg) {
        final Handler main = sMain;
        if (sApp == null || main == null) return;
        final int s = HdmiLink.afterEvent(HdmiLink.UNKNOWN, type, msg);
        if (s == HdmiLink.UNKNOWN) return;
        main.post(() -> {
            if (sPort == 0 || s == sKnown) return;
            if (!HdmiLink.readDue(sKnown) && HdmiLink.readDue(s)) {
                Log.i(tag(), "HDMI " + sPort + " vendor signal status " + s + ": signal reads again");
            }
            sKnown = s;
            sNoPictureSince = HdmiLink.noPictureSince(sNoPictureSince, s, SystemClock.uptimeMillis());
            if (sNoPictureSince == 0) sSourceOnSince = 0;       // a stable report: no read follows that would stop the clocks
        });
    }

    /**
     * Hosts without the session broadcast (X50 family: tvinput's port provider, polled): the HDMI port on the video
     * window now, -1 for none. Main thread.
     */
    public static void onShownPort(int port) {
        if (sApp == null) return;
        if (port > 0) onSessionEvent(port, true);
        else if (sPort != 0) onSessionEvent(sPort, false);
    }

    /** The HDMI port of the session now, 0 for none (Lumen Core's hdmi_audio: which input reads its EDID). Any thread. */
    public static int shownPort() {
        return sShown;
    }

    /**
     * Lumen Core's hdmi_audio changed the files behind the inputs' EDID: {@code port}, the input on screen, reads its EDID
     * again by the relink's own flip and write back (two HPD pulses, the user's version kept, EdidFlip). Not counted as
     * a relink. False when no host, or {@code port} is not the session's port now. Any thread.
     */
    public static boolean reloadShown(int port, String why) {
        final RelinkHost host = sHost;
        if (host == null || port <= 0 || port != sShown) return false;
        Log.i(tag(), "HDMI " + port + " EDID read again: " + why);
        return host.run(v -> flip(v, port));
    }

    private static void begin(int port) {
        if (STORE.pending()) sHost.run(v -> restorePending(v, "HDMI " + port + " session"));   // owed since a failed write back
        sGen++;
        sPort = port;
        sShown = port;
        sNoPictureSince = 0;
        sSourceOnSince = 0;
        sSessionRelinks = 0;
        sLastStatus = Integer.MIN_VALUE;
        sKnown = HdmiLink.UNKNOWN;
        sChecking = false;
        restartTick(TICK_MS);
    }

    private static void restartTick(long delay) {
        sMain.removeCallbacks(TICK);
        if (sPort != 0) sMain.postDelayed(TICK, delay);
    }

    private static final Runnable TICK = () -> {
        try {
            tick();
        } catch (Throwable t) {
            Log.w(tag(), "tick: " + t);
        }
    };

    private static void tick() {
        final int port = sPort;
        final int gen = sGen;
        if (port == 0) return;
        sMain.postDelayed(TICK, TICK_MS);
        if (!awake()) {                                         // asleep or in the standby: the clocks start again
            sNoPictureSince = 0;
            sSourceOnSince = 0;
            sKnown = HdmiLink.UNKNOWN;
            return;
        }
        if (!HdmiLink.readDue(sKnown)) return;                  // a stable picture: no vendor read (stock)
        sHost.query(HdmiRelink::readStatus, st -> {
            if (gen != sGen || port != sPort) return;
            onStatus(port, gen, st == null ? HdmiLink.UNKNOWN : st);
        });
    }

    private static void onStatus(int port, int gen, int status) {
        long now = SystemClock.uptimeMillis();
        if (status != sLastStatus) {
            Log.i(tag(), "HDMI " + port + " signal status " + status + (HdmiLink.stable(status)
                    ? " (stable): signal reads paused until the vendor reports a change" : ""));
            sLastStatus = status;
        }
        sKnown = status;
        sNoPictureSince = HdmiLink.noPictureSince(sNoPictureSince, status, now);
        if (sNoPictureSince == 0) {
            sSourceOnSince = 0;
            return;
        }
        if (sChecking || sSessionRelinks > 0 || sBootRelinks >= HdmiLink.MAX_PER_BOOT) return;
        // while there is no picture: the CEC power of the source every tick (system_server, cheap)
        sChecking = true;
        final Context app = sApp;
        work(() -> {
            final boolean on = sourceOn(app, port);
            sMain.post(() -> onSource(app, port, gen, on));
        });
    }

    private static void onSource(Context app, int port, int gen, boolean on) {
        sChecking = false;
        if (gen != sGen || port != sPort || sNoPictureSince == 0) return;
        long now = SystemClock.uptimeMillis();
        sSourceOnSince = HdmiLink.since(sSourceOnSince, on, now);
        final long noPictureMs = now - sNoPictureSince;
        final long onMs = sSourceOnSince == 0 ? -1 : now - sSourceOnSince;
        if (!HdmiLink.relinkNow(noPictureMs, onMs, awake(), true, sSessionRelinks, sBootRelinks)) return;
        // the tvinput provider only when everything else says relink
        sChecking = true;
        work(() -> {
            final boolean streaming = contains(sHost.shownPorts(app), port);
            sMain.post(() -> {
                sChecking = false;
                if (gen != sGen || port != sPort || sNoPictureSince == 0) return;
                if (!HdmiLink.relinkNow(noPictureMs, onMs, awake(), streaming, sSessionRelinks, sBootRelinks)) {
                    Log.i(tag(), "HDMI " + port + " no picture for " + noPictureMs / 1000 + " s, no relink (tvinput shows it "
                            + streaming + ")");
                    return;
                }
                sSessionRelinks++;
                sBootRelinks++;
                Log.i(tag(), "HDMI " + port + " no picture for " + noPictureMs / 1000 + " s, CEC source on for " + onMs / 1000
                        + " s: relink " + sBootRelinks + "/" + HdmiLink.MAX_PER_BOOT);
                sHost.run(v -> flip(v, port));
            });
        });
    }

    // ================================================================== HAL (the host's HAL thread)

    private static Integer readStatus(RelinkHost.Vendor v) {
        try {
            return v.signalStatus();
        } catch (Throwable t) {
            Log.d(tag(), "signal status: " + t);
            return null;
        }
    }

    /** HAL thread: an owed write back first, then the user's version saved and the other one written (EdidFlip). */
    private static void flip(RelinkHost.Vendor g, int port) {
        if (EdidFlip.flip(g, STORE, LOG, SystemClock::sleep, sHost.edidFirst(), sHost.edidSecond(), port) < 0) return;
        // always write the user's version back (also after a failed write: it may have reached the vendor)
        boolean queued = sHost.runDelayed(v -> restorePending(v, "relink"), HdmiLink.FLIP_HOLD_MS,
                () -> Log.w(tag(), "HAL not connected: the user's EDID goes back at the next HDMI session or connect"));
        if (!queued) Log.w(tag(), "restore not queued: the user's EDID goes back at the next HDMI session or connect");
    }

    /** HAL thread: the saved user version back (read back), then the mark is cleared (EdidFlip.restore). */
    private static void restorePending(RelinkHost.Vendor g, String why) {
        if (prefs() == null) return;
        EdidFlip.restore(g, STORE, LOG, SystemClock::sleep, why);
    }

    /** The saved user version in the app's preferences (commit: it must outlive a crash in the hold). */
    private static final EdidFlip.Store STORE = new EdidFlip.Store() {
        @Override public boolean pending() {
            SharedPreferences p = prefs();
            return p != null && p.getBoolean(K_PENDING, false);
        }

        @Override public int user() {
            SharedPreferences p = prefs();
            return p == null ? -1 : p.getInt(K_USER, -1);
        }

        @Override public boolean save(int user) {
            SharedPreferences p = prefs();
            return p != null && p.edit().putBoolean(K_PENDING, true).putInt(K_USER, user).commit();
        }

        @Override public void clear() {
            SharedPreferences p = prefs();
            if (p != null) p.edit().putBoolean(K_PENDING, false).commit();
        }
    };

    private static final EdidFlip.Log LOG = new EdidFlip.Log() {
        @Override public void info(String line) { Log.i(tag(), line); }

        @Override public void warn(String line) { Log.w(tag(), line); }
    };

    // ================================================================== helpers

    static String tag() {
        RelinkHost h = sHost;
        return h == null ? "LumenRelink" : h.tag();
    }

    private static void work(Runnable r) {
        sWork.post(() -> {
            try {
                r.run();
            } catch (Throwable t) {
                Log.w(tag(), "worker: " + t);
            }
        });
    }

    private static SharedPreferences prefs() {
        Context app = sApp;
        return app == null ? null : app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** The screen is on and the lamp-only standby is not running. */
    /** The family flag of the {@code <Inactive Source>} rule (RelinkHost, off on every family). */
    static boolean inactiveSourceSleep() {
        RelinkHost h = sHost;
        return h != null && h.inactiveSourceSleep();
    }

    static boolean awake() {
        try {
            PowerManager pm = sApp.getSystemService(PowerManager.class);
            if (pm != null && !pm.isInteractive()) return false;
        } catch (Throwable ignored) {
        }
        return !sHost.standby();
    }

    /** Worker thread: a CEC device behind {@code port} (not us) reports power on or turning on. */
    private static boolean sourceOn(Context app, int port) {
        try {
            HdmiControlManager m = app.getSystemService(HdmiControlManager.class);
            List<HdmiDeviceInfo> list = m == null ? null : m.getConnectedDevices();
            if (list == null) return false;
            for (HdmiDeviceInfo d : list) {
                if (d == null || !d.isCecDevice() || d.getPortId() != port || d.getLogicalAddress() == 0) continue;
                int s = d.getDevicePowerStatus();
                if (s == HdmiControlManager.POWER_STATUS_ON || s == HdmiControlManager.POWER_STATUS_TRANSIENT_TO_ON) {
                    return true;
                }
            }
        } catch (Throwable t) {
            Log.w(tag(), "CEC devices: " + t);
        }
        return false;
    }

    private static boolean contains(int[] a, int v) {
        if (a == null) return false;
        for (int x : a) if (x == v) return true;
        return false;
    }
}
