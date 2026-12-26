// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.audio;

import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioManager;
import android.media.AudioPlaybackConfiguration;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.PowerManager;
import android.os.SystemClock;
import android.os.SystemProperties;
import android.util.Log;

import org.lumen.hdmiports.HdmiPorts;
import org.lumen.projector.Hal;
import org.lumen.projector.Ui;
import org.lumen.projector.hal.AudioPath;
import org.lumen.projector.hal.GmpfClient;
import org.lumen.projector.hal.SoundEffect;

import java.util.List;

/**
 * v6.4 "AI sound", as stock: sound mode 3 (AUTO) + a per-app sub-mode, i.e. switching between the 4
 * real G0082 amp tables (1 Movie, 2 Music, 12 Sports, 4 Karaoke). It is not a self-adjusting EQ.
 *
 * Vendor mechanism (stock analysis, libxgimi disassembly + live GSI log):
 *  - 61 setSoundeffect(3): Msrv::setSoundEffectsMode reads property xgimi.pkg.effect.mod (0 = unset)
 *    and stores (pkgMod ? pkgMod : 1) as the pending AUTO sub-mode, saves 3 in its DB; on our GSI
 *    nothing set the property, so v6.3 AI was always Movie ("pkgMod:0", movie_5805.cfg written).
 *  - 63 setAutoSoundeffect(u8): Msrv_AudioManage_Control::setAutoSoundEffectsMode only stores the
 *    value at [this+0x178]; the "aud2_effect" thread (100 ms poll) applies a change with
 *    _setSoundEffectsMode(mode, 0) = one amp table write with ~60 ms amp mute. Same value = no write
 *    ("it'S no need to set effect"). It does not check mode 3: we read 62 == 3 right before.
 *  - the vendor itself re-resolves AUTO from the property (or 1) when the output returns to the
 *    speaker (SetOutputType), when the gaming sound mode ends, and after Resume (MUSIC/MOVIE).
 *  - stock XRMService did this on every top-app change from /system/media/auto_effect_pkg.json
 *    (Chinese apps only): property always, 63 only when 62 == 3, unmatched apps = no call.
 *
 * What an app wants to sound like is {@link AppSound}, who plays meanwhile {@link PlayingApps}; when it is asked for is decided here.
 *
 * Ours (org.lumen.projector persistent process, thread "lumen-aisound"; HAL calls on "lumen-hal"):
 *  - active only while 62 == 3 (cached from our reads / writes) and the screen is on;
 *  - foreground app: UsageStatsManager ACTIVITY_RESUMED events (PACKAGE_USAGE_STATS, granted),
 *    polled every 2 s; transient windows (System UI, our own activities, the assistant, the IME)
 *    are ignored;
 *  - category: curated package lists (stock analysis) first, then
 *    ApplicationInfo.category (AUDIO -> Music, VIDEO -> Movie); launcher, settings, HDMI input,
 *    games and unknown apps = KEEP (no call, the amp keeps the last sub-mode, as stock); renderers:
 *    AirPlay = its media session (skip actions = music, else video / mirroring = Movie), Chromecast
 *    (mediashell) = content type of its playing players (MUSIC / MOVIE, unknown = keep);
 *  - debounce: foreground stable >= 2 s, only a category different from the last request, at most one
 *    63 per 10 s (a later due request is re-evaluated with the latest foreground);
 *  - playback guard: a media player that was already playing before the foreground change (e.g.
 *    Spotify in the background while the user browses YouTube) and no new player of the foreground
 *    app = postpone until it stops or the foreground app starts playing (no table switch, and so no
 *    amp mute, under music that keeps playing);
 *  - send gates: 62 == 3 (read on the HAL thread), output path reporting active with path 0
 *    (speaker; also never before the first 59 confirmation of a boot, when the vendor thread could
 *    take the value as its baseline), no HDMI TIF session (gaming sound mode);
 *  - property xgimi.pkg.effect.mod is set to the same value first (best effort: default_prop, works
 *    because the device is SELinux permissive; read back and logged), so every vendor fallback
 *    resolves to the right table; 63 is the authoritative call;
 *  - the vendor's own AUTO restores (aud2_effect at boot, Resume after wake) re-resolve the
 *    sub-mode from getBootSounderModeStatus (Msrv vtbl+0x3ec, evidence_auto_sound.ann
 *    @0x15a05bc..0x15a05f0) and ignore the property (which is not persist.* and is empty after a
 *    reboot): they write [0x178] = 1 or 2 with its amp table, after the countdown
 *    m_s_u16InitEffetCountDown (x 100 ms; Init sets 0, Resume sets the u16 of this+0x93 =
 *    AudioInfo_t+0x0c from SystemInformation, ini value not resolved), so the delay is unknown.
 *    So the sub-mode is "unconfirmed" after install (boot / process start), SCREEN_ON, a HAL
 *    reconnect and a confirmed speaker report: while unconfirmed, the foreground category is
 *    requested even when it equals the last one; a successful 63 confirms it;
 *  - re-sends (idempotent: the vendor writes nothing for an unchanged value, so no amp mute) of the
 *    foreground category (or the last one when the foreground is KEEP): when VendorSoundWatch sees
 *    the vendor run its own _setSoundEffectsMode (a restore we did not cause; the sub-mode is then
 *    unconfirmed again), BOOT_COMPLETED +20 / +130 / +180 s, after a wake ONCE as stock restores once
 *    (WakeReapply: the watch's re-send when it runs, else the sub-mode is unconfirmed and one re-send
 *    follows 3 s after SCREEN_ON unless the foreground request already confirmed it), one re-send 3 s
 *    after a HAL reconnect, 600 ms after a confirmed 59 speaker report, and every 60 s while AI is on and the
 *    screen is on (repairs a restore that every other trigger missed);
 *  - nothing is requested (no HAL call) while the confirmed output path is not the speaker (BT,
 *    ARC, wired, USB): the speaker-path listener re-sends when it comes back;
 *  - AirPlay audio with the receiver screen off (LumenAirPlay MUSIC_SCREEN off: the foreground stays on
 *    the launcher or the previous app): when the foreground is KEEP or unknown and org.lumen.airplay
 *    has a playing media session, its category is used.
 */
