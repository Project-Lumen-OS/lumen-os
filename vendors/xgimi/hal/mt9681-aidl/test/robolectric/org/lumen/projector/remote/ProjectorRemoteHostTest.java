// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.remote;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.ActivityManager;
import android.app.Application;
import android.content.ComponentName;
import android.content.Intent;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.projector.SafeHandler;
import org.lumen.projector.ak.AkScreen;
import org.lumen.projector.cec.HdmiWake;
import org.lumen.projector.setup.SetupState;
import org.lumen.remote.RemoteHost;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

/** When the reminder of the remote and its battery notice may lie over the picture, and who hears of one that comes or goes; on the app of the MT9681 family. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public final class ProjectorRemoteHostTest {
    private final Application app = RuntimeEnvironment.getApplication();
    private final RemoteHost host = new ProjectorRemoteHost();

    @Before public void aFilm() {
        front("org.example.film");
        // each test begins at the same uptime again, so a key that an earlier one has pressed in this JVM would lie in the future
        ReflectionHelpers.setStaticField(HdmiWake.class, "sKeyAt", -1L);
    }

    @After public void nothingRuns() {
        ReflectionHelpers.setStaticField(AkScreen.class, "sShown", false);
        HdmiWake.onDark();
    }

    private void front(String pkg) {
        ActivityManager.RunningTaskInfo t = new ActivityManager.RunningTaskInfo();
        t.topActivity = pkg == null ? null : new ComponentName(pkg, pkg + ".Main");
        shadowOf(app.getSystemService(ActivityManager.class)).setTasks(Arrays.asList(t));
    }

    private int gate(boolean bonded) { return host.promptGate(app, bonded); }

    /** Whoever turned the projector on with a console may have no remote in reach. */
    @Test public void aWakeByAnHdmiDeviceAsksForNoRemote() {
        HdmiWake.onDark();
        assertThat(gate(true)).isEqualTo(RemoteHost.FREE);
        ReflectionHelpers.callStaticMethod(HdmiWake.class, "by", ClassParameter.from(String.class, "PS5"));
        assertThat(gate(true)).isEqualTo(RemoteHost.SKIP);
        assertThat(gate(false)).isEqualTo(RemoteHost.FREE);
        HdmiWake.onDark();
        assertThat(gate(true)).isEqualTo(RemoteHost.FREE);
    }

    /** Every window of this app lies above the cover of that family, which is an activity of another one. */
    @Test public void nothingComesOverTheEyeProtection() {
        for (String over : new String[] {"org.lumen.x50.eyeguard", null}) {              // null: Android does not say what is in front
            front(over);
            assertThat(gate(true)).isEqualTo(RemoteHost.LATER);
            assertThat(gate(false)).isEqualTo(RemoteHost.LATER);
        }
    }

    @Test public void nothingComesOverThePatternOfAnAutoKeystone() {
        ReflectionHelpers.setStaticField(AkScreen.class, "sShown", true);
        assertThat(gate(true)).isEqualTo(RemoteHost.LATER);
        assertThat(gate(false)).isEqualTo(RemoteHost.LATER);
    }

    @Test public void lumenSetupAndLumenHomeHearOfARemote() {
        host.remoteChanged(app);
        SafeHandler worker = ReflectionHelpers.callStaticMethod(SetupState.class, "worker");
        shadowOf(worker.getLooper()).idle();
        List<String> sent = new ArrayList<>();
        for (Intent i : shadowOf(app).getBroadcastIntents()) {
            assertThat(i.getAction()).isEqualTo(SetupState.ACTION);
            sent.add(i.getPackage() + " " + i.getStringExtra("what") + " " + i.getStringExtra("mode"));
        }
        assertThat(sent).containsExactly("org.lumen.setup remote idle", "org.lumen.home remote idle").inOrder();
    }
}
