// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.voice;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.SystemClock;

import java.util.List;

/**
 * What another app plays now, by its media session: its name, and a jump in it. The right to see the sessions (MEDIA_CONTENT_CONTROL) is not in
 * every projector app: one that asked for it anew could not come to older images through the Store. Without it there is no name, and a jump is the key of a remote.
 */
final class Playback {
    private Playback() {}

    static boolean visible(Context c) { return c.checkSelfPermission(Manifest.permission.MEDIA_CONTENT_CONTROL) == PackageManager.PERMISSION_GRANTED; }

    /** The session that plays, else the first one that is paused; null for none. */
    private static MediaController current(Context c) {
        MediaSessionManager m = c.getSystemService(MediaSessionManager.class);
        List<MediaController> all = m == null || !visible(c) ? List.of() : m.getActiveSessions(null);
        MediaController paused = null;
        for (MediaController s : all) {
            PlaybackState p = s.getPlaybackState();
            if (p == null) continue;
            if (p.getState() == PlaybackState.STATE_PLAYING || p.getState() == PlaybackState.STATE_BUFFERING) return s;
            if (paused == null && p.getState() == PlaybackState.STATE_PAUSED) paused = s;
        }
        return paused;
    }

    /** "Title · Artist", null when nothing plays that has a name. */
    static String title(Context c) {
        MediaController s = current(c);
        MediaMetadata m = s == null ? null : s.getMetadata();
        if (m == null) return null;
        String title = first(m, MediaMetadata.METADATA_KEY_DISPLAY_TITLE, MediaMetadata.METADATA_KEY_TITLE);
        String by = first(m, MediaMetadata.METADATA_KEY_ARTIST, MediaMetadata.METADATA_KEY_ALBUM_ARTIST, MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE);
        return title == null ? null : by == null || by.equals(title) ? title : title + " \u00b7 " + by;
    }

    private static String first(MediaMetadata m, String... keys) {
        for (String k : keys) {
            CharSequence v = m.getText(k);
            if (v != null && !v.toString().isBlank()) return v.toString().trim();
        }
        return null;
    }

    /** Goes {@code seconds} on, or back below 0. False: nothing plays that can do it. */
    static boolean jump(Context c, int seconds) {
        MediaController s = current(c);
        PlaybackState p = s == null ? null : s.getPlaybackState();
        if (p == null || (p.getActions() & PlaybackState.ACTION_SEEK_TO) == 0 || p.getPosition() < 0) return false;
        long at = p.getPosition();
        if (p.getState() == PlaybackState.STATE_PLAYING && p.getLastPositionUpdateTime() > 0) {
            at += (long) ((SystemClock.elapsedRealtime() - p.getLastPositionUpdateTime()) * p.getPlaybackSpeed());
        }
        MediaMetadata m = s.getMetadata();
        long end = m == null ? 0 : m.getLong(MediaMetadata.METADATA_KEY_DURATION);
        long to = Math.max(0, at + seconds * 1000L);
        s.getTransportControls().seekTo(end > 0 ? Math.min(to, Math.max(0, end - 1000)) : to);
        return true;
    }
}
