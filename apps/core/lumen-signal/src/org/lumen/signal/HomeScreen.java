// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.signal;

import android.app.ActivityManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;

import java.util.List;

/**
 * Whether the home screen is the activity in front (Lumen Home or any launcher set as home): there BACK has nothing
 * to go back to, so a developer card on screen takes it (OkHold, CardHold). Reads the task list (REAL_GET_TASKS, which
 * every projector app holds through the platform signature: every app's task, not only ours). Any thread.
 */
final class HomeScreen {
    private HomeScreen() {}

    static boolean inFront(Context c) {
        ComponentName top = top(c);
        if (top == null) return false;
        try {
            return top.equals(home(c));
        } catch (Throwable e) {
            return false;
        }
    }

    /** The activity in front (the task list's top), null when the list cannot be read or is empty. */
    @SuppressWarnings("deprecation")
    static ComponentName top(Context c) {
        if (c == null) return null;
        try {
            List<ActivityManager.RunningTaskInfo> t = c.getSystemService(ActivityManager.class).getRunningTasks(1);
            return t == null || t.isEmpty() ? null : t.get(0).topActivity;
        } catch (Throwable e) {
            return null;
        }
    }

    /** The default home activity; an activity-alias runs as its target, the class the task list reports. */
    private static ComponentName home(Context c) {
        ResolveInfo ri = c.getPackageManager().resolveActivity(
                new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY);
        if (ri == null || ri.activityInfo == null) return null;
        String cls = ri.activityInfo.targetActivity != null ? ri.activityInfo.targetActivity : ri.activityInfo.name;
        return new ComponentName(ri.activityInfo.packageName, cls);
    }
}
