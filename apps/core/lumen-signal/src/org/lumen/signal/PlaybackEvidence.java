// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.signal;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.media.AudioAttributes;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.util.Log;

import java.util.List;

/**
 * Whether a VIDEO plays right now: the evidence {@link LocalVideo} needs before it shows a video rate. The vendor's
 * frame rate read keeps answering a valid rate after a film was paused or left, so the evidence must be positive,
 * about video, and about the playback on screen, never "some media plays somewhere":
 * <ul>
 *   <li>the app in front (the task list's top activity, as {@link HomeScreen} reads it) has a media session in the
 *       PLAYING state (not paused, buffering or stopped). A session or a player of any other app (background music) is
 *       no evidence for the film in front, and Home in front is none;</li>
 *   <li>that session is video: its audio attributes say a film (content type MOVIE) or the app is a video app
 *       ({@code ApplicationInfo.CATEGORY_VIDEO}) or it offers fast forward or rewind (a player of films, as the
 *       AirPlay receiver and Lumen Play do). Content type MUSIC or an audio app is never video, whatever it offers. A
 *       session that says nothing of the three is not video: unknown;</li>
 *   <li>the answer names the playback ({@code package/session}), so a pause and a resume, another session or another
 *       app starts a new run in {@link LocalVideo};</li>
 *   <li>started media players of any app (the audio manager's list, no package, no video) are not evidence.</li>
 * </ul>
 * Public APIs only (MediaSessionManager for the privileged callers, the task list, PackageManager); no vendor call.
 * A source that cannot be read (no permission, a service error) says "no playback", so a doubt never turns into a
 * rate. Main thread, called every tick of the panel (500 ms) while the apps are on screen.
 */
final class PlaybackEvidence {
    /** The panel's log tag (SignalPanel.TAG), a literal here so the class compiles alone for the Robolectric tests. */
    private static final String TAG = "LumenSignal";

    private PlaybackEvidence() {}

    /** A video plays in the app in front now. */
    static boolean playing(Context c) { return current(c) != null; }

    /** The playback ({@code package/session}) of the video that plays in the app in front now, null = none. */
    static String current(Context c) {
        ComponentName top = HomeScreen.top(c);
        if (top == null) return null;
        String front = top.getPackageName();
        try {
            MediaSessionManager msm = c.getSystemService(MediaSessionManager.class);
            List<MediaController> sessions = msm == null ? null : msm.getActiveSessions(null);
            if (sessions == null) return null;
            for (MediaController mc : sessions) {
                if (!front.equals(mc.getPackageName())) continue;
                PlaybackState st = mc.getPlaybackState();
                if (st != null && st.getState() == PlaybackState.STATE_PLAYING && video(c, mc, st)) {
                    return front + "/" + mc.getSessionToken().hashCode();
                }
            }
        } catch (Throwable t) {
            Log.d(TAG, "media sessions: " + t);
        }
        return null;
    }

    /** The playing session of the app in front is a video, not music: see the class comment. */
    private static boolean video(Context c, MediaController mc, PlaybackState st) {
        int type = contentType(mc);
        int category = category(c, mc.getPackageName());
        if (type == AudioAttributes.CONTENT_TYPE_MUSIC || category == ApplicationInfo.CATEGORY_AUDIO) return false;
        if (type == AudioAttributes.CONTENT_TYPE_MOVIE || category == ApplicationInfo.CATEGORY_VIDEO) return true;
        return (st.getActions() & (PlaybackState.ACTION_FAST_FORWARD | PlaybackState.ACTION_REWIND)) != 0;
    }

    private static int contentType(MediaController mc) {
        try {
            MediaController.PlaybackInfo info = mc.getPlaybackInfo();
            AudioAttributes a = info == null ? null : info.getAudioAttributes();
            return a == null ? AudioAttributes.CONTENT_TYPE_UNKNOWN : a.getContentType();
        } catch (Throwable t) {
            Log.d(TAG, "playback info: " + t);
            return AudioAttributes.CONTENT_TYPE_UNKNOWN;
        }
    }

    private static int category(Context c, String pkg) {
        try {
            return c.getPackageManager().getApplicationInfo(pkg, 0).category;
        } catch (Throwable t) {
            Log.d(TAG, "category of " + pkg + ": " + t);
            return ApplicationInfo.CATEGORY_UNDEFINED;
        }
    }
}
