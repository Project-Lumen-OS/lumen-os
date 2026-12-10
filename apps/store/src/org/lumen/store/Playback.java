// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

import android.content.Context;
import android.media.AudioManager;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;

/** "Is the user watching or listening right now?" (from the earlier private store app): automatic work waits while true. */
final class Playback {
    private Playback() {}

    static boolean active(Context c) {
        try {
            MediaSessionManager m = c.getSystemService(MediaSessionManager.class);
            for (MediaController mc : m.getActiveSessions(null)) {
                PlaybackState st = mc.getPlaybackState();
                if (st != null && (st.getState() == PlaybackState.STATE_PLAYING || st.getState() == PlaybackState.STATE_BUFFERING
                        || st.getState() == PlaybackState.STATE_PAUSED)) {
                    return true;
                }
            }
        } catch (SecurityException e) {
            // no MEDIA_CONTENT_CONTROL: the audio check below
        }
        AudioManager am = c.getSystemService(AudioManager.class);
        return am != null && am.isMusicActive();
    }
}
