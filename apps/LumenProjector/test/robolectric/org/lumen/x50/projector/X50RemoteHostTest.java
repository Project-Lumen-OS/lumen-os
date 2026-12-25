// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import static com.google.common.truth.Truth.assertThat;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.projector.cec.HdmiWake;
import org.lumen.remote.RemoteHost;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

/** Whoever turned the projector on with a console may have no remote in reach: nobody asks for it then. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public final class X50RemoteHostTest {
    private final RemoteHost host = new X50RemoteHost();

    private int gate(boolean bonded) { return host.promptGate(RuntimeEnvironment.getApplication(), bonded); }

    @Test public void aWakeByAnHdmiDeviceAsksForNoRemote() {
        HdmiWake.onDark();
        assertThat(gate(true)).isEqualTo(RemoteHost.FREE);
        ReflectionHelpers.callStaticMethod(HdmiWake.class, "by", ClassParameter.from(String.class, "PS5"));
        assertThat(gate(true)).isEqualTo(RemoteHost.SKIP);
        assertThat(gate(false)).isEqualTo(RemoteHost.FREE);
        HdmiWake.onDark();
        assertThat(gate(true)).isEqualTo(RemoteHost.FREE);
    }
}
