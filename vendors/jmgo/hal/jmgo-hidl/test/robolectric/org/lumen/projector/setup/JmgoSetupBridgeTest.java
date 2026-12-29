// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.setup;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.Intent;
import android.os.Bundle;

import java.util.ArrayList;
import java.util.List;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.projector.remote.JmgoRemoteHost;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/** Without this bridge the first setup said "Remote not found" while the user already steered it with that remote. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public final class JmgoSetupBridgeTest {
    private final Application app = RuntimeEnvironment.getApplication();
    private final JmgoSetupBridge bridge = new JmgoSetupBridge();

    @Test public void theSetupHearsOfTheRemote() {
        Bundle state = bridge.hardware(app, "remote_state", null, Bundle.EMPTY);
        assertThat(state.getBoolean("ok")).isTrue();
        assertThat(state.getBoolean("connected", true)).isFalse();
        new JmgoRemoteHost().remoteChanged(app);
        shadowOf(SetupState.worker().getLooper()).idle();
        List<String> sent = new ArrayList<>();
        for (Intent i : shadowOf(app).getBroadcastIntents()) sent.add(i.getPackage() + " " + i.getStringExtra("what"));
        assertThat(sent).contains("org.lumen.setup remote");
    }

    /** Nothing of the setup may reach a motor here: what this family does not answer, the shared part refuses. */
    @Test public void nothingMovesThePicture() {
        assertThat(bridge.placesPicture()).isFalse();
        for (String m : new String[] {"hal_state", "af_run", "kst_auto", "kst_fit", "kst_manual", "focus_manual", "toggles_get", "toggle_set"}) {
            assertThat(bridge.hardware(app, m, null, Bundle.EMPTY)).isNull();
        }
    }
}
