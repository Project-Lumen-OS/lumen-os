// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.hdmi;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.hardware.hdmi.HdmiControlManager;
import android.hardware.hdmi.HdmiDeviceInfo;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import org.lumen.hdmiports.HdmiPorts;

import java.util.List;

/**
 * Lumen OS 1.0.11: the HDMI cable replug, made by the projector, the same on every model (one per-model
 * {@link RelinkHost}: its HAL thread, its codes, its stock EDID values). On 2026-11-14 the maintainer's PS5 woke after the
 * Z9X rebooted and never got a picture (the vendor's getSignalStatus said no picture, getHdmiInfo failed with
 * fail[3], CEC worked: power on, Active Source, remote keys) until the cable was pulled out and put back. Stock has no
 * call that pulses HPD on its own (HdmiLink): its HDMI player only switches the source, which Lumen does too
 * (InputWindow). The vendor pulls HPD low when it writes another EDID, so this class writes the other stock EDID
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
 * standby, tvinput still showing the port. The user's version is saved with its port before the flip (commit) and goes back
 * two seconds later. When the input is left before that, it goes back right before the vendor's switch, and before a restart
 * or a power off that Android announces. What is owed after all that (a crash, a pulled plug) goes back when this input is on
 * the window again (EdidFlip). The port on screen comes from {@link InputWindow}. A projector whose signal status or EDID
 * calls nobody has checked does not install this class.
 */
public final class HdmiRelink {
    private static final String TAG = "LumenRelink";
    static final long TICK_MS = 2_000;
    private static final String PREFS = "hdmi_relink";
    /** The version owed to a port: "owed_1". The two of the builds until 2026-12-25 named no port. */
    private static final String K_OWED = "owed_", K_PENDING = "pending", K_USER = "user";
    /** So many times an input on screen is asked again to take back what is owed to it. */
    private static final int WRITE_BACKS = 5;

    private static volatile Context sApp;
    private static volatile RelinkHost sHost;
    private static Handler sMain, sWork;
    // main thread state
    private static int sPort;
    private static int sGen;
    private static long sNoPictureSince;
    private static long sSourceOnSince;
    private static int sSessionRelinks;
    private static int sBootRelinks;
    private static int sLastStatus = Integer.MIN_VALUE;
    /** The last status a read or a vendor signal event gave in this session; UNKNOWN = not known, read again. */
    private static int sKnown = HdmiLink.UNKNOWN;
    private static boolean sChecking;
    private static int sWriteBacks;
    /** Until then (uptime) the other version of a flip has to stay. */
    private static volatile long sHeld;
    /** HAL thread: the vendor calls of the last flip, for a write back that cannot wait for a turn of its own. */
    private static RelinkHost.Vendor sFlipped;

    private HdmiRelink() {}

