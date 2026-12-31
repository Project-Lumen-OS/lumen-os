// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.content.pm;

import android.content.ComponentName;
import android.content.Intent;
import android.graphics.drawable.Drawable;

import java.util.List;

/** Host stub: the PackageManager calls of the keys package (KeysTest's FakePm answers them). */
public abstract class PackageManager {
    public static final int MATCH_SYSTEM_ONLY = 0x00100000;

    public static class NameNotFoundException extends Exception {
        public NameNotFoundException(String s) { super(s); }
    }

    public abstract List<ResolveInfo> queryIntentActivities(Intent i, int flags);

    public abstract Intent getLeanbackLaunchIntentForPackage(String pkg);

    public abstract Intent getLaunchIntentForPackage(String pkg);

    public abstract ApplicationInfo getApplicationInfo(String pkg, int flags) throws NameNotFoundException;

    public abstract ActivityInfo getActivityInfo(ComponentName c, int flags) throws NameNotFoundException;

    public abstract CharSequence getApplicationLabel(ApplicationInfo ai);

    public abstract Drawable getApplicationIcon(String pkg) throws NameNotFoundException;

    public abstract ResolveInfo resolveActivity(Intent i, int flags);
}
