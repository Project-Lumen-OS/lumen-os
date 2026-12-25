// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.system;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.ComponentName;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;

import java.util.List;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

/** A request reaches the projector app of the image under any package name, and only that app. */
@RunWith(RobolectricTestRunner.class)
public final class ProjectorAppTest {
    private static final String PANEL = "org.lumen.projector.permission.SHOW_PANEL", SOURCE = "org.lumen.projector.permission.SHOW_SOURCE";
    private final Application app = RuntimeEnvironment.getApplication();

    /** A receiver in the manifest of an app of the image, or of one that the user installed. */
    private ComponentName receiver(String pkg, boolean ofTheImage, String action, String permission, boolean beforeUnlock) throws Exception {
        ComponentName name = new ComponentName(pkg, pkg + ".Receiver" + action.substring(action.lastIndexOf('.') + 1));
        ActivityInfo a = new ActivityInfo();
        a.packageName = pkg;
        a.name = name.getClassName();
        a.exported = true;
        a.permission = permission;
        a.directBootAware = beforeUnlock;
        a.applicationInfo = new ApplicationInfo();
        a.applicationInfo.packageName = pkg;
        a.applicationInfo.flags = ApplicationInfo.FLAG_INSTALLED | (ofTheImage ? ApplicationInfo.FLAG_SYSTEM : 0);
        shadowOf(app.getPackageManager()).addOrUpdateReceiver(a);
        shadowOf(app.getPackageManager()).addIntentFilterForReceiver(name, new IntentFilter(action));
        return name;
    }

    private Intent sent() {
        List<Intent> all = shadowOf(app).getBroadcastIntents();
        assertThat(all).hasSize(1);
        return all.get(0);
    }

    @Test
    public void aRequestGoesToTheAppThatAnswersIt() throws Exception {
        ComponentName menu = receiver("org.lumen.family.projector", true, ProjectorApp.SHOW_PANEL, PANEL, false);
        shadowOf(app).grantPermissions(PANEL);
        assertThat(ProjectorApp.show(app, "settings.hdmi")).isTrue();
        assertThat(sent().getComponent()).isEqualTo(menu);
        assertThat(sent().getStringExtra("section")).isEqualTo("settings.hdmi");
    }

    @Test
    public void theQuickMenuHasNoPlace() throws Exception {
        receiver("org.lumen.projector", true, ProjectorApp.SHOW_PANEL, PANEL, true);
        shadowOf(app).grantPermissions(PANEL);
        assertThat(ProjectorApp.show(app, null)).isTrue();
        assertThat(sent().hasExtra("section")).isFalse();
    }

    @Test
    public void anAppThatTheUserInstalledIsNeverAsked() throws Exception {
        receiver("com.example.projector", false, ProjectorApp.SHOW_SOURCE, null, true);
        assertThat(ProjectorApp.answers(app, ProjectorApp.SHOW_SOURCE)).isFalse();
        assertThat(ProjectorApp.source(app)).isFalse();
        ComponentName own = receiver("org.lumen.projector", true, ProjectorApp.SHOW_SOURCE, null, true);
        assertThat(ProjectorApp.source(app)).isTrue();
        assertThat(sent().getComponent()).isEqualTo(own);
    }

    @Test
    public void aProjectorAppWithoutThisRequestSaysNo() throws Exception {
        receiver("org.lumen.projector", true, ProjectorApp.SHOW_SOURCE, null, true);
        assertThat(ProjectorApp.answers(app, ProjectorApp.SHOW_PANEL)).isFalse();
        assertThat(ProjectorApp.show(app, "picture")).isFalse();
        assertThat(shadowOf(app).getBroadcastIntents()).isEmpty();
    }

    /** Android would drop the request without a word, and the caller could not show its own message instead. */
    @Test
    public void aRequestThatThisAppMayNotMakeSaysNo() throws Exception {
        receiver("org.lumen.projector", true, ProjectorApp.SHOW_SOURCE, SOURCE, true);
        assertThat(ProjectorApp.source(app)).isFalse();
        assertThat(shadowOf(app).getBroadcastIntents()).isEmpty();
    }
}
