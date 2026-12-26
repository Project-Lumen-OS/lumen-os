/*
 * AirPlay receiver service: keeps the native UxPlay server (libz9xairplay) running and advertised, and owns
 * the state of the session that MirrorActivity shows.
 *
 * Foreground service of type connectedDevice (prerequisite CHANGE_WIFI_MULTICAST_STATE),
 * started at boot (BootReceiver), by the casting page (CastActivity) and by WatchdogJob (which brings it
 * back when its process is gone but not marked "bad"; see WatchdogJob for what it cannot
 * do). Not android:persistent on purpose (no endless crash loop; see AndroidManifest.xml).
 * The native server is health-checked (network changes, every minute) and restarted if its
 * RTSP/HTTP thread has died; the same check re-registers a missing mDNS service.
 * v1.1: a failed start (library load, NativeBridge.create, no free port 7000-7010, any
 * exception) is never final: it is retried after 5 s, 15 s, 60 s and then every 5 min (sooner
 * when a network comes up, or when WatchdogJob runs), and the notification / settings status
 * say so, so the projector never stays un-advertised silently. Likewise, while RUNNING but not
 * advertised over mDNS for 30 s (NsdPublisher.notVisible: registration failing / stuck / no
 * network), the notification and the settings status say "not visible on the network, retrying".
 *
 * Ported to Java from jqssun/android-airplay-server v0.0.31 service/AirPlayService.kt
 * (GPL-3.0), reduced to what the Z9X needs: video and audio are rendered natively, the
 * Compose UI is replaced by MirrorActivity, Media3 by HlsPlayer (MediaPlayer).
 *
 * What it holds has a class each: NativeServer (the server and its thread), NsdPublisher (mDNS), NetworkWatch,
 * ReceiverLocks, SessionFocus, MirroringPause, PlayerSession (media keys), ScreenRoute (who draws), ReceiverNotice.
 * Everything here runs on the main thread; the calls of the native server come in on its threads (Cb).
 *
 * Copyright (C) jqssun / android-airplay-server contributors
 * Copyright (C) 2026 Z9X project
 * SPDX-License-Identifier: GPL-3.0-only
 */
package org.lumen.airplay;

import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.ContentObserver;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.AudioManager;
import android.media.session.MediaSession;
import android.net.ConnectivityManager;
import android.net.Uri;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import android.view.Surface;

import org.lumen.ui.theme.Ui;

import java.util.ArrayList;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;

public final class AirPlayService extends Service {
    static final String TAG = "LumenAirPlay";

    static final String ACTION_START = "org.lumen.airplay.action.START";
    static final String ACTION_RELOAD = "org.lumen.airplay.action.RELOAD";

    private static final long NET_SETTLE_MS = 2000;
    private static final long HEALTH_CHECK_MS = 60_000;
    /** Back-off of the start retries: 5 s, 15 s, 60 s, then every 5 min. */
    private static final long[] START_RETRY_MS = {5_000, 15_000, 60_000, 5 * 60_000};
    /* a code screen closed without pairing is not brought back by pair-pin-start for this long
       (any admitted LAN host could otherwise pop it over whatever is playing, again and again) */
    private static final long PIN_QUIET_MS = 30_000;

    /** UI listener (main thread). */
    interface Listener { void onAirPlayStateChanged(); }

    private static AirPlayService sInstance;

    /** The running service or null (main thread). */
    static AirPlayService instance() { return sInstance; }

