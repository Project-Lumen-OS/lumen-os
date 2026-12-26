/*
 * The audio focus of a session: AirPlay yields to Google Cast and other media apps.
 * Taken out of AirPlayService, which is ported to Java from jqssun/android-airplay-server v0.0.31
 * service/AirPlayService.kt (GPL-3.0).
 *
 * Copyright (C) jqssun / android-airplay-server contributors
 * Copyright (C) 2026 Z9X project
 * SPDX-License-Identifier: GPL-3.0-only
 */
package org.lumen.airplay;

import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.os.Handler;
import android.util.Log;

import java.util.function.Consumer;

/** Main thread. */
final class SessionFocus {
    private static final String TAG = AirPlayService.TAG;

    private final AudioManager audio;
    private final AudioFocusRequest request;
    private final Consumer<Boolean> mute;
    private final Runnable lost;
    private boolean held, muted;

    /** {@code lost}: another media app took over for good. */
    SessionFocus(AudioManager audio, Handler main, Consumer<Boolean> mute, Runnable lost) {
        this.audio = audio;
        this.mute = mute;
        this.lost = lost;
        request = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                        .build())
                .setWillPauseWhenDucked(false)
                .setOnAudioFocusChangeListener(this::changed, main)
                .build();
    }

    void take() {
        if (held) return;
        held = audio.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
        if (!held) Log.w(TAG, "audio focus not granted");
        mute(false);   // a new session always starts audible
    }

    /** Keeps a focus-loss mute until the next session, so a yielding session goes quiet at once. */
    void give() {
        audio.abandonAudioFocusRequest(request);
        held = false;
    }

    private void changed(int change) {
        switch (change) {
            case AudioManager.AUDIOFOCUS_LOSS:
                // another media app (e.g. a Google Cast session) took over: AirPlay yields
                Log.i(TAG, "audio focus lost, ending the AirPlay session");
                held = false;
                mute(true);
                lost.run();
                break;
            case AudioManager.AUDIOFOCUS_LOSS_TRANSIENT:
                mute(true);
                break;
            case AudioManager.AUDIOFOCUS_GAIN:
                held = true;
                mute(false);
                break;
            default:
                break;   // ducking: keep playing at the sender's volume
        }
    }

    private void mute(boolean on) {
        if (muted == on) return;
        muted = on;
        mute.accept(on);
    }
}
