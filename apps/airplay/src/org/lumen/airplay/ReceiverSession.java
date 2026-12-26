/*
 * What a phone plays on the projector through the AirPlay receiver: its screen, a video by its address, or music, and the code
 * that it has to give before. It holds what a session needs of the projector (sound, locks, the screen, the keys of the remote,
 * the quiet of screen mirroring) and gives it back at the end. The server that brings it is AirPlayService's.
 *
 * Ported to Java from jqssun/android-airplay-server v0.0.31 service/AirPlayService.kt (GPL-3.0).
 *
 * Copyright (C) 2026 Lumen OS (the changes)
 * SPDX-License-Identifier: GPL-3.0-only
 */
package org.lumen.airplay;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.AudioManager;
import android.media.session.MediaSession;
import android.os.Handler;
import android.os.SystemClock;
import android.util.Log;
import android.view.Surface;

import org.lumen.ui.theme.Ui;

/** Main thread, but for {@link #decode}. */
final class ReceiverSession {
    private static final String TAG = AirPlayService.TAG;
    /* a code screen closed without pairing is not brought back by pair-pin-start for this long
       (any admitted LAN host could otherwise pop it over whatever is playing, again and again) */
    private static final long PIN_QUIET_MS = 30_000;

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

    private final Context c;
    private final Handler main;
    private final NativeServer server;
    private final SharedPreferences prefs;
    private final Runnable told;
    private final HlsPlayer hls;
    private final Dacp dacp;
    private final PlayerSession playerSession;
    private final SessionFocus focus;
    private final ReceiverLocks locks;
    private final MirroringPause mirroringPause;
    private final ScreenRoute screen;

    /** {@code told}: something that the notification or a screen shows has changed. */
    ReceiverSession(Context c, Handler main, NativeServer server, ReceiverLocks locks, Runnable told) {
        this.c = c;
        this.main = main;
        this.server = server;
        this.locks = locks;
        this.told = told;
        prefs = Prefs.get(c);
        focus = new SessionFocus(c.getSystemService(AudioManager.class), main, server::mute, this::userStop);
        mirroringPause = new MirroringPause(c, main, server::post);
        dacp = new Dacp(c);
        hls = new HlsPlayer(main, playerListener);
        screen = new ScreenRoute(server, hls);
        playerSession = new PlayerSession(c, main, mediaKeys);
    }

    /** Screen mirroring may be found again. */
    void quiet() { mirroringPause.hold(false); }

    /** The receiver ends. */
    void release() {
        playerSession.release();
        dacp.release();
    }

    /** True while PIN pairing is locked after repeated wrong codes. */
    boolean pinLocked() {
        return pinLockedUntil > SystemClock.elapsedRealtime();
    }

