// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.ActivityManager;
import android.app.Application;
import android.content.ComponentName;
import android.content.Intent;

import java.util.ArrayList;
import java.util.List;

import org.lumen.projector.model.Unit;
import org.lumen.projector.panel.ProjectorMenu;
import org.lumen.projector.ui.ActivityPanelHost;
import org.lumen.testkit.NamedResources;
import org.robolectric.shadows.ShadowSystemProperties;
import org.robolectric.util.ReflectionHelpers;

/** What is on the screen of an X50 in a test, and what the projector app starts there. */
public final class Screen {
    public static final String GUARD = "org.lumen.x50.eyeguard", HOME = "org.lumen.home", INSTALLER = "org.lumen.dsuinstall";

    private Screen() {}

    /** A process of the app on it that just started. */
    public static void ofX50() {
        NamedResources.use(R.class);
        ShadowSystemProperties.override("ro.lumen.device", "g0111");
        ShadowSystemProperties.override("ro.boot.xgimi.modelname", "G0111");
        assertThat(Unit.known()).isTrue();
        // the process keeps its windows and its menu, and with them the application of its first test
        ReflectionHelpers.setStaticField(ActivityPanelHost.class, "sInstance", null);
        for (String kept : new String[] {"sMenu", "sStore"}) ReflectionHelpers.setStaticField(ProjectorMenu.class, kept, null);
    }

    /** The apps, the front one first; null for one that Android does not name. */
    public static void show(Application app, String... packages) {
        List<ActivityManager.RunningTaskInfo> tasks = new ArrayList<>();
        for (String p : packages) {
            ActivityManager.RunningTaskInfo t = new ActivityManager.RunningTaskInfo();
            t.topActivity = p == null ? null : new ComponentName(p, p + ".Main");
            tasks.add(t);
        }
        shadowOf(app.getSystemService(ActivityManager.class)).setTasks(tasks);
    }

    /** What was started since the last call: the class names, or the action where no class is named. */
    public static List<String> started(Application app) {
        List<String> out = new ArrayList<>();
        for (Intent i; (i = shadowOf(app).getNextStartedActivity()) != null; ) {
            out.add(i.getComponent() == null ? i.getAction() : i.getComponent().getClassName().replaceAll(".*\\.", ""));
        }
        return out;
    }
}
