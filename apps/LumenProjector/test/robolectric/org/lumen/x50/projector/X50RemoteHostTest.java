// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import static com.google.common.truth.Truth.assertThat;
import static org.lumen.x50.projector.Screen.GUARD;
import static org.lumen.x50.projector.Screen.HOME;

import android.app.Application;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.projector.ak.AkScreen;
import org.lumen.projector.cec.HdmiWake;
import org.lumen.remote.RemoteHost;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

/** When the MT9681 family lets the reminder of the remote and its battery notice over the picture. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = {NamedResources.class, NoVirtualDevices.class})
public final class X50RemoteHostTest {
    private final RemoteHost host = new X50RemoteHost();
    private final Application app = RuntimeEnvironment.getApplication();

    @Before public void aProjectorThatItsUserTurnedOn() {
        Screen.ofX50();
        Screen.show(app, HOME);
        HdmiWake.onDark();
    }

    @After public void theKeystoneEnds() { keystone(false); }

    private int gate(boolean bonded) { return host.promptGate(app, bonded); }

    private static void keystone(boolean runs) { ReflectionHelpers.setStaticField(AkScreen.class, "sShown", runs); }

    /** Whoever turned the projector on with a console may have no remote in reach: nobody asks for it then. */
    @Test public void aWakeByAnHdmiDeviceAsksForNoRemote() {
        assertThat(gate(true)).isEqualTo(RemoteHost.FREE);
        ReflectionHelpers.callStaticMethod(HdmiWake.class, "by", ClassParameter.from(String.class, "PS5"));
        assertThat(gate(true)).isEqualTo(RemoteHost.SKIP);
        assertThat(gate(false)).isEqualTo(RemoteHost.FREE);
        HdmiWake.onDark();
        assertThat(gate(true)).isEqualTo(RemoteHost.FREE);
    }

    /** Every window of this app lies above the cover, which is an activity of another one. */
    @Test public void nothingComesOverTheEyeProtection() {
        Screen.show(app, GUARD, HOME);
        assertThat(gate(true)).isEqualTo(RemoteHost.LATER);
        assertThat(gate(false)).isEqualTo(RemoteHost.LATER);
        Screen.show(app);                                    // Android does not say what is in front
        assertThat(gate(false)).isEqualTo(RemoteHost.LATER);
        Screen.show(app, HOME);
        assertThat(gate(false)).isEqualTo(RemoteHost.FREE);
    }

    @Test public void nothingComesOverThePatternOfAnAutoKeystone() {
        keystone(true);
        assertThat(gate(true)).isEqualTo(RemoteHost.LATER);
        assertThat(gate(false)).isEqualTo(RemoteHost.LATER);
    }
}
