// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.lens;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.util.Log;

import org.lumen.projector.Ui;

/** The soundtrack of the lens mode: one track loops, the next one fades in over it, and it is silent while another app plays. Main thread. */
final class LensSound {
    private static final String TAG = LensMode.TAG;
    private static final long AUDIO_FADE_MS = 900;

    private final Context app;
    private MediaPlayer audio;
    /** The track that plays, null: none. */
    private String name;
    private AudioFocusRequest focus;
    private boolean focusLost, closed;

    LensSound(Context app) { this.app = app; }

    String track() { return name; }

    /** The other players stop, as when stock opens its app. */
    void begin() {
        try {
            AudioManager am = app.getSystemService(AudioManager.class);
            focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(media(AudioAttributes.CONTENT_TYPE_MUSIC))
                    .setOnAudioFocusChangeListener(this::onFocus, Ui.main())
                    .build();
            int r = am.requestAudioFocus(focus);
            Log.i(TAG, "audio focus: " + (r == AudioManager.AUDIOFOCUS_REQUEST_GRANTED ? "granted" : "not granted (" + r + ")"));
        } catch (Throwable t) {
            Log.w(TAG, "audio focus: " + t);
        }
    }

    /** The window is gone: silence at once, and the other players may go on. */
    void end() {
        closed = true;
        release(false);
        try {
            if (focus != null) app.getSystemService(AudioManager.class).abandonAudioFocusRequest(focus);
        } catch (Throwable t) {
            Log.w(TAG, "abandon focus: " + t);
        }
    }

    /** Another player took the focus: the soundtrack pauses until it comes back (ducking is the system's). */
    private void onFocus(int change) {
        if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) return;
        focusLost = change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT;
        Log.i(TAG, "audio focus " + change + (focusLost ? ": soundtrack paused" : ": soundtrack on"));
        try {
            if (audio == null) return;
            if (focusLost) audio.pause(); else audio.start();
        } catch (Throwable t) {
            Log.w(TAG, "focus change: " + t);
        }
    }

    static AudioAttributes media(int content) {
        return new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(content).build();
    }

    /** The soundtrack of the new item: the old one fades out, the new one loops and fades in; null = silence. */
    void play(AssetFileDescriptor afd, String track) {
        release(true);
        name = null;
        if (afd == null) return;
        MediaPlayer mp = new MediaPlayer();
        audio = mp;
        name = track;
        try {
            mp.setAudioAttributes(media(AudioAttributes.CONTENT_TYPE_MUSIC));
            mp.setDataSource(new LensContent.RangeSource(afd));
            mp.setLooping(true);
            mp.setVolume(0f, 0f);
            mp.setOnPreparedListener(m -> {
                try {
                    if (m != audio || closed) return;
                    if (!focusLost) m.start();
                    ramp(m, 0f, 1f, false);
                } catch (Throwable t) {
                    Log.w(TAG, "soundtrack start: " + t);
                }
            });
            mp.setOnErrorListener((m, what, extra) -> {
                Log.w(TAG, "soundtrack error " + what + "/" + extra);
                return true;
            });
            mp.prepareAsync();
        } catch (Throwable t) {
            Log.w(TAG, "soundtrack: " + t);
            release(false);
            name = null;
            LensStage.close(afd);
        }
    }

    private void release(boolean fadeOut) {
        MediaPlayer mp = audio;
        audio = null;
        if (mp == null) return;
        if (fadeOut && !closed) {
            ramp(mp, 1f, 0f, true);
            return;
        }
        try { mp.release(); } catch (Throwable t) { Log.w(TAG, "soundtrack release: " + t); }
    }

    /** Volume ramp of a player on the main thread; {@code release} at the end (also when the window closed). */
    private void ramp(MediaPlayer mp, float from, float to, boolean release) {
        ValueAnimator a = ValueAnimator.ofFloat(from, to);
        a.setDuration(AUDIO_FADE_MS);
        a.addUpdateListener(v -> {
            try {
                float f = (float) v.getAnimatedValue();
                mp.setVolume(f, f);
            } catch (Throwable ignored) {
                v.cancel();
            }
        });
        if (release) {
            a.addListener(new AnimatorListenerAdapter() {
                private boolean done;
                @Override public void onAnimationEnd(Animator x) { end(); }
                @Override public void onAnimationCancel(Animator x) { end(); }
                private void end() {
                    if (done) return;
                    done = true;
                    try { mp.release(); } catch (Throwable t) { Log.w(TAG, "soundtrack release: " + t); }
                }
            });
        }
        a.start();
    }
}