public final class AiSoundEngine {
    private static final String TAG = "LumenAiSound";
    static final String PROP_PKG_MOD = "xgimi.pkg.effect.mod";
    private static final String PREFS = "lumen_aisound";
    private static final String KEY_LAST = "last_sub";

    private static final long POLL_MS = 2_000;
    private static final long STABLE_MS = 2_000;
    private static final long MIN_GAP_MS = 10_000;
    private static final long BLOCKED_RETRY_MS = 10_000;
    /** As the equalizer (HidlPeq): the same vendor restore can land as late as these. */
    private static final long[] BOOT_RESEND_MS = {20_000, 130_000, 180_000};
    /** Idempotent re-send of the current sub-mode while AI is on, the screen on and the speaker in use. */
    private static final long PERIODIC_RESEND_MS = 60_000;
    private static final long VENDOR_WRITE_RESEND_MS = 300;
    private static final long IN_FLIGHT_RETRY_MS = 1_000;
    private static final long PATH_RESEND_MS = 600;
    private static final long PROP_FALLBACK_63_MS = 300;
    private static final long FIRST_LOOKBACK_MS = 6 * 3600_000L;

    private static Context sApp;
    private static Handler sH;
    private static PlayingApps sPlayers;
    private static AppSound sSounds;
    private static boolean sInstalled;

    /** 62 == 3 as last seen (our reads and writes). */
    private static volatile boolean sAiMode;
    private static volatile boolean sScreenOn = true;
    /** Last sub-mode requested (63 sent) or chosen with 61(3), for the UI label. */
    private static volatile SoundEffect sLast;
    /**
     * A 63 of the current sub-mode went through since the last boot / process start, wake, HAL
     * reconnect or speaker report (the vendor restore may have replaced the sub-mode before that).
     */
    private static volatile boolean sConfirmed;
    private static int sConnects;   // "lumen-hal" thread

    // "lumen-aisound" thread only
    private static String sFgPkg;
    private static long sFgSince;           // wall clock (UsageEvents timestamps)
    private static long sLastEventTs;
    private static long sLastSendAt = -MIN_GAP_MS;   // elapsedRealtime
    private static long sBlockedUntil;
    private static boolean sInFlight;
    private static String sLoggedPostpone;
    private static final Runnable POLL = AiSoundEngine::poll;

