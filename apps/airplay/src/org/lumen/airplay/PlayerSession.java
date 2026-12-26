/*
 * The MediaSession of the receiver: what plays, for Android, and the media keys of the projector's remote.
 * Taken out of AirPlayService, which is ported to Java from jqssun/android-airplay-server v0.0.31
 * service/AirPlayService.kt (GPL-3.0).
 *
 * Copyright (C) jqssun / android-airplay-server contributors
 * Copyright (C) 2026 Z9X project
 * SPDX-License-Identifier: GPL-3.0-only
 */
package org.lumen.airplay;

import android.content.Context;
import android.graphics.Bitmap;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.SystemClock;

/** Mirroring has none: its picture and its sound belong to the phone. Main thread. */
final class PlayerSession {
    private static final long KEYS = PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_PAUSE | PlaybackState.ACTION_STOP;

    private final MediaSession session;

    PlayerSession(Context c, Handler main, MediaSession.Callback keys) {
        session = new MediaSession(c, "LumenAirPlay");
        session.setCallback(keys, main);
    }

    void none() {
        if (session.isActive()) session.setActive(false);
    }

    /** "AirPlay video". */
    void video(HlsPlayer p) {
        session.setMetadata(null);
        tell(KEYS | PlaybackState.ACTION_FAST_FORWARD | PlaybackState.ACTION_REWIND, p.playing(), p.positionMs());
    }

    void music(Dmap.Track track, Bitmap cover, AudioProgress p) {
        MediaMetadata.Builder m = new MediaMetadata.Builder();
        if (track != null) {
            m.putString(MediaMetadata.METADATA_KEY_TITLE, track.title);
            m.putString(MediaMetadata.METADATA_KEY_ARTIST, track.artist);
            m.putString(MediaMetadata.METADATA_KEY_ALBUM, track.album);
        }
        if (p.durationMs() > 0) m.putLong(MediaMetadata.METADATA_KEY_DURATION, p.durationMs());
        if (cover != null) m.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, cover);
        session.setMetadata(m.build());
        tell(KEYS | PlaybackState.ACTION_SKIP_TO_NEXT | PlaybackState.ACTION_SKIP_TO_PREVIOUS, p.playing(), p.positionMs(SystemClock.elapsedRealtime()));
    }

    private void tell(long keys, boolean playing, long positionMs) {
        session.setPlaybackState(new PlaybackState.Builder().setActions(keys)
                .setState(playing ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED, positionMs, playing ? 1f : 0f, SystemClock.elapsedRealtime())
                .build());
        if (!session.isActive()) session.setActive(true);
    }

    void release() { session.release(); }
}
