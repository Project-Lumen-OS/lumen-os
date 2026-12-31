// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.ui;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.ComponentName;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Looper;
import android.provider.Settings;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowPackageManager;

/** BACK on a screen of another app that the menu opened comes back to the menu, once, and only when that screen is gone. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = NoVirtualDevices.class)
public final class ScreenReturnTest {
    private Application app;
    private final List<String> back = new ArrayList<>();

    @Before
    public void setUp() throws Exception {
        app = RuntimeEnvironment.getApplication();
        screen(Settings.ACTION_SETTINGS, "Home");
    }

    /** Another app has a screen for {@code action}. */
    private void screen(String action, String name) throws Exception {
        ShadowPackageManager pm = shadowOf(app.getPackageManager());
        ComponentName c = new ComponentName("org.example.settings", "org.example.settings." + name);
        pm.addActivityIfNotPresent(c);
        IntentFilter f = new IntentFilter(action);
        f.addCategory(Intent.CATEGORY_DEFAULT);
        pm.addIntentFilterForActivity(c, f);
    }

    private static void idle() { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ScreenReturnActivity.BACK_DELAY_MS)); }

    /** What Android does with the activity the menu asked for. */
    private ActivityController<ScreenReturnActivity> launch() {
        Intent asked = shadowOf(app).getNextStartedActivity();
        assertThat(asked.getComponent().getClassName()).isEqualTo(ScreenReturnActivity.class.getName());
        assertThat(asked.getFlags() & Intent.FLAG_ACTIVITY_CLEAR_TASK).isNotEqualTo(0);      // an older one that waits goes
        return Robolectric.buildActivity(ScreenReturnActivity.class, asked).create().start().resume();
    }

    @Test
    public void theMenuComesBackWhenTheScreenIsGone() {
        assertThat(ScreenReturnActivity.androidSettings(app, () -> back.add("menu"))).isTrue();
        ActivityController<ScreenReturnActivity> under = launch();
        Intent shown = shadowOf(under.get()).getNextStartedActivity();
        assertThat(shown.getAction()).isEqualTo(Settings.ACTION_SETTINGS);
        assertThat(shown.getFlags() & Intent.FLAG_ACTIVITY_NEW_TASK).isEqualTo(0);           // above this one: BACK leads here
        under.pause().stop();
        idle();
        assertThat(back).isEmpty();
        assertThat(under.get().isFinishing()).isFalse();
        under.start().resume();
        assertThat(under.get().isFinishing()).isTrue();
        idle();
        assertThat(back).containsExactly("menu");
        assertThat(shadowOf(under.get()).getNextStartedActivity()).isNull();
    }

    /** Who the way back leads to has to stay as long as somebody can come. */
    @Test
    public void theWayBackWaitsUntilItRanOrNobodyCanCome() {
        Runnable first = () -> back.add("first"), second = () -> back.add("second");
        assertThat(ScreenReturnActivity.leadsTo(null)).isFalse();
        ScreenReturnActivity.androidSettings(app, first);
        ActivityController<ScreenReturnActivity> under = launch();
        under.pause().stop();
        assertThat(ScreenReturnActivity.leadsTo(first)).isTrue();
        ScreenReturnActivity.androidSettings(app, second);
        under.destroy();                                                                     // the task was cleared for the second one
        assertThat(ScreenReturnActivity.leadsTo(first)).isFalse();
        assertThat(ScreenReturnActivity.leadsTo(second)).isTrue();
        under = launch();
        under.pause().stop().start().resume();
        assertThat(ScreenReturnActivity.leadsTo(second)).isTrue();
        idle();
        assertThat(back).containsExactly("second");
        assertThat(ScreenReturnActivity.leadsTo(second)).isFalse();
        ScreenReturnActivity.androidSettings(app, first);
        launch().pause().stop().destroy();
        assertThat(ScreenReturnActivity.leadsTo(first)).isFalse();
    }

    @Test
    public void theFirstWayThatSomeAppHasIsTaken() throws Exception {
        screen("org.example.SECOND", "Second");
        assertThat(ScreenReturnActivity.open(app, Arrays.asList(null, new Intent("org.example.FIRST"), new Intent("org.example.SECOND")), null)).isTrue();
        assertThat(shadowOf(launch().get()).getNextStartedActivity().getAction()).isEqualTo("org.example.SECOND");
    }

    /** The menu says so itself (its toast): nothing is started and nothing runs later. */
    @Test
    public void aScreenThatNoAppHasIsRefused() {
        assertThat(ScreenReturnActivity.open(app, Arrays.asList(new Intent("org.example.FIRST")), () -> back.add("menu"))).isFalse();
        assertThat(shadowOf(app).getNextStartedActivity()).isNull();
        idle();
        assertThat(back).isEmpty();
    }
}