    /** Starts (or reloads) the service if AirPlay is enabled, stops it otherwise. */
    static void reload(Context c) {
        Intent i = new Intent(c, AirPlayService.class).setAction(ACTION_RELOAD);
        try {
            c.startForegroundService(i);
        } catch (Throwable t) {
            Log.w(TAG, "start service: " + t);
        }
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private int gen;                        // main thread: generation of the current server
    private Prefs.Config config;            // config of the running / starting server
    private int startFailures;              // main thread: failed starts since the last success

    // ---- server state (main thread) ----
    ServerState serverState = ServerState.STOPPED;
    int port;
    String advertisedName = "";

    // ---- session state (main thread) ----
    int connections;
    boolean mirroring, firstFrame, audioOnly, videoActive, videoFailed;
    String pin;
    long pinLockedUntil;                    // elapsedRealtime; PIN pairing locked until then
    private long pinDismissedAt = -PIN_QUIET_MS;   // elapsedRealtime a code screen was closed unpaired
    int mirrorW, mirrorH, videoW, videoH;
    Dmap.Track track;
    Bitmap cover;
    final AudioProgress progress = new AudioProgress();
    private boolean sessionHeld;            // the locks, the audio focus and the quiet of screen mirroring

    /** Settings.Global device_name changes (Lumen Setup, Android Settings): re-advertise, debounced. */
    private static final long NAME_DEBOUNCE_MS = 500;
    private static final long NAME_SESSION_RETRY_MS = 30_000;
    private ContentObserver nameObserver;
    private final Runnable nameChanged = this::onDeviceNameChanged;

    /** UI listeners; static so a screen can register before the service instance exists. */
    private static final ArrayList<Listener> sListeners = new ArrayList<>();
    private final Set<String> trusted = ConcurrentHashMap.newKeySet();

    private SharedPreferences prefs;
    private NativeServer server;
    private NsdPublisher nsd;
    private HlsPlayer hls;
    private Dacp dacp;
    private PlayerSession playerSession;
    private SessionFocus focus;
    private ReceiverLocks locks;
    private MirroringPause mirroringPause;
    private NetworkWatch networks;
    private ScreenRoute screen;
    private ReceiverNotice notice;

    // ------------------------------------------------------------------ lifecycle

    @Override
    public void onCreate() {
        super.onCreate();
        sInstance = this;
        prefs = Prefs.get(this);
        trusted.addAll(Prefs.trusted(prefs));
        server = new NativeServer(main);
        focus = new SessionFocus(getSystemService(AudioManager.class), main, server::mute, this::userStop);
        locks = new ReceiverLocks(this);
        mirroringPause = new MirroringPause(this, main, server::post);
        networks = new NetworkWatch(getSystemService(ConnectivityManager.class), main, this::onNetworks);
        nsd = new NsdPublisher(this, main, () -> {
            // advertised state changed: "not visible on the network" in the notification / settings
            updateNotification();
            notifyListeners();
        });
        dacp = new Dacp(this);
        hls = new HlsPlayer(main, playerListener);
        screen = new ScreenRoute(server, hls);
        notice = new ReceiverNotice(this);
        playerSession = new PlayerSession(this, main, mediaKeys);
        watchDeviceName();
        notifyListeners();
    }

    private void watchDeviceName() {
        try {
            nameObserver = new ContentObserver(main) {
                @Override public void onChange(boolean selfChange, Uri uri) {
                    main.removeCallbacks(nameChanged);
                    main.postDelayed(nameChanged, NAME_DEBOUNCE_MS);
                }
            };
            getContentResolver().registerContentObserver(Settings.Global.getUriFor(Settings.Global.DEVICE_NAME),
                    false, nameObserver);
        } catch (Throwable t) {
            nameObserver = null;
            Log.w(TAG, "device name observer: " + t);
        }
    }

    /** Main thread: the device name changed; the receiver is re-created (new mDNS records) if it is ours. */
    private void onDeviceNameChanged() {
        if (config == null || serverState == ServerState.STOPPED) return;      // not running: next start reads it
        if (new Prefs.Config(this).sameAs(config)) return;                     // an AirPlay-only name is set
        if (sessionActive()) {
            // never cut a running mirror / audio session for a rename: retry later
            main.postDelayed(nameChanged, NAME_SESSION_RETRY_MS);
            return;
        }
        Log.i(TAG, "device name changed: re-advertising");
        applyConfig();
    }

    /** True while PIN pairing is locked after repeated wrong codes. */
    boolean pinLocked() {
        return pinLockedUntil > SystemClock.elapsedRealtime();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        // a service started with startForegroundService must call startForeground, even to stop
        notice.promote(notificationText());
        if (!prefs.getBoolean(Prefs.ENABLED, Prefs.DEF_ENABLED)) {
            Log.i(TAG, "AirPlay is turned off");
            WatchdogJob.cancel(this);
            shutdownServer();
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
            return START_NOT_STICKY;
        }
        WatchdogJob.schedule(this);
        applyConfig();
        return START_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        main.removeCallbacks(nameChanged);
        mirroringPause.hold(false);   // before the thread of the server quits
        if (nameObserver != null) {
            try { getContentResolver().unregisterContentObserver(nameObserver); } catch (Throwable ignored) { }
            nameObserver = null;
        }
        shutdownServer();
        server.quit();
        playerSession.release();
        dacp.release();
        if (sInstance == this) sInstance = null;
        notifyListeners();
        super.onDestroy();
    }

    // ------------------------------------------------------------------ server control

    /** (Re)creates the native server when the settings differ from the running one. */
    private void applyConfig() {
        Prefs.Config c = new Prefs.Config(this);
        if (c.sameAs(config) && (serverState == ServerState.RUNNING || serverState == ServerState.STARTING)) {
            return;
        }
        boolean restart = serverState != ServerState.STOPPED;
        if (config != null && !c.sameAs(config)) startFailures = 0;   // new settings: fresh back-off
        main.removeCallbacks(retryStart);
        config = c;
        final int g = ++gen;
        if (restart) {
            if (serverState != ServerState.ERROR) Log.i(TAG, "settings changed, restarting the receiver");
            endSession(true);
            nsd.unpublish();
            server.stop(this::onStopped);
        }
        serverState = ServerState.STARTING;
        locks.holdMulticast();
        networks.start();
        notifyListeners();
        server.start(this, c, new Cb(this, g), up -> onStarted(g, c, up), why -> onStartFailed(g, why));
    }

    private void shutdownServer() {
        boolean wasUp = serverState != ServerState.STOPPED;
        gen++;
        serverState = ServerState.STOPPED;   // first, so no notification is re-posted while stopping
        config = null;
        main.removeCallbacks(healthCheck);
        main.removeCallbacks(retryStart);
        startFailures = 0;
        endSession(true);
        nsd.unpublish();
        main.removeCallbacks(republish);
        networks.stop();
        locks.letMulticast();
        if (wasUp) server.stop(this::onStopped);
        notifyListeners();
    }

    private void onStopped(long handle) {
        screen.gone(handle);
        routeScreen();
    }

    private void onStarted(int g, Prefs.Config c, NativeServer.Up up) {
        if (g != gen) return;   // superseded; its stop is already queued
        if (startFailures > 0) Log.i(TAG, "AirPlay receiver started after " + startFailures + " failed attempt(s)");
        startFailures = 0;
        main.removeCallbacks(retryStart);
        serverState = ServerState.RUNNING;
        port = up.port;
        advertisedName = c.name;
        String rn = up.raopName != null && !up.raopName.isEmpty() ? up.raopName : c.name;
        nsd.publish(c.name, rn, port, up.raopTxt, up.airplayTxt);
        Log.i(TAG, "AirPlay receiver '" + c.name + "' on port " + port);
        updateNotification();
        routeScreen();
        notifyListeners();
        main.removeCallbacks(healthCheck);
        main.postDelayed(healthCheck, HEALTH_CHECK_MS);
    }

    private final Runnable healthCheck = this::checkServerHealth;

    /**
     * Main thread: asks the native server (on its thread) whether its RTSP/HTTP thread is
     * still serving, and restarts the receiver if it is not: it would otherwise stay
     * advertised and show RUNNING while accepting nothing. Runs every HEALTH_CHECK_MS and on
     * network changes.
     */
    private void checkServerHealth() {
        main.removeCallbacks(healthCheck);
        if (serverState != ServerState.RUNNING) return;
        main.postDelayed(healthCheck, HEALTH_CHECK_MS);
        nsd.check();   // a registration that is missing or never completed: register it again
        final int g = gen;
        server.check(() -> {
            if (g != gen || serverState != ServerState.RUNNING) return;
            Log.w(TAG, "the AirPlay server thread has stopped; restarting the receiver");
            config = null;   // forces applyConfig to recreate the native server
            applyConfig();
        });
    }

    private void onStartFailed(int g, String why) {
        if (g != gen) return;
        serverState = ServerState.ERROR;
        long delay = START_RETRY_MS[Math.min(startFailures, START_RETRY_MS.length - 1)];
        startFailures++;
        Log.e(TAG, "AirPlay receiver could not start (" + why + "), failure " + startFailures
                + ", retrying in " + delay / 1000 + " s");
        main.removeCallbacks(retryStart);
        main.postDelayed(retryStart, delay);
        updateNotification();
        notifyListeners();
    }

    /** Main thread: a failed start is retried (back-off in START_RETRY_MS) as long as AirPlay is on. */
    private final Runnable retryStart = () -> {
        if (serverState != ServerState.ERROR) return;
        if (!prefs.getBoolean(Prefs.ENABLED, Prefs.DEF_ENABLED)) return;
        Log.i(TAG, "retrying the AirPlay receiver start (attempt " + (startFailures + 1) + ")");
        config = null;   // forces applyConfig to create the native server again
        applyConfig();
    };

    /** WatchdogJob / a network coming up: retry a failed start now instead of at the back-off time. */
    void retryIfFailed(String why) {
        if (serverState != ServerState.ERROR) return;
        Log.i(TAG, "start retry brought forward: " + why);
        main.removeCallbacks(retryStart);
        main.postDelayed(retryStart, NET_SETTLE_MS);
    }

    // ------------------------------------------------------------------ native callbacks

    /**
     * NativeBridge.Callback for one server generation. Runs on native threads: only posts to
     * the main thread (stale generations are ignored there). Every method is declared here,
     * because the native side looks them up on this class.
     */
    static final class Cb implements NativeBridge.Callback {
        private final AirPlayService s;
        private final int g;

        Cb(AirPlayService s, int g) {
            this.s = s;
            this.g = g;
        }

        private void post(Runnable r) {
            s.main.post(() -> {
                if (g == s.gen) r.run();
            });
        }

        @Override public void onEvent(int what, int a, int b) { post(() -> s.onNativeEvent(what, a, b)); }
        @Override public void onPin(String pin) { post(() -> s.onPin(pin)); }
        @Override public void onMetadata(byte[] dmap) {
            Dmap.Track t = Dmap.track(dmap);
            post(() -> s.onTrack(t));
        }
        @Override public void onCoverArt(byte[] image) {
            Bitmap bmp = decodeCover(image, s.coverMaxPx());
            post(() -> s.onCover(bmp));
        }
        @Override public void onProgress(long start, long current, long end) {
            post(() -> s.onProgress(start, current, end));
        }
        @Override public void onDacp(String dacpId, String activeRemote) {
            post(() -> s.dacp.update(dacpId, activeRemote));
        }
        @Override public void onVideoPlay(String url, float startSec) { post(() -> s.onVideoPlay(url, startSec)); }
        @Override public void onVideoScrub(float sec) { post(() -> s.hls.scrub(sec)); }
        @Override public void onVideoRate(float rate) { post(() -> s.hls.setRate(rate)); }
        @Override public void onVideoStop() { post(() -> s.endVideo(false)); }
        @Override public boolean isTrustedClient(String pk) { return pk != null && s.trusted.contains(pk); }
        @Override public void onTrustClient(String deviceId, String pk, String name) {
            if (pk == null || pk.isEmpty()) return;
            Log.i(TAG, "trusted sender " + name + " (" + deviceId + ")");
            s.trusted.add(pk);
            post(s::saveTrusted);
        }
    }

    /**
     * Largest cover side kept by decodeCover: 1024 px, or the on-screen cover (MirrorActivity.COVER, design px)
     * when that is larger (Lumen OS 1.0.1: 1200 px at 4K; 600 px at 1080p and 800 px at 2K keep 1024).
     */
    int coverMaxPx() {
        return Math.max(1024, Ui.px(this, MirrorActivity.COVER));
    }

    private static Bitmap decodeCover(byte[] data, int maxPx) {
        if (data == null || data.length == 0) return null;
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, o);
            int sample = 1;
            while (o.outWidth / sample > maxPx || o.outHeight / sample > maxPx) sample *= 2;
            o = new BitmapFactory.Options();
            o.inSampleSize = sample;
            return BitmapFactory.decodeByteArray(data, 0, data.length, o);
        } catch (Throwable t) {
            return null;
        }
    }

    private void onNativeEvent(int what, int a, int b) {
        switch (what) {
            case NativeBridge.EV_CONN_INIT:
                connections = a;
                break;
            case NativeBridge.EV_CONN_DESTROY:
                connections = a;
                if (a == 0) {
                    Log.i(TAG, "sender disconnected");
                    endSession(false);
                }
                break;
            case NativeBridge.EV_CONN_RESET:
                Log.i(TAG, a == NativeBridge.RESET_NO_FEEDBACK
                        ? "the sender stopped responding (no /feedback), disconnecting"
                        : "connection reset (" + a + "), disconnecting");
                endVideo(true);
                server.disconnectAll();
                break;
            case NativeBridge.EV_MIRROR_ON:
                pin = null;
                // a previous sender's "AirPlay video" must not keep the surface (mirroring
                // would only decode into the hidden sink)
                endVideo(true);
                mirroring = true;
                firstFrame = false;
                launchUi();
                break;
            case NativeBridge.EV_MIRROR_OFF:
                mirroring = false;
                firstFrame = false;
                mirrorW = mirrorH = 0;
                break;
            case NativeBridge.EV_AUDIO_FORMAT:
                pin = null;
                if (b == 0 && !audioOnly) {   // music / podcast only, not mirroring audio
                    audioOnly = true;
                    progress.begins();
                    if (prefs.getBoolean(Prefs.MUSIC_SCREEN, Prefs.DEF_MUSIC_SCREEN)) launchUi();
                }
                break;
            case NativeBridge.EV_AUDIO_TEARDOWN:
                if (audioOnly) {
                    audioOnly = false;
                    clearTrack();
                }
                break;
            case NativeBridge.EV_VIDEO_SIZE:
                pin = null;
                mirrorW = a;
                mirrorH = b;
                break;
            case NativeBridge.EV_FIRST_FRAME:
                firstFrame = true;
                break;
            case NativeBridge.EV_PIN_LOCKOUT:
                Log.w(TAG, "PIN pairing locked for " + a + " s after repeated wrong codes");
                pin = null;
                pinLockedUntil = SystemClock.elapsedRealtime() + a * 1000L;
                main.removeCallbacks(lockoutOver);
                main.postDelayed(lockoutOver, a * 1000L + 100);
                // no launchUi(): a PIN screen already up shows the lock; a locked
                // pair-pin-start must not let anyone pop a screen over what is playing
                break;
            case NativeBridge.EV_VOLUME:
            default:
                return;   // nothing visible changes
        }
        sessionChanged();
    }

    private final Runnable lockoutOver = this::sessionChanged;

    private void onPin(String p) {
        if (p == null || p.isEmpty()) return;
        pinLockedUntil = 0;
        if (p.equals(pin)) return;   // repeated pair-pin-start: the same code is already up
        if (SystemClock.elapsedRealtime() - pinDismissedAt < PIN_QUIET_MS) {
            Log.w(TAG, "pair-pin-start ignored: a code screen was closed less than "
                    + PIN_QUIET_MS / 1000 + " s ago");
            return;
        }
        pin = p;
        launchUi();
        sessionChanged();
    }

    /** The receiver screen showing a code was closed (BACK, HOME, another app) without pairing. */
    void pinScreenClosed() {
        if (pin == null) return;
        pin = null;
        pinDismissedAt = SystemClock.elapsedRealtime();
        sessionChanged();
    }

    private void onTrack(Dmap.Track t) {
        track = t;
        progress.lengthOfTrack(t.durationMs);
        updateMediaSession();
        notifyListeners();
    }

    private void onCover(Bitmap bmp) {
        cover = bmp;
        updateMediaSession();
        notifyListeners();
    }

    private void onProgress(long start, long cur, long end) {
        if (!progress.told(start, cur, end, SystemClock.elapsedRealtime())) return;
        updateMediaSession();
        notifyListeners();
    }

    private void saveTrusted() {
        prefs.edit().putStringSet(Prefs.TRUSTED, new TreeSet<>(trusted)).apply();
    }

    int trustedCount() {
        return trusted.size();
    }

    static void forgetTrusted(Context c) {
        Prefs.get(c).edit().remove(Prefs.TRUSTED).apply();
        AirPlayService s = sInstance;
        if (s != null) s.trusted.clear();
    }

    // ------------------------------------------------------------------ "AirPlay video"

    private void onVideoPlay(String url, float startSec) {
        if (url == null || url.isEmpty()) return;
        Log.i(TAG, "video play @" + startSec + "s");
        pin = null;
        videoActive = true;
        videoFailed = false;
        videoW = videoH = 0;
        hls.play(url, startSec);
        routeScreen();
        launchUi();
        sessionChanged();
    }

    /** Ends "AirPlay video"; reportStopped pushes UxPlay's "finished" sentinel. */
    void endVideo(boolean reportStopped) {
        if (!videoActive) return;
        videoActive = false;
        hls.release();
        if (reportStopped) server.playbackInfo(0f, -1f, 0f, false);
        routeScreen();
        sessionChanged();
    }

    private final HlsPlayer.Listener playerListener = new HlsPlayer.Listener() {
        @Override public void onPlaybackInfo(float pos, float dur, float rate, boolean ready) {
            server.playbackInfo(pos, dur, rate, ready);
            if (videoActive) updateMediaSession();
        }
        @Override public void onVideoSize(int w, int h) {
            videoW = w;
            videoH = h;
            notifyListeners();
        }
        @Override public void onEnded(boolean error) {
            if (!videoActive) return;
            videoActive = false;
            videoFailed = error;
            server.playbackInfo(0f, -1f, 0f, false);
            routeScreen();
            sessionChanged();
        }
        @Override public void onStateChanged() {
            notifyListeners();
        }
    };

    HlsPlayer player() {
        return hls;
    }

    // ------------------------------------------------------------------ session

    boolean sessionActive() {
        return mirroring || audioOnly || videoActive;
    }

    /** BACK on the receiver screen: end the session for every sender. */
    void userStop() {
        Log.i(TAG, "stopped on the projector");
        if (pin != null) pinDismissedAt = SystemClock.elapsedRealtime();
        endVideo(true);
        server.disconnectAll();
        endSession(false);
    }

    /** Clears everything about the current session (sender gone, server restart or stop). */
    private void endSession(boolean serverGoing) {
        if (videoActive) {
            videoActive = false;
            hls.release();
            if (!serverGoing) server.playbackInfo(0f, -1f, 0f, false);
        }
        mirroring = false;
        firstFrame = false;
        audioOnly = false;
        pin = null;
        if (serverGoing) {
            pinLockedUntil = 0;   // a new server starts unlocked
            main.removeCallbacks(lockoutOver);
        }
        mirrorW = mirrorH = videoW = videoH = 0;
        if (serverGoing) connections = 0;
        clearTrack();
        dacp.reset();
        routeScreen();
        sessionChanged();
    }

    private void clearTrack() {
        track = null;
        cover = null;
        progress.clear();
        updateMediaSession();
    }

    private void sessionChanged() {
        boolean active = sessionActive();
        if (active != sessionHeld) {
            sessionHeld = active;
            if (active) {
                locks.holdSession();
                focus.take();
            } else {
                locks.letSession();
                focus.give();
            }
            mirroringPause.hold(active);
        }
        updateMediaSession();
        updateNotification();
        notifyListeners();
    }

    private void launchUi() {
        try {
            startActivity(new Intent(this, MirrorActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP));
        } catch (Throwable t) {
            Log.w(TAG, "cannot show the receiver screen: " + t);
        }
    }

    static void addListener(Listener l) {
        if (!sListeners.contains(l)) sListeners.add(l);
    }

    static void removeListener(Listener l) {
        sListeners.remove(l);
    }

    private static void notifyListeners() {
        for (Listener l : new ArrayList<>(sListeners)) l.onAirPlayStateChanged();
    }

    // ------------------------------------------------------------------ the screen

    /** MirrorActivity's SurfaceView surface (null when destroyed). Blocks until detached. */
    void setDisplaySurface(Surface s) {
        screen.set(s);
        routeScreen();
    }

    /**
     * surfaceDestroyed of one MirrorActivity instance: detaches only if that instance's Surface
     * is still the current one. A finishing instance must not detach a newer instance's
     * Surface (singleTask can still briefly give two instances when the old one is finishing).
     */
    void releaseDisplaySurface(Surface s) {
        if (screen.is(s)) setDisplaySurface(null);
    }

    private void routeScreen() { screen.route(videoActive); }

    // ------------------------------------------------------------------ network changes

    private final Runnable republish = () -> {
        if (serverState != ServerState.RUNNING) return;
        Log.i(TAG, "network changed, re-announcing AirPlay");
        nsd.republish();
        checkServerHealth();
    };

    private void onNetworks(NetworkAddresses.Change c) {
        // the receiver failed to start: a network that came up / changed is worth a retry now
        if (serverState == ServerState.ERROR && networks.up() && c != NetworkAddresses.Change.SAME) retryIfFailed("network changed");
        // a network is up: retry a registration that failed (or gave up) while it was not
        if (networks.up() && serverState == ServerState.RUNNING) {
            nsd.ensureRegistered();
            checkServerHealth();   // httpd may have died on a network error meanwhile
        }
        if (c != NetworkAddresses.Change.OTHER) return;   // the first report after a start: the initial publish covers it
        main.removeCallbacks(republish);
        if (networks.up()) main.postDelayed(republish, NET_SETTLE_MS);
    }

    // ------------------------------------------------------------------ media keys

    private final MediaSession.Callback mediaKeys = new MediaSession.Callback() {
        @Override public void onPlay() { togglePlay(true); }
        @Override public void onPause() { togglePlay(false); }
        @Override public void onSkipToNext() { if (audioOnly) dacp.next(); }
        @Override public void onSkipToPrevious() { if (audioOnly) dacp.previous(); }
        @Override public void onFastForward() { if (videoActive) hls.seekBy(10_000); }
        @Override public void onRewind() { if (videoActive) hls.seekBy(-10_000); }
        @Override public void onStop() { if (sessionActive()) userStop(); }
    };

    private void updateMediaSession() {
        if (videoActive) playerSession.video(hls);
        else if (audioOnly) playerSession.music(track, cover, progress);
        else playerSession.none();
    }

    /** Remote play/pause: local for "AirPlay video", forwarded to the sender for audio. */
    void togglePlay(Boolean play) {
        if (videoActive) {
            if (play == null || play != hls.playing()) hls.togglePause();
        } else if (audioOnly) {
            if (play == null) dacp.playPause();
            else if (play) dacp.play();
            else dacp.pause();
            progress.play(play == null ? !progress.playing() : play, SystemClock.elapsedRealtime());
            updateMediaSession();
            notifyListeners();
        }
    }

    Dacp dacp() {
        return dacp;
    }

    // ------------------------------------------------------------------ what it says of itself

    private String notificationText() {
        if (serverState == ServerState.ERROR) return getString(R.string.notif_error);
        if (pin != null) return getString(R.string.notif_pin, pin);
        if (sessionActive()) return getString(R.string.notif_session);
        if (notVisible()) return getString(R.string.notif_not_visible);
        return getString(R.string.notif_ready, config != null ? config.name : Prefs.name(this));
    }

    /** RUNNING, but the mDNS advertisement has been missing for a while (retries go on). */
    boolean notVisible() {
        return serverState == ServerState.RUNNING && nsd != null && nsd.notVisible();
    }

    private void updateNotification() {
        if (serverState != ServerState.STOPPED) notice.update(notificationText());
    }
}
