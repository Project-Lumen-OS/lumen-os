// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.audio;

import android.content.Context;
import android.content.pm.PackageManager;
import android.media.AudioAttributes;
import android.media.AudioPlaybackConfiguration;
import android.os.SystemClock;
import android.util.Log;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Which apps play sound now and since when: a change of the sound mutes the amplifier for a moment, and music that goes on must not hear it. */
final class PlayingApps {
    private static final String TAG = "LumenAiSound";

    private final Context app;
    /** STARTED media players: player id -> {uid, start (elapsedRealtime), content type}. */
    private final Map<Integer, long[]> started = new ConcurrentHashMap<>();

    PlayingApps(Context app) { this.app = app; }

    /** Engine thread: the STARTED media players with their start time. */
    void update(List<AudioPlaybackConfiguration> configs, boolean initial) {
        Set<Integer> seen = new HashSet<>();
        long now = SystemClock.elapsedRealtime();
        if (configs != null) {
            for (AudioPlaybackConfiguration c : configs) {
                try {
                    if (c.getPlayerState() != AudioPlaybackConfiguration.PLAYER_STATE_STARTED) continue;
                    AudioAttributes aa = c.getAudioAttributes();
                    if (aa == null || aa.getUsage() != AudioAttributes.USAGE_MEDIA) continue;
                    int id = c.getPlayerInterfaceId();
                    seen.add(id);
                    long[] p = started.get(id);
                    if (p == null) started.put(id, new long[]{c.getClientUid(), initial ? Long.MIN_VALUE : now, aa.getContentType()});
                    else p[2] = aa.getContentType();
                } catch (Throwable t) {
                    Log.d(TAG, "player: " + t);
                }
            }
        }
        started.keySet().retainAll(seen);
    }

    /**
     * True when a media player that started before the foreground change is still playing and no
     * player of the foreground app (or, with an unknown uid, none newer than the change) plays.
     */
    boolean holdsBack(String fgPkg, long since) {
        int fgUid = uidOf(fgPkg);
        boolean old = false, fresh = false;
        for (long[] p : started.values()) {
            long uid = p[0];
            if (uid >= 0 && fgUid >= 0) {
                if (uid == fgUid) fresh = true;
                else if (p[1] < since) old = true;
            } else if (p[1] < since) {
                old = true;
            } else {
                fresh = true;
            }
        }
        return old && !fresh;
    }

    private int uidOf(String pkg) {
        try {
            return app.getPackageManager().getPackageUid(pkg, 0);
        } catch (PackageManager.NameNotFoundException e) {
            return -1;
        } catch (Throwable t) {
            return -1;
        }
    }

    /** A media player of {@code pkg} plays content of this type (AudioAttributes.CONTENT_TYPE_*). */
    boolean plays(String pkg, int contentType) {
        int uid = uidOf(pkg);
        if (uid >= 0) for (long[] p : started.values()) if (p[0] == uid && p[2] == contentType) return true;
        return false;
    }
}
