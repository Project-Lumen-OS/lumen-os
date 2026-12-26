// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.home;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.util.Log;

import org.lumen.projector.Ui;
import org.lumen.system.FirstSetup;
import org.lumen.system.SetupWizard;

/**
 * A first setup that nobody would end. Until it is over the projector keeps its app keys, Source, the microphone and HOME to itself, and
 * while the wizard is on something of its end is still to do, so no image and no power cut may leave it there. The same on every
 * projector, once at each boot; it never takes a flag back.
 */
public final class FirstSetupRescue {
    private static final String TAG = "LumenLauncher";

    private FirstSetupRescue() {}

    /** After the unlock: both ways. */
    public static void atBoot(Context app) {
        if (SetupWizard.on(app)) goOn(app);
        else withoutWizard(app);
    }

    /**
     * No wizard is there to end the setup: an image without one, or one that is off although the flags are not all written. Then they are
     * written here, unless another setup app is there for it. Before the unlock too: Android keeps HOME blocked until then.
     */
    public static void withoutWizard(Context app) {
        if (SetupWizard.on(app)) return;
        Intent other = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_SETUP_WIZARD);
        if (!app.getPackageManager().queryIntentActivities(other, PackageManager.MATCH_DIRECT_BOOT_AWARE | PackageManager.MATCH_DIRECT_BOOT_UNAWARE).isEmpty()) return;
        boolean before = FirstSetup.done(app), after = SetupWizard.end(app);
        if (!before || !after) Log.i(TAG, "first setup: no setup app, marked as over: " + after);
    }

    /**
     * The end of the wizard gives the home screen its role, writes the flags, and turns the wizard off last. A power cut anywhere behind the
     * role leaves a wizard that is on and not the home screen any more, so nobody would start it: it is started here and goes on where it
     * was, with the flags or without them. While HOME leads to the wizard Android starts it by itself.
     */
    private static void goOn(Context app) {
        ResolveInfo home = app.getPackageManager().resolveActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY);
        String pkg = home == null || home.activityInfo == null ? null : home.activityInfo.packageName;
        if (SetupWizard.ACTIVITY.getPackageName().equals(pkg)) return;
        Log.w(TAG, "first setup: over: " + FirstSetup.done(app) + ", the wizard is on and HOME leads to " + pkg + ": it goes on");
        Ui.main().post(() -> {
            try {
                app.startActivity(new Intent(Intent.ACTION_MAIN).setComponent(SetupWizard.ACTIVITY).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (RuntimeException e) {
                Log.w(TAG, "first setup: the wizard does not start: " + e);          // it has ended meanwhile
            }
        });
    }
}
