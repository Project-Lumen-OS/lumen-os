// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.hdmi;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import org.lumen.hdmiports.CecBus;
import org.lumen.hdmiports.HdmiPorts;

/**
 * The HDMI cable replug, made by the projector, the same on every model (one per-model
 * {@link RelinkHost}: its HAL thread, its codes, its stock EDID values). A PS5 woke after the
 * projector rebooted and never got a picture (the vendor's getSignalStatus said no picture, getHdmiInfo failed with
 * fail[3], CEC worked: power on, Active Source, remote keys) until the cable was pulled out and put back. Stock has no
 * call that pulses HPD on its own (HdmiLink): its HDMI player only switches the source, which Lumen does too
 * (InputWindow). The vendor pulls HPD low when it writes another EDID, so this class writes the other stock EDID
 * version and, {@value HdmiLink#FLIP_HOLD_MS} ms later, the user's version again: the source sees two HPD pulses,
 * reads the EDID again and authenticates again, as after a replug.
 *
 * <p>While tvinput shows an HDMI port and the picture is not known to be stable, getSignalStatus
 * is read every {@value #TICK_MS} ms on the host's HAL thread. A stable read pauses the reads until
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
 *
 * <p>The same reads tell the HDMI app that nothing comes from the source ({@link #signal}): it shows its card "No signal" in place of a
 * black picture, as the stock player does. {@link #onNoSignal} hears the first of these words in a session,
 * and the first one after the cable came in or the EDID of the input changed.
 */
public final class HdmiRelink {
    private static final String TAG = "LumenRelink";
    static final long TICK_MS = 2_000;
    private static final String PREFS = "hdmi_relink";
    /** The version owed to a port: "owed_1". The two of older builds named no port. */
    private static final String K_OWED = "owed_", K_PENDING = "pending", K_USER = "user";
    /** So many times an input on screen is asked again to take back what is owed to it. */
    private static final int WRITE_BACKS = 5;

    private static volatile Context sApp;
    private static volatile RelinkHost sHost;
    private static Handler sMain, sWork;
    /** The word to the HDMI app has a thread of its own: the other one may wait for HDMI-CEC while the picture comes back. */
    private static Handler sTell;
    // main thread state
    private static int sPort;
    private static int sGen;
    private static long sNoPictureSince;
    private static long sSourceOnSince;
    private static long sNoSignalSince;
    /** The last word to the HDMI app in this session was not "no signal". */
    private static boolean sToldSignal;
    /** What {@link #onNoSignal} has not heard of yet is so since then (uptime): the input on screen, its cable, its EDID. 0 = it has heard of all. */
    private static long sNews;
    /** The EDID version at the last read while nothing came, null before the first one. */
    private static Integer sEdid;
    private static volatile Runnable sOnNoSignal = () -> { };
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
        HandlerThread tell = new HandlerThread("lumen-hdmi-signal");
        tell.start();
        sTell = new Handler(tell.getLooper());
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

    /**
     * {@code r} runs when the source of the input on screen has sent nothing for {@value HdmiLink#NO_SIGNAL_MS} ms (main thread, it must only post):
     * once in a session, and once more for a cable that came in and for another EDID version, each with as long for the source to answer.
     */
    public static void onNoSignal(Runnable r) { sOnNoSignal = r; }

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
     * next tick read again, a stable one pauses the reads. The clock of "no picture" follows both: if a stable
     * report left it running, the next short pause of the source, such as the switch of the game mode, would be "no picture for
     * 54 s" at once and get a relink in the middle of the vendor's own EDID change (a black screen).
     */
    public static void onTvEvent(int type, String msg) {
        final Handler main = sMain;
        if (sApp == null || main == null) return;
        if (type == TvEvents.HOT_PLUG) {
            final int port = InputWindow.get().portOf(TvEvents.cable(msg, true));
            if (port != InputWindow.NONE) main.post(() -> { if (port == sPort) sNews = SystemClock.uptimeMillis(); });
            return;
        }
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
            signal(s, false);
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
        sNoSignalSince = SystemClock.uptimeMillis();            // nothing has come from this input yet
        sToldSignal = false;
        sNews = sNoSignalSince;
        sEdid = null;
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
            signal(HdmiLink.UNKNOWN, true);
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
        if (sNoSignalSince == 0 || !HdmiLink.nothing(sKnown)) return;
        // whoever writes another version, the menu or a relink: the source has a new EDID to answer to
        sHost.query(RelinkHost.Vendor::edidVersion, v -> {
            if (gen != sGen || v == null) return;
            if (sEdid != null && !sEdid.equals(v)) sNews = SystemClock.uptimeMillis();
            sEdid = v;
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
        signal(status, true);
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

    /**
     * The HDMI app hears whether anything comes from the source. "No signal" may not cover a picture, so it is said only after a
     * {@code read} of the vendor, never after an event alone, and when nothing has come for {@value HdmiLink#NO_SIGNAL_MS} ms. The vendor's status is that
     * of the source on the window: while that is not this input (the vendor has refused the switch, or its service has just started again), it says
     * nothing about it, and the time begins anew. The HDMI app believes the word for a few seconds only: it is said again at every read. Every
     * other status takes it back at once.
     */
    private static void signal(int status, boolean read) {
        long now = SystemClock.uptimeMillis();
        final int port = sPort;
        sNoSignalSince = InputWindow.get().port() == port ? HdmiLink.noSignalSince(sNoSignalSince, status, now) : 0;
        final boolean none = HdmiLink.noSignal(sNoSignalSince, now);
        if (none ? !read : sToldSignal) return;
        sToldSignal = !none;
        final Context app = sApp;
        sTell.post(() -> HdmiPorts.tellSignal(app, port, none));
        if (!none || !HdmiLink.noSignal(sNews, now)) return;
        sNews = 0;
        Log.i(TAG, "HDMI " + port + " nothing from the source for " + (now - sNoSignalSince) / 1000 + " s");
        sOnNoSignal.run();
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
        return CecBus.devices(app).stream().anyMatch(d -> d.getPortId() == port && SourceOff.on(d.getDevicePowerStatus()));
    }

    private static boolean contains(int[] a, int v) {
        if (a == null) return false;
        for (int x : a) if (x == v) return true;
        return false;
    }
}