    private AiSoundEngine() {}

    // ------------------------------------------------------------------ install / inputs
    /** Application.onCreate. Idempotent, never throws, no HAL call. */
    public static synchronized void install(Context ctx) {
        if (sInstalled) return;
        try {
            sInstalled = true;
            sApp = ctx.getApplicationContext();
            HandlerThread t = new HandlerThread("lumen-aisound");
            t.start();
            sPlayers = new PlayingApps(sApp);
            sSounds = new AppSound(sApp, sPlayers);
            sH = new Handler(t.getLooper());
            sLast = persisted(sApp);
            sConfirmed = false;                                 // vendor boot restore ignores our property
            try {
                PowerManager pm = sApp.getSystemService(PowerManager.class);
                if (pm != null) sScreenOn = pm.isInteractive();
            } catch (Throwable e) {
                Log.w(TAG, "isInteractive: " + e);
            }
            AudioManager am = sApp.getSystemService(AudioManager.class);
            if (am != null) {
                sH.post(() -> {
                    try { sPlayers.update(am.getActivePlaybackConfigurations(), true); } catch (Throwable e) { Log.w(TAG, "players: " + e); }
                });
                am.registerAudioPlaybackCallback(new AudioManager.AudioPlaybackCallback() {
                    @Override public void onPlaybackConfigChanged(List<AudioPlaybackConfiguration> configs) {
                        sPlayers.update(configs, false);
                        if (sAiMode && sScreenOn) evaluate();           // a guard may have cleared
                    }
                }, sH);
            }
            AudioPathReporter.addPathListener(path -> {
                if (path == AudioPath.SPEAKER.wire) {
                    sConfirmed = false;                         // SetOutputType re-resolved AUTO
                    resend("speaker path confirmed", PATH_RESEND_MS);
                }
            });
            Hal.addConnectedListener(() -> {                    // "lumen-hal" thread
                if (++sConnects > 1) {
                    sConfirmed = false;                         // gmpf_main restarted: vendor restore
                    resend("HAL reconnected", WakeReapply.SCREEN_ON_MS, false);
                }
            });
            VendorSoundWatch.addListener(why -> {               // "lumen-sndwatch" thread
                if (!sAiMode) return;
                sConfirmed = false;                             // the restore may have replaced the sub-mode
                resend(why, VENDOR_WRITE_RESEND_MS);
            });
            if ("1".equals(SystemProperties.get("sys.boot_completed", ""))) bootResends();   // process restart after boot
            Log.i(TAG, "installed (last sub-mode " + sLast + ")");
        } catch (Throwable t) {
            Log.e(TAG, "install", t);
        }
    }

    /** Any thread: 62 as read / written (null = unknown, ignored). Starts / stops the engine. */
    public static void noteMode(Integer wire62, String why) {
        if (wire62 == null) return;
        boolean ai = wire62 == SoundEffect.AI.wire;
        if (ai == sAiMode) return;
        sAiMode = ai;
        Log.i(TAG, (ai ? "AI sound on" : "AI sound off (62=" + wire62 + ")") + " (" + why + ")");
        Handler h = sH;
        if (h == null) return;
        h.post(() -> {
            h.removeCallbacks(POLL);
            if (sAiMode && sScreenOn) h.post(POLL);
        });
    }

    /** BOOT_COMPLETED receiver: re-sends after the vendor aud2_effect restore. */
    public static void onBootCompleted(Context ctx) {
        install(ctx);
        sConfirmed = false;
        bootResends();
    }

    private static void bootResends() {
        for (long d : BOOT_RESEND_MS) resend("boot +" + d / 1000 + " s", d);
    }

    public static void onScreenOn() {
        sScreenOn = true;
        // the vendor Resume restore re-resolves AUTO: with the watch its own re-send follows that restore (once), without
        // it the sub-mode is unconfirmed and ONE re-send comes (the foreground request or the timer, whichever is first)
        boolean watching = VendorSoundWatch.watching();
        if (!watching) sConfirmed = false;
        Handler h = sH;
        if (h == null) return;
        h.post(() -> {
            h.removeCallbacks(POLL);
            if (sAiMode) h.post(POLL);
        });
        for (long d : WakeReapply.screenOn(watching)) resend("screen on +" + d / 1000 + " s", d, true);
    }

