// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.SystemClock;
import android.util.Log;
import android.view.KeyEvent;

import org.lumen.projector.Ui;

import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * The silence of a standby with the light off, while Android stays awake: every player paused, the sound muted and the audio
 * focus held from {@link #begin} to {@link #end}. What is muted here is marked first ({@link PowerMarks}), so that an app that
 * starts again, or the next boot, gives the sound back; a mute of the user stays. The mute comes when the mark is on the disk, some
 * milliseconds into the standby, and the standby does not wait for it. Without the mark nothing is muted: the players are paused all the same,
 * and only one that starts again by itself can be heard until it is paused too.
 *
 * <p>With a soundbar on HDMI ARC or eARC it is the master mute: AudioService forwards a mute of STREAM_MUSIC to the audio
 * system over CEC as a mute toggle, which could leave a soundbar muted or unmute one that the user muted. The master mute
 * sends no CEC at all and silences every output, ARC included. Main thread.
 */
final class QuietSession {
    private static final String TAG = "LumenStandby";
    private static final String K_MUTED = "pw_music_muted", K_MASTER_MUTED = "pw_master_muted";
    /** Players that start again right after the first pause are paused once more. */
    private static final long REPAUSE_MS = 5_000;
    /** The focus is asked for again this long after a loss, and after a refusal. */
    static final long REFOCUS_MS = 1_000;
    private static final long REFOCUS_FAILED_RETRY_MS = 5_000;

    private static Context sApp;
    private static AudioManager sAudio;
    private static boolean sRunning;
    /** The marks: STREAM_MUSIC, or the master mute, was muted here and must be given back. */
    private static boolean sMuted, sMasterMuted;
    /** The mark that is on its way to the disk, null = none. */
    private static Ask sAsked;
    private static AudioFocusRequest sFocus;
    private static BroadcastReceiver sVolumeWatch;

    private static final Runnable REPAUSE = () -> pause("re-check");
    private static final Runnable REFOCUS = QuietSession::focusAgain;

    private QuietSession() { }

    /** A mute that waits for its mark. */
    private static final class Ask {
        final String key;

        Ask(String key) { this.key = key; }
    }

    /** Reads what a process before this one has muted. */
    static void install(Context app) {
        if (sApp != null) return;
        PowerMarks.install(app);
        sAudio = app.getSystemService(AudioManager.class);
        sApp = app;
        try {
            SharedPreferences p = PowerMarks.read();
            sMuted = p.getBoolean(K_MUTED, false);
            sMasterMuted = p.getBoolean(K_MASTER_MUTED, false);
        } catch (Throwable t) {
            Log.w(TAG, "mute marks: " + t);
        }
    }

    static void begin() {
        sRunning = true;
        pause("enter");
        mute();
        focus();
        Ui.main().postDelayed(REPAUSE, REPAUSE_MS);
        watchVolume();
    }

    /** Android sleeps now, or the standby ends: the focus goes back. The mute stays until {@link #unmute}. */
    static void letGo() {
        sRunning = false;
        if (sAsked != null) {                                    // nothing was muted yet: the mark goes, behind its own write
            unmark(sAsked.key);
            sAsked = null;
        }
        Ui.main().removeCallbacks(REPAUSE);
        Ui.main().removeCallbacks(REFOCUS);
        unwatchVolume();
        try {
            if (sAudio != null && sFocus != null) sAudio.abandonAudioFocusRequest(sFocus);
        } catch (Throwable t) {
            Log.w(TAG, "abandon focus: " + t);
        }
    }

    static void end(String why) {
        letGo();
        unmute(why);
    }

    /**
     * Pauses every playing media session (MEDIA_CONTENT_CONTROL) and, if audio still plays, sends MEDIA_PAUSE: all that an app
     * without that permission has, as on the Play 6.
     */
    static void pause(String why) {
        int paused = 0;
        try {
            MediaSessionManager msm = sApp.getSystemService(MediaSessionManager.class);
            List<MediaController> list = msm == null ? null : msm.getActiveSessions(null);
            if (list != null) for (MediaController c : list) if (pause(c, why)) paused++;
        } catch (Throwable t) {
            Log.w(TAG, "media sessions: " + t);
        }
        try {
            if (sAudio != null && sAudio.isMusicActive()) {
                long t = SystemClock.uptimeMillis();
                sAudio.dispatchMediaKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PAUSE, 0));
                sAudio.dispatchMediaKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PAUSE, 0));
                Log.i(TAG, "media (" + why + "): audio still active after " + paused + " pause(s): MEDIA_PAUSE sent");
            }
        } catch (Throwable t) {
            Log.w(TAG, "media key: " + t);
        }
    }

    private static boolean pause(MediaController c, String why) {
        try {
            PlaybackState s = c.getPlaybackState();
            switch (s == null ? PlaybackState.STATE_NONE : s.getState()) {
                case PlaybackState.STATE_PLAYING:
                case PlaybackState.STATE_BUFFERING:
                case PlaybackState.STATE_FAST_FORWARDING:
                case PlaybackState.STATE_REWINDING:
                case PlaybackState.STATE_CONNECTING:
                    c.getTransportControls().pause();
                    Log.i(TAG, "media (" + why + "): paused " + c.getPackageName());
                    return true;
                default:
                    return false;
            }
        } catch (Throwable t) {
            Log.w(TAG, "pause " + c.getPackageName() + ": " + t);
            return false;
        }
    }

    // ------------------------------------------------------------------ mute

    /** Muted again also when the mute is ours already: something may have undone it while the app was away. */
    private static void mute() {
        if (sAudio == null) return;
        try {
            for (AudioDeviceInfo d : sAudio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
                if (d.getType() == AudioDeviceInfo.TYPE_HDMI_ARC || d.getType() == AudioDeviceInfo.TYPE_HDMI_EARC) {
                    muteMaster();
                    return;
                }
            }
            if (!sMuted && sAudio.isStreamMute(AudioManager.STREAM_MUSIC)) {
                Log.i(TAG, "music already muted (not by standby): left as it is");
                return;
            }
            if (sMuted) muteMusic();
            else markFirst(K_MUTED, () -> {
                if (sAudio.isStreamMute(AudioManager.STREAM_MUSIC)) return false;
                sMuted = true;
                muteMusic();
                return true;
            });
        } catch (Throwable t) {
            Log.w(TAG, "mute: " + t);
        }
    }

    private static void muteMusic() {
        sAudio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, 0);
        Log.i(TAG, "music muted for standby");
    }

    private static void muteMaster() {
        if (!sMasterMuted && sAudio.isMasterMute()) {
            Log.i(TAG, "HDMI ARC/eARC output: master mute already set (not by standby): left as it is");
            return;
        }
        if (sMasterMuted) setMasterMute();
        else markFirst(K_MASTER_MUTED, () -> {
            if (sAudio.isMasterMute()) return false;
            sMasterMuted = true;
            setMasterMute();
            return true;
        });
    }

    private static void setMasterMute() {
        sAudio.setMasterMute(true, 0);
        Log.i(TAG, "HDMI ARC/eARC output: master mute for standby (no CEC toggle)");
    }

    /**
     * {@code mute} once its mark is on the disk, if the standby still runs then: whoever dies in between has not muted for good. It says
     * false when there is nothing to mute any more.
     */
    private static void markFirst(String key, BooleanSupplier mute) {
        final Ask mine = new Ask(key);
        sAsked = mine;
        PowerMarks.write(e -> e.putBoolean(key, true), kept -> {
            if (sAsked != mine) return;
            sAsked = null;
            if (!kept) Log.w(TAG, "the mark of the mute is not on the disk: not muted, the players are only paused");
            try {
                if (kept && mute.getAsBoolean()) return;
            } catch (Throwable t) {
                Log.w(TAG, "mute: " + t);
                if (key.equals(K_MUTED) ? sMuted : sMasterMuted) return;         // it may be muted all the same
            }
            unmark(key);
        });
    }

    private static void unmark(String key) { PowerMarks.write(e -> e.putBoolean(key, false)); }

    /** Gives back what was muted here, also by a process before this one. What does not succeed is owed to the end of the next standby or the next start. */
    static void unmute(String why) {
        if (sAudio == null) return;
        if (sMasterMuted) {
            try {
                sAudio.setMasterMute(false, 0);
                sMasterMuted = false;
                unmark(K_MASTER_MUTED);
                Log.i(TAG, "master mute off (" + why + ")");
            } catch (Throwable t) {
                Log.w(TAG, "master unmute: " + t);
            }
        }
        if (!sMuted) return;
        try {
            sAudio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0);
            sMuted = false;
            unmark(K_MUTED);
            Log.i(TAG, "music unmuted (" + why + ")");
        } catch (Throwable t) {
            Log.w(TAG, "unmute: " + t);
        }
    }

    /**
     * A volume key (TV routing: straight to AudioService, ADJUST_RAISE unmutes) or an app that undoes the mute: it is set again
     * at once while it is ours.
     */
    private static void watchVolume() {
        if (sVolumeWatch != null) return;
        BroadcastReceiver r = new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
                try {
                    if (sVolumeWatch == this && sRunning && sAudio != null) muteAgain(i);
                } catch (Throwable t) {
                    Log.w(TAG, "volume watch: " + t);
                }
            }
        };
        try {
            IntentFilter f = new IntentFilter("android.media.STREAM_MUTE_CHANGED_ACTION");
            f.addAction("android.media.VOLUME_CHANGED_ACTION");
            f.addAction(AudioManager.MASTER_MUTE_CHANGED_ACTION);
            sApp.registerReceiver(r, f, Context.RECEIVER_EXPORTED);
            sVolumeWatch = r;
        } catch (Throwable t) {
            Log.w(TAG, "volume watch register: " + t);
        }
    }

    private static void muteAgain(Intent i) {
        if (AudioManager.MASTER_MUTE_CHANGED_ACTION.equals(i.getAction())) {
            if (!sMasterMuted || sAudio.isMasterMute()) return;
            Log.w(TAG, "master mute undone during standby: set again");
            sAudio.setMasterMute(true, 0);
            return;
        }
        if (!sMuted || i.getIntExtra("android.media.EXTRA_VOLUME_STREAM_TYPE", -1) != AudioManager.STREAM_MUSIC) return;
        if (sAudio.isStreamMute(AudioManager.STREAM_MUSIC)) return;
        Log.w(TAG, "music unmuted during standby (" + i.getAction() + "): muted again");
        sAudio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, 0);
    }

    private static void unwatchVolume() {
        BroadcastReceiver r = sVolumeWatch;
        sVolumeWatch = null;
        if (r == null) return;
        try {
            sApp.unregisterReceiver(r);
        } catch (Throwable t) {
            Log.w(TAG, "volume watch unregister: " + t);
        }
    }

    // ------------------------------------------------------------------ audio focus

    /** False only when the request was refused. */
    private static boolean focus() {
        try {
            if (sAudio == null) return true;
            if (sFocus == null) {
                sFocus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                        .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                                .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build())
                        .setWillPauseWhenDucked(false)
                        .setOnAudioFocusChangeListener(QuietSession::onFocusChange, Ui.main())
                        .build();
            }
            int r = sAudio.requestAudioFocus(sFocus);
            Log.i(TAG, "audio focus GAIN -> " + r);
            return r != AudioManager.AUDIOFOCUS_REQUEST_FAILED;
        } catch (Throwable t) {
            Log.w(TAG, "audio focus: " + t);
            return true;
        }
    }

    private static void focusAgain() {
        if (!focus()) Ui.main().postDelayed(REFOCUS, REFOCUS_FAILED_RETRY_MS);
    }

    /**
     * Another player took the focus (AirPlay, Spotify Connect, a cast, an HDMI viewer): it is paused, and the focus is taken
     * back a moment later, so that it hears of its loss too (AirPlay then ends its session).
     */
    private static void onFocusChange(int change) {
        Log.i(TAG, "audio focus change " + change);
        if (!sRunning || change != AudioManager.AUDIOFOCUS_LOSS && change != AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) return;
        pause("focus lost");
        Ui.main().removeCallbacks(REFOCUS);
        Ui.main().postDelayed(REFOCUS, REFOCUS_MS);
    }
}