    /** NativeBridge.EV_*: what the server has seen of a phone. */
    void event(int what, int a, int b) {
        switch (what) {
            case NativeBridge.EV_CONN_INIT:
                connections = a;
                break;
            case NativeBridge.EV_CONN_DESTROY:
                connections = a;
                if (a == 0) {
                    Log.i(TAG, "sender disconnected");
                    end(false);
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
        changed();
    }

    private final Runnable lockoutOver = this::changed;

    /** The code that the phone has to give. */
    void code(String p) {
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
        changed();
    }

    /** The receiver screen showing a code was closed (BACK, HOME, another app) without pairing. */
    void pinScreenClosed() {
        if (pin == null) return;
        pin = null;
        pinDismissedAt = SystemClock.elapsedRealtime();
        changed();
    }

    void track(Dmap.Track t) {
        track = t;
        progress.lengthOfTrack(t.durationMs);
        updateMediaSession();
        told.run();
    }

    void cover(Bitmap bmp) {
        cover = bmp;
        updateMediaSession();
        told.run();
    }

    void progress(long start, long cur, long end) {
        if (!progress.told(start, cur, end, SystemClock.elapsedRealtime())) return;
        updateMediaSession();
        told.run();
    }

    // ------------------------------------------------------------------ the cover

    /**
     * Largest cover side kept by decodeCover: 1024 px, or the on-screen cover (MirrorActivity.COVER, design px)
     * when that is larger (Lumen OS 1.0.1: 1200 px at 4K; 600 px at 1080p and 800 px at 2K keep 1024).
     */
    private int coverMaxPx() {
        return Math.max(1024, Ui.px(c, MirrorActivity.COVER));
    }

    /** Any thread. */
    Bitmap decode(byte[] data) {
        int maxPx = coverMaxPx();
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

    // ------------------------------------------------------------------ "AirPlay video"

    void playVideo(String url, float startSec) {
        if (url == null || url.isEmpty()) return;
        Log.i(TAG, "video play @" + startSec + "s");
        pin = null;
        videoActive = true;
        videoFailed = false;
        videoW = videoH = 0;
        hls.play(url, startSec);
        routeScreen();
        launchUi();
        changed();
    }

    /** Ends "AirPlay video"; reportStopped pushes UxPlay's "finished" sentinel. */
    void endVideo(boolean reportStopped) {
        if (!videoActive) return;
        videoActive = false;
        hls.release();
        if (reportStopped) server.playbackInfo(0f, -1f, 0f, false);
        routeScreen();
        changed();
    }

    private final HlsPlayer.Listener playerListener = new HlsPlayer.Listener() {
        @Override public void onPlaybackInfo(float pos, float dur, float rate, boolean ready) {
            server.playbackInfo(pos, dur, rate, ready);
            if (videoActive) updateMediaSession();
        }
        @Override public void onVideoSize(int w, int h) {
            videoW = w;
            videoH = h;
            told.run();
        }
        @Override public void onEnded(boolean error) {
            if (!videoActive) return;
            videoActive = false;
            videoFailed = error;
            server.playbackInfo(0f, -1f, 0f, false);
            routeScreen();
            changed();
        }
        @Override public void onStateChanged() {
            told.run();
        }
    };

    HlsPlayer player() {
        return hls;
    }

    // ------------------------------------------------------------------ session

    /** A phone shows its screen, a video or plays music here. */
    boolean active() {
        return mirroring || audioOnly || videoActive;
    }

    /** BACK on the receiver screen: end the session for every sender. */
    void userStop() {
        Log.i(TAG, "stopped on the projector");
        if (pin != null) pinDismissedAt = SystemClock.elapsedRealtime();
        endVideo(true);
        server.disconnectAll();
        end(false);
    }

    /** Clears everything about the current session (sender gone, server restart or stop). */
    void end(boolean serverGoing) {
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
        changed();
    }

    private void clearTrack() {
        track = null;
        cover = null;
        progress.clear();
        updateMediaSession();
    }

    private void changed() {
        boolean active = active();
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
        told.run();
    }

    private void launchUi() {
        try {
            c.startActivity(new Intent(c, MirrorActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP));
        } catch (Throwable t) {
            Log.w(TAG, "cannot show the receiver screen: " + t);
        }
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

    /** A new server runs: the picture is its. */
    void serverThere() { routeScreen(); }

    /** A server has ended and holds no screen any more. */
    void serverGone(long handle) {
        screen.gone(handle);
        routeScreen();
    }

    // ------------------------------------------------------------------ media keys

    private final MediaSession.Callback mediaKeys = new MediaSession.Callback() {
        @Override public void onPlay() { togglePlay(true); }
        @Override public void onPause() { togglePlay(false); }
        @Override public void onSkipToNext() { if (audioOnly) dacp.next(); }
        @Override public void onSkipToPrevious() { if (audioOnly) dacp.previous(); }
        @Override public void onFastForward() { if (videoActive) hls.seekBy(10_000); }
        @Override public void onRewind() { if (videoActive) hls.seekBy(-10_000); }
        @Override public void onStop() { if (active()) userStop(); }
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
            told.run();
        }
    }

    Dacp dacp() {
        return dacp;
    }
}
