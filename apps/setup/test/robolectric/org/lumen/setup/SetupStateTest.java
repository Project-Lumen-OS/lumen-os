// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.setup;

import static com.google.common.truth.Truth.assertThat;

import android.content.Context;
import android.content.SharedPreferences;

import org.lumen.system.HomeApp;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implements;
import org.robolectric.util.ReflectionHelpers;

/**
 * SetupState over Android's own preferences and their file: what the next process finds when this one dies without a
 * word (a crash, a power cut). Android writes an apply() about 100 ms later; the clock of these tests stands still, so
 * such a write never happens and only what was committed is left.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = SetupStateTest.AndroidsEditor.class)
public final class SetupStateTest {
    private static final int BOOT = 5;
    private Context app;

    /** Robolectric makes an apply() wait for the disk. Without a method in here Android's own code runs, which does not. */
    @Implements(className = "android.app.SharedPreferencesImpl$EditorImpl")
    public static class AndroidsEditor {
    }

    @Before
    public void setUp() {
        app = RuntimeEnvironment.getApplication();
    }

    /** The next process: Android forgets what it holds in memory and reads the file again. */
    private SetupState restart() throws Exception {
        ReflectionHelpers.setStaticField(Class.forName("android.app.ContextImpl"), "sSharedPrefsCache", null);
        return new SetupState(app);
    }

    private SharedPreferences stored() {
        return app.createDeviceProtectedStorageContext().getSharedPreferences("setup", Context.MODE_PRIVATE);
    }

    @Test
    public void anInterruptedFinishGoesOnAndADoneSetupStaysDone() throws Exception {
        SetupState s = new SetupState(app);
        assertThat(s.state()).isEqualTo(SetupState.STATE_UI);
        assertThat(stored().edit().putString("other", "kept").commit()).isTrue();
        s.setStep("google");
        s.setLauncher(HomeApp.LUMEN);
        s.setState(SetupState.STATE_FINISHING);

        s = restart();
        assertThat(s.state()).isEqualTo(SetupState.STATE_FINISHING);      // the finish goes on, not the wizard
        assertThat(s.step()).isEqualTo("google");
        assertThat(s.launcher()).isEqualTo(HomeApp.LUMEN);
        assertThat(s.launcherApplied()).isFalse();
        s.setLauncherApplied(true);

        s = restart();
        assertThat(s.launcherApplied()).isTrue();                         // not applied a second time
        s.setState(SetupState.STATE_DONE);
        s.setStep("late");
        assertThat(s.step()).isEqualTo("late");                           // in memory at once

        s = restart();
        assertThat(s.state()).isEqualTo(SetupState.STATE_DONE);
        assertThat(s.step()).isEqualTo("google");                         // and not worth waiting for the disk
        assertThat(stored().getString("other", null)).isEqualTo("kept");
    }

    /** The next setup asks again: a yes from the last one is no answer any more, a no is not lost. */
    @Test
    public void aSetupThatBeginsAgainKeepsOnlyARefusal() throws Exception {
        for (boolean answer : new boolean[] {true, false}) {
            SetupState s = new SetupState(app);
            s.setStatistics(answer);
            s.setLauncherApplied(true);
            s.setState(SetupState.STATE_DONE);
            s = restart();
            assertThat(s.statistics()).isEqualTo(answer);
            s.beginAgain();
            s = restart();
            assertThat(s.state()).isEqualTo(SetupState.STATE_UI);
            assertThat(s.launcherApplied()).isFalse();
            assertThat(s.statistics()).isEqualTo(answer ? null : false);
        }
    }

    /** recordCrash runs in the last moment of a process: the next one counts it. */
    @Test
    public void aCrashIsCountedByTheNextProcess() throws Exception {
        new SetupState(app).recordCrash(BOOT, 1_000);
        SetupState s = restart();
        assertThat(s.recentCrashes(BOOT, 1_100, 500)).isEqualTo(1);
        assertThat(s.recentCrashes(BOOT, 1_500, 500)).isEqualTo(0);       // out of the window
        assertThat(s.recentCrashes(BOOT + 1, 1_100, 500)).isEqualTo(0);   // another boot
        s.recordCrash(BOOT, 1_200);
        assertThat(restart().recentCrashes(BOOT, 1_300, 500)).isEqualTo(2);
    }

    /** The state is there before the user unlocks anything, and only this app reads it. */
    @Test
    public void theStateIsDeviceProtected() {
        new SetupState(app).setState(SetupState.STATE_DONE);
        assertThat(stored().getString("state", null)).isEqualTo(SetupState.STATE_DONE);
        assertThat(app.getSharedPreferences("setup", Context.MODE_PRIVATE).contains("state")).isFalse();
    }
}
