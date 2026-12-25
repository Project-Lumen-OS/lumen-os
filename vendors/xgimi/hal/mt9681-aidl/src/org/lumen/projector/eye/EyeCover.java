// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.eye;

import android.app.ActivityManager;
import android.content.ComponentName;
import android.content.Context;
import android.util.Log;

import org.lumen.projector.model.Unit;

import java.util.ArrayList;
import java.util.List;

/**
 * The one rule about LumenEyeGuard's windows, the black cover and the window for somebody near the lens: while one of them is in
 * front only the eye card ({@link EyeCardActivity}) opens, and while nobody can say what is in front nothing does. Every key,
 * request, page and layer of this app asks here before it shows something.
 *
 * <p>The windows of this app are translucent and lie over whatever they were opened on. So a window of ours is looked through:
 * what counts is the first app under them. Without that the eye card itself, or a page that asks while it starts, would pass for
 * an app in front and open the way over the cover.
 */
public final class EyeCover {
    /** LumenEyeGuard. */
    public static final String GUARD = "org.lumen.x50.eyeguard";
    /** More tasks than this app has screens. */
    private static final int TASKS = 20;

    public enum Front {
        /** Nobody can say what is in front: nothing opens. */
        UNKNOWN,
        /** A window of LumenEyeGuard: only the eye card opens. */
        COVER,
        /** Any other app. */
        OPEN
    }

    private EyeCover() {}

    /** {@code tops}: the packages on top of the running tasks, the front one first, null for one that cannot be read. */
    public static Front of(List<String> tops, String own) {
        if (tops == null || tops.isEmpty()) return Front.UNKNOWN;
        for (String top : tops) {
            if (top == null || top.isEmpty()) return Front.UNKNOWN;
            if (!top.equals(own)) return GUARD.equals(top) ? Front.COVER : Front.OPEN;
        }
        return Front.UNKNOWN;                                    // nobody says what is under ours
    }

    public static Front front(Context c) { return of(tops(c), c.getPackageName()); }

    /** Nothing may open or listen now (Family.eyeCovered: the recent apps, the voice assistant). */
    public static boolean covered(Context c) { return front(c) != Front.OPEN; }

    /** {@code what} may open over the app in front; else the log says why not. */
    public static boolean allows(Context c, String what) {
        Front f = front(c);
        if (f == Front.OPEN) return true;
        Log.i(Unit.TAG, what + (f == Front.COVER ? ": the eye protection is in front, not opened" : ": the app in front is unknown, not opened"));
        return false;
    }

    /** For the layers over a game (CoverLayers): the cover is up, null when unknown. */
    public static Boolean up(Front f) { return f == Front.UNKNOWN ? null : f == Front.COVER; }

    /** The packages of the running tasks, the front one first (REAL_GET_TASKS; the app is android.uid.system); null when unreadable. */
    public static List<String> tops(Context c) {
        try {
            List<String> out = new ArrayList<>();
            for (ActivityManager.RunningTaskInfo t : c.getSystemService(ActivityManager.class).getRunningTasks(TASKS)) {
                ComponentName top = t.topActivity;
                out.add(top == null ? null : top.getPackageName());
            }
            return out;
        } catch (RuntimeException e) {
            Log.w(Unit.TAG, "running tasks: " + e);
            return null;
        }
    }
}
