// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.eyeguard;

import android.content.Context;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.os.SystemProperties;
import android.util.Log;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The runtime side: reads the drawer state every {@link #POLL_MS} (three system properties, a shared-memory read) on
 * its own thread "lumen-eye-watch", from the start of the process (a persistent system app starts during boot) and again
 * at BOOT_COMPLETED; hands the decisions of {@link Guard} to the HAL thread "lumen-eye-hal" ({@link Enforce#run} with
 * {@link Gmpf}, one call at a time: a call may block in the vendor's native-UI path) and its notices to the main
 * thread ({@link Notice}). init does not tell apps about property changes, so polling is what notices
 * init.svc.nativeui=stopped / sys.lumen.nui=down within a second. Started only on the X50 (App, BootReceiver).
 * It also runs the stock boot handshake ({@link Handshake}, thread "lumen-boot") and judges from its result whether the
 * vendor's human detection is armed ({@link Armed}: handshake, the model's detector service (hd_server2 on the X50, none
 * on the RS30) and the user's eye-protection
 * switch, read with 62 on thread "lumen-switch", {@link StockSwitch}; persist.sys.humandetect.enable is no input, a
 * change of it only wakes that reader); not armed = the blank episode of {@link Guard}: this app's own cover
 * ({@link Cover}), which ends ({@link Enforce#restore}) once detection is armed again with the drawer running (after
 * the switch is turned on: hd_server2 started by the vendor and steady for Detector.STABLE_MS), or once the user
 * switched protection off (stock: no detection and the picture stays on). No vendor setting is written here
 * (gsi-stock analysis).
 */
final class Watch {
    private static final String TAG = "LumenEye";
    static final long POLL_MS = 1000L;

    private static Watch sWatch;

    private final Context app;
    private final Handler h;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService hal = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "lumen-eye-hal");
        t.setDaemon(true);
        return t;
    });
    private final Gmpf gmpf = new Gmpf();
    private final Guard guard = new Guard();
    /** the Lumen eye card of the fifo stub models (every RS30) */
    private final PersonCard personCard = new PersonCard();
    private final Handshake.Status boot = new Handshake.Status();
    /** the model's detector service (GmpfModel.detector), none on the RS30 where detection runs inside xgimi_middle */
    private final Detector.Track detector = new Detector.Track(Detector.serviceOf(App.model()));
    private final StockSwitch.Status sw = new StockSwitch.Status();
    /** the latest off to on change of the switch: the vendor starts its detector from then (Armed.withDetector) */
    private final StockSwitch.Edge swEdge = new StockSwitch.Edge();
    /** the switch reader waits on this between reads; {@link #switchNow} wakes it */
    private final Object swLock = new Object();
    private long swFastUntil = -1;
    private boolean swPoked;
    /** persist.sys.humandetect.enable at the last tick (null before the first): a change only means "read 62 now" */
    private String lastProp;
    private final Cover cover;
    /** the HAL side of Enforce: the mode getter (Gmpf) and the cover, nothing else */
    private final Enforce.Hal screen = new Enforce.Hal() {
        @Override public int mode() throws Exception { return gmpf.mode(); }

        @Override public boolean pictureShown() { return !cover.shown(); }

        @Override public boolean coverPicture() { return cover.show(); }

        @Override public boolean uncoverPicture() { return cover.hide(); }
    };
    private NuiState last;
    private Armed lastArmed;
    /** the armed state is logged on a change and at most every 60 s otherwise (not every tick) */
    private final LogPace logPace = new LogPace();

    private final Runnable poll = new Runnable() {
        @Override public void run() {
            tick(null);
            h.postDelayed(this, POLL_MS);
        }
    };

    private Watch(Context app) {
        this.app = app;
        this.cover = new Cover(app);
        HandlerThread t = new HandlerThread("lumen-eye-watch");
        t.start();
        h = new Handler(t.getLooper());
    }

    /** Idempotent. Callers check Device.fit first (Fit.OWN). */
    static synchronized void start(Context ctx) {
        if (sWatch != null) return;
        sWatch = new Watch(ctx.getApplicationContext());
        sWatch.startHandshake();
        sWatch.startSwitchReader();
        sWatch.h.post(sWatch.poll);
        Log.i(TAG, "watching the eye-protection drawer (sys.lumen.nui, init.svc.nativeui) every " + POLL_MS + " ms, detector "
                + (sWatch.detector.inVendor() ? "inside xgimi_middle" : sWatch.detector.service));
    }

    private void startHandshake() {
        final Handshake hs = new Handshake(new BootEnv(app, gmpf), boot);
        Thread t = new Thread(() -> {
            try {
                if (!hs.run()) return;
                while (true) {
                    SystemClock.sleep(Handshake.RECHECK_MS);
                    hs.recheck();
                }
            } catch (Throwable e) {
                Log.e(TAG, "handshake", e);
                boot.gaveUp = true;
            }
        }, "lumen-boot");
        t.setDaemon(true);
        t.start();
    }

    /**
     * 62 getHumanDetectOnOff once the gmpf service answers, then every StockSwitch.nextDelay: Handshake.RECHECK_MS, or
     * StockSwitch.FAST_MS for a while after {@link #switchNow} (read only).
     */
    private void startSwitchReader() {
        final StockSwitch.Env env = new StockSwitch.Env() {
            @Override public void sleep(long ms) { SystemClock.sleep(ms); }

            @Override public void log(String msg) { Log.w(TAG, msg); }
        };
        Thread t = new Thread(() -> {
            long t0 = SystemClock.elapsedRealtime();
            while (!gmpf.connect() && SystemClock.elapsedRealtime() - t0 < Handshake.CONNECT_MAX_MS) {
                SystemClock.sleep(Handshake.CONNECT_POLL_MS);
            }
            int last = -2;
            while (true) {
                StockSwitch.read(gmpf::humanDetectOn, sw, env);
                if (sw.value != last) {
                    Log.i(TAG, "eye-protection switch (62 getHumanDetectOnOff): "
                            + (sw.value == 1 ? "on" : sw.value == 0 ? "OFF" : "unreadable"));
                    last = sw.value;
                }
                synchronized (swLock) {
                    if (!swPoked) {
                        try {
                            swLock.wait(StockSwitch.nextDelay(SystemClock.elapsedRealtime(), swFastUntil));
                        } catch (InterruptedException e) {
                            return;
                        }
                    }
                    swPoked = false;
                }
            }
        }, "lumen-switch");
        t.setDaemon(true);
        t.start();
    }

    /** Read 62 now and every StockSwitch.FAST_MS for StockSwitch.FAST_FOR_MS (the switch may just have changed). */
    private void switchNow(String why) {
        Log.i(TAG, "reading the eye-protection switch (62) now: " + why);
        synchronized (swLock) {
            swFastUntil = SystemClock.elapsedRealtime() + StockSwitch.FAST_FOR_MS;
            swPoked = true;
            swLock.notifyAll();
        }
    }

    /** One extra look now (BOOT_COMPLETED). */
    static synchronized void poke(String why) {
        final Watch w = sWatch;
        if (w != null) w.h.post(() -> w.tick(why));
    }

    private void tick(String why) {
        try {
            boolean booted = "1".equals(SystemProperties.get("sys.boot_completed", ""));
            NuiState s = NuiState.of(SystemProperties.get("sys.lumen.nui", ""),
                    SystemProperties.get("init.svc.nativeui", ""), SystemProperties.get("sys.lumen.nui_fifo", ""), booted);
            long now = SystemClock.elapsedRealtime();
            String vendorStart = SystemProperties.get("ro.boottime.xgimi_middle", "");
            if (!detector.inVendor()) {
                detector.observe(now, SystemProperties.get("init.svc." + detector.service, ""),
                        SystemProperties.get("init.svc_debug_pid." + detector.service, ""),
                        SystemProperties.get("ro.boottime." + detector.service, ""));
            }
            String prop = SystemProperties.get(StockSwitch.PROP, "");
            if (StockSwitch.propChanged(lastProp, prop)) switchNow(StockSwitch.PROP + " " + lastProp + " -> " + prop);
            lastProp = prop;
            int swNow = sw.value;
            swEdge.observe(swNow, now);
            Armed d = Armed.withSwitch(Armed.withDetector(Armed.of(now, vendorStart,
                    SystemProperties.get("init.svc_debug_pid.xgimi_middle", ""), boot), now, vendorStart, swEdge.onAt,
                    detector), prop, swNow, sw.unreadable, now, vendorStart);
            if (logPace.should(LogPace.key(d.kind, d.why), now)) {
                if (d.notArmed()) Log.w(TAG, "human detection NOT armed: " + d.why + ": the picture is covered");
                else if (d.off()) Log.i(TAG, d.why + ": nothing to guard, the picture stays on (stock)");
                else if (d.armed() && guard.blanked()) Log.i(TAG, "human detection " + d + " while the light is off: "
                        + "restored after " + Guard.RESTORE_AFTER + " checks with the drawer ok");
                else Log.i(TAG, "human detection " + d);
                lastArmed = d;
            }
            if (!s.equals(last) || why != null) {
                String msg = (why != null ? why + ": " : "") + "drawer " + s;
                if (s.unsafe()) Log.w(TAG, msg + ": no mask can be drawn, eye follow refused");
                else Log.i(TAG, msg);
                last = s;
            }
            apply(guard.tick(s, d, booted, now));
            if (guard.coverWanted()) cover.ensure();
            Boolean card = personCard.step(s, SystemProperties.get(PersonCard.PROP, ""), guard.blanked(), d != null && d.off());
            if (card != null) showCard(card);
        } catch (Throwable t) {
            Log.e(TAG, "tick", t);
        }
    }

    /** The Lumen eye card over the picture the vendor turned off (PersonCard), on the HAL thread as every cover change. */
    private void showCard(boolean on) {
        Log.i(TAG, on ? "the vendor turned the picture off (someone close to the lens): the Lumen eye card"
                : "the vendor gave the picture back: the eye card goes");
        main.post(() -> CoverActivity.say(on ? app.getString(R.string.eye_person) : null));
        hal.execute(() -> {
            if (on) cover.show();
            else cover.hide();
        });
    }

    private void apply(Guard.Step st) {
        if (st.check && st.restore) {
            final Boolean before = st.lightBefore;
            Log.i(TAG, "human detection armed and drawer ok for " + Guard.RESTORE_AFTER + " checks: removing the cover"
                    + " (picture before the blank: " + (before == null ? "not read" : before ? "shown" : "covered") + ")");
            hal.execute(() -> {
                final Enforce.Outcome o = Enforce.restore(screen);
                h.post(() -> {
                    switch (o.result) {
                        case SWITCHED: Log.w(TAG, "picture back after the blank: " + o.detail); break;
                        case ALREADY_SAFE: Log.i(TAG, "blank ended, nothing to remove: " + o.detail); break;
                        default: Log.e(TAG, "removing the cover failed, blanking again: " + o); break;
                    }
                    apply(guard.done(o, SystemClock.elapsedRealtime()));
                });
            });
        } else if (st.check) {
            hal.execute(() -> {
                final Enforce.Outcome o = Enforce.run(screen, st.blank);
                h.post(() -> {
                    switch (o.result) {
                        case SWITCHED: Log.w(TAG, "picture covered: " + o.detail); break;
                        case ALREADY_SAFE: Log.i(TAG, (st.blank ? "picture already covered: " : "full-screen mode chosen: ")
                                + o.detail); break;
                        case EYE_FOLLOW: Log.w(TAG, "eye follow without a mask, the picture will be covered: " + o.detail); break;
                        default: Log.e(TAG, (st.blank ? "cover failed: " : "mode read failed, covering: ") + o); break;
                    }
                    apply(guard.done(o, SystemClock.elapsedRealtime()));
                });
            });
        }
        if (st.dismiss) {
            Log.i(TAG, "blank over: the picture is back, a later NOT_ARMED blanks again");
            main.post(Notice::dismissBlanked);
        }
        if (st.notice != null) {
            final GuardNotice n = st.notice;
            final NuiState why = st.reason;
            final BlankCause cause = st.cause;
            main.post(() -> Notice.show(app, n, why, cause));
        }
    }
}