    public static void onScreenOff() {
        sScreenOn = false;
        Handler h = sH;
        if (h != null) h.post(() -> h.removeCallbacks(POLL));
    }

    /** The sub-mode to show as "AI · X": the last one requested, else Movie (the vendor default). Any thread. */
    public static SoundEffect shownSubMode() {
        SoundEffect s = sLast;
        return s != null ? s : SoundEffect.MOVIE;
    }

    // ------------------------------------------------------------------ user action (HAL thread)
    /**
     * HAL thread, user picked "AI sound": property = the current foreground category (or the last
     * one), then 61(3); the vendor applies the property's table within ~100 ms. When the property
     * could not be written and the category is not Movie, 63(category) follows 300 ms later.
     * Returns the 62 read-back.
     */
    public static int userChoseAi(GmpfClient g) throws Exception {
        SoundEffect cat = null;
        try { cat = categoryNow(); } catch (Throwable t) { Log.w(TAG, "category now: " + t); }
        if (cat == null) cat = shownSubMode();
        boolean propOk = setProp(cat);
        g.setSoundEffect(SoundEffect.AI);                          // 61(3)
        int back = -1;
        try { back = g.getSoundEffectRaw(); } catch (Throwable t) { Log.w(TAG, "62: " + t); }
        Log.i(TAG, "user chose AI: property " + PROP_PKG_MOD + "=" + cat.wire + (propOk ? " (ok)" : " (not written)")
                + ", 61(3) -> 62=" + back);
        remember(cat);
        noteMode(back, "user");
        final SoundEffect c = cat;
        Handler h = sH;
        if (h != null) h.post(() -> sLastSendAt = SystemClock.elapsedRealtime());   // counts as a switch
        if (!propOk && cat != SoundEffect.MOVIE && back == SoundEffect.AI.wire) {
            Hal.runDelayed((g1, g2) -> send(g1, c, "AI chosen, property not writable"), PROP_FALLBACK_63_MS);
        }
        return back;
    }

    // ------------------------------------------------------------------ engine thread
    private static void poll() {
        if (!sAiMode || !sScreenOn) return;
        try {
            updateForeground();
            evaluate();
            periodic();
        } catch (Throwable t) {
            Log.w(TAG, "poll: " + t);
        }
        sH.removeCallbacks(POLL);
        sH.postDelayed(POLL, POLL_MS);
    }

    /** Latest ACTIVITY_RESUMED of a non-transient package since the last poll. */
    private static void updateForeground() {
        UsageStatsManager usm = sApp.getSystemService(UsageStatsManager.class);
        if (usm == null) return;
        long now = System.currentTimeMillis();
        long begin = sLastEventTs > 0 ? sLastEventTs - 1 : now - FIRST_LOOKBACK_MS;
        UsageEvents ev = usm.queryEvents(begin, now);
        if (ev == null) return;
        UsageEvents.Event e = new UsageEvents.Event();
        String pkg = null;
        long ts = -1;
        while (ev.hasNextEvent()) {
            ev.getNextEvent(e);
            long t = e.getTimeStamp();
            if (t > sLastEventTs) sLastEventTs = t;
            if (e.getEventType() != UsageEvents.Event.ACTIVITY_RESUMED) continue;
            String p = e.getPackageName();
            if (p == null || AppSound.TRANSIENT.contains(p)) continue;
            if (t >= ts) { ts = t; pkg = p; }
        }
        if (pkg != null && !pkg.equals(sFgPkg)) {
            sFgPkg = pkg;
            sFgSince = ts;
            sLoggedPostpone = null;
            Log.i(TAG, "foreground " + pkg);
        }
    }

