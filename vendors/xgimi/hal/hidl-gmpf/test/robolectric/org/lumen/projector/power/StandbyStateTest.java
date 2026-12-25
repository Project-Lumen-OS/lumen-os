// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;

import java.time.Duration;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.projector.power.StandbyState.Phase;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemClock;
import org.robolectric.util.ReflectionHelpers;

/** The state of the standby as other apps and the rest of the app hear of it. Its names are a contract with apps of older images. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public final class StandbyStateTest {
    private static final String ACTION = "org.lumen.projector.action.STANDBY_CHANGED", PERMISSION = "org.lumen.projector.permission.STANDBY_STATE";

    private Intent sent;
    private String under;
    private final Context app = new ContextWrapper(RuntimeEnvironment.getApplication()) {
        @Override public void sendBroadcast(Intent i, String permission) {
            sent = i;
            under = permission;
        }
    };

    @Before public void awake() {
        StandbyState.to(Phase.NONE);
        StandbyState.shutdownFailed();
        ReflectionHelpers.setStaticField(StandbyState.class, "sWokeAt", -1L);
    }

    private static void pass(long ms) { ShadowSystemClock.advanceBy(Duration.ofMillis(ms)); }

    @Test public void everyPhaseButNoneIsAStandby() {
        assertThat(StandbyState.isActive()).isFalse();
        for (Phase p : new Phase[] {Phase.RESTORING, Phase.ENTERING, Phase.HELD}) {
            StandbyState.to(p);
            assertThat(StandbyState.isActive()).isTrue();
            assertThat(StandbyState.entered()).isEqualTo(p != Phase.RESTORING);
        }
    }

    @Test public void theBroadcastSaysWhatIsTrueNow() {
        StandbyState.to(Phase.HELD);
        StandbyState.tell(app);
        assertThat(sent.getAction()).isEqualTo(ACTION);
        assertThat(sent.getBooleanExtra("standby", false)).isTrue();
        assertThat(sent.getFlags() & Intent.FLAG_RECEIVER_REGISTERED_ONLY).isNotEqualTo(0);
        assertThat(under).isEqualTo(PERMISSION);
        StandbyState.to(Phase.NONE);
        StandbyState.tell(app);
        assertThat(sent.getBooleanExtra("standby", true)).isFalse();
    }

    /** The watch for an unexpected stop would take a standby for a crash. */
    @Test public void theProblemReportsListenForThisBroadcast() throws Exception {
        Class<?> watch = Class.forName("org.lumen.report.AliveWatch");
        assertThat((String) ReflectionHelpers.getStaticField(watch, "ACTION_STANDBY_CHANGED")).isEqualTo(ACTION);
        assertThat((String) ReflectionHelpers.getStaticField(watch, "EXTRA_STANDBY")).isEqualTo("standby");
        assertThat((String) ReflectionHelpers.getStaticField(watch, "PERMISSION_STANDBY")).isEqualTo(PERMISSION);
    }

    @Test public void theProviderAnswersOnlyWhoHoldsThePermission() {
        StandbyStateProvider provider = Robolectric.setupContentProvider(StandbyStateProvider.class, StandbyStateProvider.AUTHORITY);
        try {
            provider.call("standby_state", null, null);
            throw new AssertionError("answered");
        } catch (SecurityException e) {
            assertThat(e).hasMessageThat().contains(PERMISSION);
        }
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(PERMISSION);
        StandbyState.to(Phase.HELD);
        Bundle b = provider.call("standby_state", null, null);
        assertThat(b.getBoolean("standby")).isTrue();
    }

    @Test public void aShutdownIsOnItsWayUntilItFailsOrIsLate() {
        assertThat(StandbyState.shutdownInFlight()).isFalse();
        long first = StandbyState.shutdownAsked(60_000);
        assertThat(StandbyState.shutdownInFlight()).isTrue();
        pass(59_999);
        assertThat(StandbyState.shutdownInFlight()).isTrue();
        pass(1);
        assertThat(StandbyState.shutdownInFlight()).isFalse();
        assertThat(StandbyState.isLastShutdown(first)).isTrue();
        long second = StandbyState.shutdownAsked(120_000);
        assertThat(StandbyState.isLastShutdown(first)).isFalse();
        StandbyState.shutdownFailed();
        assertThat(StandbyState.isLastShutdown(second)).isFalse();
        assertThat(StandbyState.shutdownInFlight()).isFalse();
    }

    @Test public void theTimeSinceTheWakeCountsFromTheLastOne() {
        assertThat(StandbyState.msSinceWake()).isEqualTo(Long.MAX_VALUE);
        StandbyState.woken();
        long at = SystemClock.uptimeMillis();
        pass(700);
        assertThat(StandbyState.msSinceWake()).isEqualTo(SystemClock.uptimeMillis() - at);
    }
}
