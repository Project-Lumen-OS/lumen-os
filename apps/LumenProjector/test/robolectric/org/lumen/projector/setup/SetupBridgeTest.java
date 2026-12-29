// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.setup;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.app.job.JobScheduler;
import android.content.Context;
import android.os.Bundle;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.privacy.StatisticsConsent;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemProperties;

/** What Lumen Setup asks of every projector app about the statistics. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public final class SetupBridgeTest {
    /** A family without hardware. */
    public static final class NoHardware extends SetupBridge {
        public NoHardware() { super("test"); }

        @Override protected Bundle hardware(Context app, String method, String arg, Bundle x) { return null; }
    }

    private final Application app = RuntimeEnvironment.getApplication();
    private SetupBridge bridge;

    @Before
    public void theSetupAsks() {
        bridge = Robolectric.setupContentProvider(NoHardware.class, SetupBridge.AUTHORITY);
        shadowOf(app).grantPermissions(SetupBridge.PERMISSION);
        ShadowSystemProperties.override(StatisticsConsent.APPS_PROP, app.getPackageName());
    }

    @After
    public void ends() {
        ShadowSystemProperties.override(StatisticsConsent.APPS_PROP, "");
    }

    private Bundle answer(boolean on) {
        Bundle x = new Bundle();
        x.putBoolean("on", on);
        return bridge.call("stats_set", null, x);
    }

    @Test
    public void theAnswerIsTheChoiceOfTheProjector() {
        Bundle first = bridge.call("stats", null, null);
        assertThat(first.getBoolean("ok") && first.getBoolean("available") && first.getBoolean("on")).isTrue();
        assertThat(StatisticsConsent.chosen(app)).isNull();              // to ask is no answer
        assertThat(answer(false).getBoolean("on", true)).isFalse();
        assertThat(StatisticsConsent.on(app)).isFalse();
        assertThat(bridge.call("stats", null, null).getBoolean("on", true)).isFalse();
        assertThat(answer(true).getBoolean("on")).isTrue();
        assertThat(StatisticsConsent.chosen(app)).isTrue();
        assertThat(bridge.call("stats_set", null, null).getBoolean("ok")).isFalse();
        assertThat(StatisticsConsent.chosen(app)).isTrue();
    }

    @Test
    public void anImageThatSendsNothingAsksNothing() {
        ShadowSystemProperties.override(StatisticsConsent.APPS_PROP, "org.lumen.updater");
        assertThat(bridge.call("stats", null, null).getBoolean("available")).isFalse();
    }

    /** The job of this start has run while the setup was open, and has sent nothing. */
    @Test
    public void theEndOfTheSetupStartsTheStatistics() {
        assertThat(app.getSystemService(JobScheduler.class).getAllPendingJobs()).isEmpty();
        assertThat(bridge.call("setup_over", null, null).getBoolean("ok")).isTrue();
        assertThat(app.getSystemService(JobScheduler.class).getAllPendingJobs()).hasSize(2);
    }
}