    /** Decides whether the foreground app asks for another sub-mode now. */
    private static void evaluate() {
        if (!sAiMode || !sScreenOn || sInFlight) return;
        String pkg = sFgPkg;
        if (pkg == null) return;
        long wall = System.currentTimeMillis();
        if (wall - sFgSince < STABLE_MS) return;
        SoundEffect cat = sSounds.of(pkg);
        String guardPkg = pkg;
        if (cat == null) {                                  // launcher / unknown: AirPlay audio in the background?
            cat = sSounds.airplayPlaying();
            if (cat != null) guardPkg = AppSound.PKG_AIRPLAY;        // its own player is the one playing
        }
        if (cat == null) return;
        final boolean same = cat == sLast;
        if (same && sConfirmed) return;
        if (!speakerPath()) return;                         // send() would refuse: no HAL call, the path listener re-sends
        long now = SystemClock.elapsedRealtime();
        if (now < sBlockedUntil || now - sLastSendAt < MIN_GAP_MS) return;   // the next poll looks again
        // re-confirming the sub-mode the label shows is not a category change: no playback guard
        if (!same && sPlayers.holdsBack(guardPkg, sFgSince)) {
            if (!pkg.equals(sLoggedPostpone)) {
                Log.i(TAG, pkg + " -> " + cat + " postponed: an earlier media player is still playing");
                sLoggedPostpone = pkg;
            }
            return;
        }
        request(cat, (same ? "re-confirm, foreground " : "foreground ") + pkg
                + (guardPkg.equals(pkg) ? "" : " (AirPlay audio playing)"));
    }

    /**
     * Engine thread (poll): every {@link #PERIODIC_RESEND_MS} without a send, an idempotent 63 of the
     * re-send category while the speaker is in use (a 63 of the value already stored writes nothing).
     */
    private static void periodic() {
        if (!sAiMode || !sScreenOn || sInFlight || !speakerPath()) return;
        long now = SystemClock.elapsedRealtime();
        if (now - sLastSendAt < PERIODIC_RESEND_MS || now < sBlockedUntil) return;
        SoundEffect cat = resendCategory();
        if (cat == null) return;
        request(cat, "periodic (re-send)");
    }

    /** The confirmed output path is the built-in speaker (cached, no HAL call). Any thread. */
    private static boolean speakerPath() {
        return AudioPathReporter.confirmedPath() == AudioPath.SPEAKER.wire;
    }

    /** Engine thread: queue 63 now (respecting the 10 s gap) for an idempotent re-send of the last sub-mode. */
    private static void resend(String why, long delayMs) {
        resend(why, delayMs, false);
    }

    /** {@code onlyUnconfirmed}: the wake re-send, dropped once a request confirmed the sub-mode since the wake. */
    private static void resend(String why, long delayMs, boolean onlyUnconfirmed) {
        Handler h = sH;
        if (h == null) return;
        h.postDelayed(() -> {
            if (!sAiMode || !sScreenOn) return;
            if (onlyUnconfirmed && sConfirmed) return;
            if (!speakerPath()) return;                     // not the speaker: the speaker-path listener re-sends
            if (sInFlight) {
                resend(why, IN_FLIGHT_RETRY_MS, onlyUnconfirmed);
                return;
            }
            long wait = sLastSendAt + MIN_GAP_MS - SystemClock.elapsedRealtime();
            if (wait > 0) {
                resend(why, wait, onlyUnconfirmed);
                return;
            }
            SoundEffect cat = resendCategory();
            if (cat == null) return;
            request(cat, why + " (re-send)");
        }, Math.max(0, delayMs));
    }

    /**
     * Engine thread: what a re-send asks for: the foreground category when it is due (stable, not
     * held back by the playback guard), else the last sub-mode (the one the label shows).
     */
    private static SoundEffect resendCategory() {
        SoundEffect cat = sLast;
        String pkg = sFgPkg;
        try {
            if (pkg != null && System.currentTimeMillis() - sFgSince >= STABLE_MS) {
                SoundEffect fg = sSounds.of(pkg);
                String guardPkg = pkg;
                if (fg == null) {
                    fg = sSounds.airplayPlaying();
                    guardPkg = AppSound.PKG_AIRPLAY;
                }
                if (fg != null && fg != cat && !sPlayers.holdsBack(guardPkg, sFgSince)) cat = fg;
            }
        } catch (Throwable t) {
            Log.d(TAG, "re-send category: " + t);
        }
        return cat;
    }

    private static void request(final SoundEffect cat, final String why) {
        sInFlight = true;
        sLastSendAt = SystemClock.elapsedRealtime();
        // runDelayed with ifSkipped: Hal.run drops a task silently when the HAL is not connected at
        // run time, which would leave sInFlight set for good.
        boolean q = Hal.runDelayed((g, g2) -> {
            boolean ok = false;
            try {
                ok = send(g, cat, why);
            } finally {
                final boolean sent = ok;
                sH.post(() -> done(sent));
            }
        }, 0, () -> sH.post(() -> done(false)));
        if (!q) done(false);
    }