    /** App.onCreate (main thread): the model's host, and every moment at which an owed version can go back. */
    public static void install(Context ctx, RelinkHost host) {
        if (sApp != null || host == null) return;
        sHost = host;
        sMain = new Handler(Looper.getMainLooper());
        HandlerThread t = new HandlerThread("lumen-relink");
        t.start();
        sWork = new Handler(t.getLooper());
        sApp = ctx.getApplicationContext();
        host.onConnect(v -> EDID.restore(v, "HAL connect"));
        InputWindow.get().addListener(new InputWindow.Listener() {
            @Override public void onPort(int port) { sMain.post(() -> HdmiRelink.onPort(port)); }

            @Override public void beforeLeave(int port) {
                if (sFlipped != null) EDID.restore(sFlipped, "HDMI " + port + " leaves the screen");
            }
        });
        // a restart leads into the original system where Lumen OS runs beside it, and that one reads the same version
        sApp.registerReceiver(new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) { host.run(v -> EDID.restore(v, "Android goes down")); }
        }, new IntentFilter(Intent.ACTION_SHUTDOWN), Context.RECEIVER_NOT_EXPORTED);
        Log.i(TAG, "armed: one EDID flip when a powered CEC source gives no picture for " + HdmiLink.NO_LOCK_MS / 1000
                + " s");
    }

    // ================================================================== events (main thread)

    /** The HDMI port that the HDMI app shows, 0 for none. */
    private static void onPort(int port) {
        if (port == sPort) return;
        if (port != InputWindow.NONE) {
            begin(port);
            return;
        }
        sGen++;
        sPort = InputWindow.NONE;
        sMain.removeCallbacks(TICK);
    }

    /**
     * A vendor GmTvManager event (any thread, a sink of {@link TvEvents}): a signal report other than stable makes the
     * next tick read again, a stable one pauses the reads. The clock of "no picture" follows both: until 2026-12-25 a stable
     * report left it running, and the next short pause of the source, such as the switch of the game mode, was "no picture for
     * 54 s" at once and got a relink in the middle of the vendor's own EDID change (RS30, PS5: a black screen).
     */
    public static void onTvEvent(int type, String msg) {
        final Handler main = sMain;
        if (sApp == null || main == null) return;
        final int s = type == TvEvents.SIGNAL ? TvEvents.status(msg) : HdmiLink.UNKNOWN;
        if (s < 0) return;
        main.post(() -> {
            if (sPort == 0 || s == sKnown) return;
            if (!HdmiLink.readDue(sKnown) && HdmiLink.readDue(s)) {
                Log.i(TAG, "HDMI " + sPort + " vendor signal status " + s + ": signal reads again");
            }
            sKnown = s;
            sNoPictureSince = HdmiLink.noPictureSince(sNoPictureSince, s, SystemClock.uptimeMillis());
            if (sNoPictureSince == 0) sSourceOnSince = 0;       // a stable report: no read follows that would stop the clocks
        });
    }

    /**
     * Lumen Core's hdmi_audio changed the files behind the inputs' EDID: {@code port}, the input on screen, reads its EDID
     * again by the relink's own flip and write back (two HPD pulses, the user's version kept, EdidFlip). Not counted as
     * a relink. False when no host, or {@code port} is not the one on screen now. Any thread.
     */
    public static boolean reloadShown(int port, String why) {
        final RelinkHost host = sHost;
        if (host == null || port == InputWindow.NONE || port != InputWindow.get().session()) return false;
        Log.i(TAG, "HDMI " + port + " EDID read again: " + why);
        return host.run(v -> flip(v, port));
    }

    private static void begin(int port) {
        sHost.run(v -> EDID.restore(v, "HDMI " + port + " session"));
        sGen++;
        sPort = port;
        sNoPictureSince = 0;
        sSourceOnSince = 0;
        sSessionRelinks = 0;
        sLastStatus = Integer.MIN_VALUE;
        sKnown = HdmiLink.UNKNOWN;
        sChecking = false;
        sWriteBacks = 0;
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
            Log.w(TAG, "tick: " + t);
        }
    };

    private static void tick() {
        final int port = sPort;
        final int gen = sGen;
        if (port == 0) return;
        sMain.postDelayed(TICK, TICK_MS);
        if (!SleepSource.awake(sApp)) {                         // asleep or in the standby: the clocks start again
            sNoPictureSince = 0;
            sSourceOnSince = 0;
            sKnown = HdmiLink.UNKNOWN;
            return;
        }
        // still owed: the vendor did not take it, or its switch to this input came later than the news of it
        if (STORE.owed(port) != null && SystemClock.uptimeMillis() > sHeld && sWriteBacks++ < WRITE_BACKS) {
            sHost.run(v -> EDID.restore(v, "HDMI " + port + " on screen"));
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
            Log.i(TAG, "HDMI " + port + " signal status " + status + (HdmiLink.stable(status)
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
        if (!HdmiLink.relinkNow(noPictureMs, onMs, SleepSource.awake(sApp), true, sSessionRelinks, sBootRelinks)) return;
        // the tvinput provider only when everything else says relink
        sChecking = true;
        work(() -> {
            final boolean streaming = contains(HdmiPorts.shown(app), port);
            sMain.post(() -> {
                sChecking = false;
                if (gen != sGen || port != sPort || sNoPictureSince == 0) return;
                if (!HdmiLink.relinkNow(noPictureMs, onMs, SleepSource.awake(sApp), streaming, sSessionRelinks, sBootRelinks)) {
                    Log.i(TAG, "HDMI " + port + " no picture for " + noPictureMs / 1000 + " s, no relink (tvinput shows it "
                            + streaming + ")");
                    return;
                }
                sSessionRelinks++;
                sBootRelinks++;
                Log.i(TAG, "HDMI " + port + " no picture for " + noPictureMs / 1000 + " s, CEC source on for " + onMs / 1000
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
            Log.d(TAG, "signal status: " + t);
            return null;
        }
    }

    /** HAL thread: what is owed to this input first, then the user's version saved and the other one written (EdidFlip). */
    private static void flip(RelinkHost.Vendor g, int port) {
        if (!EDID.flip(g, sHost.edidFirst(), sHost.edidSecond(), port)) return;
        sFlipped = g;
        sHeld = SystemClock.uptimeMillis() + HdmiLink.FLIP_HOLD_MS + TICK_MS;
        // always write the user's version back (also after a failed write: it may have reached the vendor)
        boolean queued = sHost.runDelayed(v -> EDID.restore(v, "relink"), HdmiLink.FLIP_HOLD_MS,
                () -> Log.w(TAG, "HAL not connected: the user's EDID goes back when HDMI " + port + " is on screen again"));
        if (!queued) Log.w(TAG, "restore not queued: the user's EDID goes back when HDMI " + port + " is on screen again");
    }

    /** What is owed, in the app's preferences (commit: it must outlive a crash in the hold). */
    private static final EdidFlip.Store STORE = new EdidFlip.Store() {
        @Override public Integer owed(int port) {
            SharedPreferences p = prefs();
            if (p == null) return null;
            if (port == EdidFlip.UNNAMED) return p.getBoolean(K_PENDING, false) ? p.getInt(K_USER, -1) : null;
            return p.contains(K_OWED + port) ? p.getInt(K_OWED + port, -1) : null;
        }

        @Override public boolean owe(int port, int user) {
            SharedPreferences p = prefs();
            return p != null && p.edit().putInt(K_OWED + port, user).commit();
        }

        @Override public void paid(int port) {
            SharedPreferences p = prefs();
            if (p == null) return;
            if (port == EdidFlip.UNNAMED) p.edit().putBoolean(K_PENDING, false).commit();
            else p.edit().remove(K_OWED + port).commit();
        }
    };

    private static final EdidFlip.Log LOG = new EdidFlip.Log() {
        @Override public void info(String line) { Log.i(TAG, line); }

        @Override public void warn(String line) { Log.w(TAG, line); }
    };

    private static final EdidFlip EDID = new EdidFlip(InputWindow.get(), STORE, LOG, SystemClock::sleep);

    // ================================================================== helpers

    private static void work(Runnable r) {
        sWork.post(() -> {
            try {
                r.run();
            } catch (Throwable t) {
                Log.w(TAG, "worker: " + t);
            }
        });
    }

    private static SharedPreferences prefs() {
        Context app = sApp;
        return app == null ? null : app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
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
            Log.w(TAG, "CEC devices: " + t);
        }
        return false;
    }

    private static boolean contains(int[] a, int v) {
        if (a == null) return false;
        for (int x : a) if (x == v) return true;
        return false;
    }
}
