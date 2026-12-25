// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.system;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.util.Log;

/**
 * The projector app of this image, for the other Lumen apps: a request goes to the system app that answers it. Android
 * knows which one that is, so nobody else has to know its package, the model or the image. An app that asks holds the
 * permission of the request (the projector app defines it, signature) and names {@link #SHOW_PANEL} in the queries of its
 * manifest, otherwise Android hides the projector app from it.
 */
public final class ProjectorApp {
    private static final String TAG = "LumenProjectorApp", ACTION = "org.lumen.projector.action.";

    /** Opens the menu at the place of the extra {@link #SECTION}, or the quick menu. */
    public static final String SHOW_PANEL = ACTION + "SHOW_PANEL", SECTION = "section";
    /** What the Source key does. */
    public static final String SHOW_SOURCE = ACTION + "SHOW_SOURCE";
    /** Shows the extra "title" on the card of the projector's own messages. */
    public static final String NOTIFY = ACTION + "NOTIFY";
    /** The home screen the user picked, extra "mode". */
    public static final String SET_LAUNCHER = ACTION + "SET_LAUNCHER";
    /** An update is at work, extra "busy": the projector does not go to sleep. */
    public static final String OTA_STATE = ACTION + "OTA_STATE";
    /** An HDMI input came on screen or left it, or an HDMI-CEC device did. */
    public static final String HDMI_EVENT = ACTION + "HDMI_EVENT";

    /**
     * Also before the first unlock of the user, when Android leaves out a receiver that waits for it; a user's own app
     * never counts. A projector app that the Store has updated is still a system app.
     */
    private static final int FOUND = PackageManager.MATCH_SYSTEM_ONLY | PackageManager.MATCH_DIRECT_BOOT_AWARE
            | PackageManager.MATCH_DIRECT_BOOT_UNAWARE;

    private ProjectorApp() {}

    /** Whether this image has a projector app that takes requests of {@code action}. */
    public static boolean answers(Context c, String action) {
        return receiver(c, action) != null;
    }

    /** Opens the menu at {@code place} (a section or page id, null: the quick menu); false when nobody answers. */
    public static boolean show(Context c, String place) {
        Intent i = new Intent(SHOW_PANEL);
        return send(c, place == null ? i : i.putExtra(SECTION, place));
    }

    /** The Source key's step: the next input and its card; false when nobody answers. */
    public static boolean source(Context c) {
        return send(c, new Intent(SHOW_SOURCE));
    }

    /** Sends {@code request} to the projector app; false when it has no receiver for it or does not take it from this app. */
    public static boolean send(Context c, Intent request) {
        ActivityInfo to = receiver(c, request.getAction());
        if (to == null) return false;
        try {
            if (to.permission != null && c.checkSelfPermission(to.permission) != PackageManager.PERMISSION_GRANTED) {
                Log.w(TAG, request.getAction() + ": " + to.packageName + " wants " + to.permission);
                return false;
            }
            c.sendBroadcast(request.setComponent(new ComponentName(to.packageName, to.name)).addFlags(Intent.FLAG_RECEIVER_FOREGROUND));
            return true;
        } catch (RuntimeException e) {
            Log.w(TAG, request.getAction() + ": " + e);
            return false;
        }
    }

    private static ActivityInfo receiver(Context c, String action) {
        try {
            for (ResolveInfo r : c.getPackageManager().queryBroadcastReceivers(new Intent(action), FOUND)) {
                if (r.activityInfo != null) return r.activityInfo;
            }
        } catch (RuntimeException e) {
            Log.w(TAG, action + ": " + e);
        }
        return null;
    }
}