    /** Engine thread: the request finished (or was dropped); a failure blocks retries for 10 s. */
    private static void done(boolean sent) {
        sInFlight = false;
        if (sent) sConfirmed = true;
        if (!sent) sBlockedUntil = SystemClock.elapsedRealtime() + BLOCKED_RETRY_MS;
    }

    /** HAL thread: the gated 63. True when sent. */
    private static boolean send(GmpfClient g, SoundEffect cat, String why) {
        try {
            int m = g.getSoundEffectRaw();                                    // 62
            if (m != SoundEffect.AI.wire) {
                Log.i(TAG, why + ": 62=" + m + " is not AI, 63 not sent");
                noteMode(m, "62 read");
                return false;
            }
            if (!AudioPathReporter.isActive(g) || AudioPathReporter.confirmedPath() != AudioPath.SPEAKER.wire) {
                Log.i(TAG, why + ": output is not the reported speaker path (" + AudioPathReporter.confirmedPath() + "), 63 not sent");
                return false;
            }
            if (Boolean.TRUE.equals(HdmiPorts.showing(sApp))) {
                Log.i(TAG, why + ": HDMI input session open (gaming sound mode), 63 not sent");
                return false;
            }
            boolean propOk = setProp(cat);
            g.setAutoSoundEffect(cat);                                        // 63
            Log.i(TAG, why + ": 63(" + cat.wire + " " + cat + "), property " + (propOk ? "set" : "not written"));
            remember(cat);
            Ui.main().post(org.lumen.projector.panel.QuickPanel::refreshIfShowing);
            return true;
        } catch (Throwable t) {
            Log.w(TAG, why + ": 63(" + cat.wire + "): " + t);
            return false;
        }
    }

    /** Any worker thread: category of the current foreground app right now (fresh UsageStats read). */
    private static SoundEffect categoryNow() {
        UsageStatsManager usm = sApp.getSystemService(UsageStatsManager.class);
        if (usm == null) return null;
        long now = System.currentTimeMillis();
        UsageEvents ev = usm.queryEvents(now - FIRST_LOOKBACK_MS, now);
        if (ev == null) return null;
        UsageEvents.Event e = new UsageEvents.Event();
        String pkg = null;
        while (ev.hasNextEvent()) {
            ev.getNextEvent(e);
            if (e.getEventType() == UsageEvents.Event.ACTIVITY_RESUMED && e.getPackageName() != null
                    && !AppSound.TRANSIENT.contains(e.getPackageName())) pkg = e.getPackageName();
        }
        SoundEffect cat = pkg == null ? null : sSounds.of(pkg);
        return cat != null ? cat : sSounds.airplayPlaying();             // AirPlay audio behind the launcher
    }

    // ------------------------------------------------------------------ helpers
    /** Best effort (default_prop; works on this permissive build only). Read back. */
    private static boolean setProp(SoundEffect cat) {
        String v = Integer.toString(cat.wire);
        try {
            if (!v.equals(SystemProperties.get(PROP_PKG_MOD, ""))) SystemProperties.set(PROP_PKG_MOD, v);
            return v.equals(SystemProperties.get(PROP_PKG_MOD, ""));
        } catch (Throwable t) {
            Log.w(TAG, PROP_PKG_MOD + "=" + v + ": " + t);
            return false;
        }
    }

    private static void remember(SoundEffect cat) {
        sLast = cat;
        try { prefs(sApp).edit().putInt(KEY_LAST, cat.wire).apply(); } catch (Throwable t) { Log.w(TAG, "save: " + t); }
    }

    private static SoundEffect persisted(Context app) {
        try {
            SoundEffect s = SoundEffect.fromWire(prefs(app).getInt(KEY_LAST, -1));
            if (s == SoundEffect.MOVIE || s == SoundEffect.MUSIC
                    || s == SoundEffect.SPORTS || s == SoundEffect.KARAOKE) return s;
        } catch (Throwable ignored) { }
        return null;
    }

    private static SharedPreferences prefs(Context app) {
        try {
            return app.createDeviceProtectedStorageContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        } catch (Throwable t) {
            return app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        }
    }
}
