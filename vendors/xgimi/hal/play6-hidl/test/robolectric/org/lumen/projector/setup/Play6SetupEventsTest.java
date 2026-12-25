// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.setup;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.Intent;

import java.util.ArrayList;
import java.util.List;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.projector.SafeHandler;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

/** The remote module of the Play 6 starts late, after the start gate. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public final class Play6SetupEventsTest {
    private final Application app = RuntimeEnvironment.getApplication();

    /** The module reports before the app has noted that it runs: Setup must not go back to "starting". */
    @Test public void aChangeOfTheRemoteIsToldWithItsStateAlsoWhileTheModuleStarts() {
        assertThat(SetupBridgeProvider.remoteBundle(app).getString("mode")).isEqualTo("starting");
        SetupEvents.install(app);
        SetupEvents.remote(app);
        SafeHandler worker = ReflectionHelpers.getStaticField(SetupEvents.class, "sWorker");
        shadowOf(worker.getLooper()).idle();
        List<String> sent = new ArrayList<>();
        for (Intent i : shadowOf(app).getBroadcastIntents()) {
            sent.add(i.getPackage() + " " + i.getStringExtra("what"));
            assertThat(i.getStringExtra("mode")).isNotEqualTo("starting");
        }
        assertThat(sent).containsExactly("org.lumen.setup remote", "org.lumen.home remote").inOrder();
    }
}
