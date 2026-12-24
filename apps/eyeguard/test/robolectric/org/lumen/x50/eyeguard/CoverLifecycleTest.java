// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.eyeguard;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.Intent;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowPausedSystemClock;

/**
 * The window that covers the picture (Cover, CoverActivity) through its life: asked for once while it is on its way,
 * asked for again when it was dropped or hidden, and its warning still on it when it comes back.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = {NamedResources.class, NoVirtualDevices.class, CoverLifecycleTest.WorkerSleep.class})
public final class CoverLifecycleTest {
    private static final String WARNING = "a warning";

    private Application app;
    private Cover cover;

    /** Cover.show and hide wait on a thread of their own while the main thread works: here each sleep lets it. */
    @Implements(SystemClock.class)
    public static class WorkerSleep extends ShadowPausedSystemClock {
        static Runnable mainThread = () -> { };

        @Implementation
        protected static void sleep(long ms) {
            ShadowPausedSystemClock.sleep(ms);
            mainThread.run();
        }
    }

    @Before
    public void setUp() {
        NamedResources.use(R.class);
        WorkerSleep.mainThread = () -> { };
        app = RuntimeEnvironment.getApplication();
        cover = new Cover(app);
        CoverActivity.say(null);
    }

    /** What Android does with the cover asked for last: null when nothing was asked for since. */
    private ActivityController<CoverActivity> launch() {
        Intent asked = shadowOf(app).getNextStartedActivity();
        if (asked == null) return null;
        assertThat(asked.getComponent().getClassName()).isEqualTo(CoverActivity.class.getName());
        return Robolectric.buildActivity(CoverActivity.class, asked).create().start().resume();
    }

    private static ViewGroup card(ActivityController<CoverActivity> a) {
        ViewGroup content = a.get().findViewById(android.R.id.content);
        return (ViewGroup) ((ViewGroup) content.getChildAt(0)).getChildAt(0);
    }

    private static String warning(ActivityController<CoverActivity> a) {
        return ((TextView) card(a).getChildAt(1)).getText().toString();
    }

    @Test
    public void aCoverOnItsWayIsNotAskedForTwiceADroppedOneIs() {
        cover.ensure();
        assertThat(shadowOf(app).getNextStartedActivity()).isNotNull();
        assertThat(cover.shown()).isFalse();                       // asked for, not on screen
        cover.ensure();
        assertThat(shadowOf(app).getNextStartedActivity()).isNull();
        SystemClock.sleep(Cover.RELAUNCH_MS);
        cover.ensure();                                            // it never came: once more
        ActivityController<CoverActivity> a = launch();
        assertThat(cover.shown()).isTrue();
        SystemClock.sleep(60_000);
        cover.ensure();
        assertThat(shadowOf(app).getNextStartedActivity()).isNull();   // it is there: nothing to start
        a.pause().stop().destroy();
    }

    @Test
    public void theWarningIsOnlyThereWithAText() {
        cover.ensure();
        ActivityController<CoverActivity> a = launch();
        assertThat(card(a).getVisibility()).isEqualTo(View.GONE);
        CoverActivity.say(" \t ");
        assertThat(card(a).getVisibility()).isEqualTo(View.GONE);
        CoverActivity.say(WARNING);
        assertThat(card(a).getVisibility()).isEqualTo(View.VISIBLE);
        assertThat(warning(a)).isEqualTo(WARNING);
        a.pause().stop().destroy();
    }

    /** Another window hid the cover: the new one carries the warning, and the end of the old one takes nothing from it. */
    @Test
    public void aCoverPutBackStillWarns() {
        cover.ensure();
        ActivityController<CoverActivity> first = launch();
        CoverActivity.say(WARNING);
        first.pause().stop();
        assertThat(cover.shown()).isFalse();
        SystemClock.sleep(Cover.RELAUNCH_MS);
        cover.ensure();
        ActivityController<CoverActivity> second = launch();
        first.destroy();
        assertThat(cover.shown()).isTrue();
        assertThat(card(second).getVisibility()).isEqualTo(View.VISIBLE);
        assertThat(warning(second)).isEqualTo(WARNING);
        CoverActivity.say(null);
        assertThat(card(second).getVisibility()).isEqualTo(View.GONE);
        assertThat(cover.shown()).isTrue();                        // the picture stays covered without a warning
        second.pause().stop().destroy();
    }

    /** show and hide answer for what is on screen, not for what was asked. */
    @Test
    public void showAndHideWaitForTheWindow() {
        assertThat(cover.show()).isFalse();                        // Android never starts it
        assertThat(shadowOf(app).getNextStartedActivity()).isNotNull();
        Screen screen = new Screen();
        WorkerSleep.mainThread = screen::work;
        assertThat(cover.show()).isTrue();
        assertThat(cover.hide()).isTrue();
        assertThat(cover.shown()).isFalse();
    }

    /** The main thread and Android: a cover asked for comes up, one that finishes goes. */
    private final class Screen {
        ActivityController<CoverActivity> shown;

        void work() {
            shadowOf(Looper.getMainLooper()).idle();
            if (shown == null) {
                shown = launch();
            } else if (shown.get().isFinishing()) {
                shown.pause().stop().destroy();
                shown = null;
            }
        }
    }
}
