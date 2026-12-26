// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.eyeguard;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.app.DreamManager;
import android.content.Context;
import android.content.ContextWrapper;
import android.os.PowerManager;
import android.view.KeyEvent;
import android.view.WindowManager;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

/** The windows over the picture (Cover, CoverActivity, PersonActivity): the wanted one is there, no other one, however late Android is. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = {NamedResources.class, NoVirtualDevices.class, Stage.Clock.class, CoverTest.Dreams.class})
public final class CoverTest {
    /** Android's screensaver, which lies over every other window while it runs. */
    @Implements(DreamManager.class)
    public static final class Dreams {
        static boolean runs, refuses;

        @Implementation protected void __constructor__(Context c) { }

        @Implementation protected boolean isDreaming() { return runs; }

        @Implementation protected void stopDream() {
            if (refuses) throw new SecurityException("no");
            runs = false;
        }
    }

    private Application app;
    private Stage stage;
    private Cover cover;

    @Before
    public void setUp() {
        NamedResources.use(R.class);
        app = RuntimeEnvironment.getApplication();
        stage = new Stage(app);
        Dreams.runs = Dreams.refuses = false;
        cover = new Cover(new ContextWrapper(app) {
            @Override public Object getSystemService(String name) {
                return name.equals("dream") ? ReflectionHelpers.callConstructor(DreamManager.class, ClassParameter.from(Context.class, app)) : super.getSystemService(name);
            }
        });
    }

    /** Seconds of the watch, which asks for the window again as long as it is wanted. */
    private void watch(int seconds) {
        for (int i = 0; i < seconds; i++) {
            cover.ensure();
            stage.run(1000);
        }
    }

    /** The blank is a safety net: nothing under it is seen or goes on. A person near the lens must not stop a film or an HDMI input. */
    @Test
    public void aPersonDoesNotStopTheAppBelowAndABlankDoes() {
        cover.person(true);
        stage.work();
        assertThat(stage.front()).isInstanceOf(PersonActivity.class);
        assertThat(stage.words()).isEqualTo("lumen_eye_person");
        assertThat(stage.theAppRuns()).isTrue();
        cover.person(false);
        stage.work();
        assertThat(stage.front()).isInstanceOf(Stage.TheApp.class);
        assertThat(cover.blank()).isTrue();
        assertThat(stage.front()).isInstanceOf(CoverActivity.class);
        assertThat(stage.theAppRuns()).isFalse();
    }

    @Test
    public void blankAndUnblankWaitForTheWindow() {
        stage.busy = true;
        assertThat(cover.blank()).isFalse();
        assertThat(cover.blankShown()).isFalse();
        stage.busy = false;
        assertThat(cover.blank()).isTrue();
        assertThat(cover.unblank()).isTrue();
        assertThat(cover.blankShown()).isFalse();
        assertThat(stage.front()).isInstanceOf(Stage.TheApp.class);
    }

    /** Android was busy for so long that nobody wants the window any more when it comes. */
    @Test
    public void aWindowThatComesTooLateGoesByItself() {
        stage.busy = true;
        cover.person(true);
        stage.run(20_000);
        cover.person(false);
        stage.run(1000);
        stage.busy = false;
        stage.work();
        assertThat(stage.starts).isEqualTo(1);
        assertThat(stage.has(PersonActivity.class)).isFalse();

        stage.busy = true;
        assertThat(cover.blank()).isFalse();
        assertThat(cover.unblank()).isTrue();
        stage.busy = false;
        stage.work();
        assertThat(stage.starts).isEqualTo(2);
        assertThat(stage.has(CoverActivity.class)).isFalse();
        assertThat(stage.front()).isInstanceOf(Stage.TheApp.class);
    }

    @Test
    public void homeDoesNotTakeTheWindowAway() {
        cover.person(true);
        stage.work();
        stage.open(Stage.Home.class);
        assertThat(stage.front()).isInstanceOf(Stage.Home.class);
        watch(4);
        assertThat(stage.front()).isInstanceOf(PersonActivity.class);

        assertThat(cover.blank()).isTrue();
        stage.open(Stage.Home.class);
        assertThat(cover.blankShown()).isFalse();
        watch(4);
        assertThat(stage.front()).isInstanceOf(CoverActivity.class);
        assertThat(cover.blankShown()).isTrue();
    }

    /** A window on its way is not asked for twice, one that Android dropped is. */
    @Test
    public void askedForAgainOnlyAfterAWhile() {
        stage.busy = true;
        cover.wantBlank();
        cover.ensure();
        stage.run(1000);
        cover.ensure();
        stage.busy = false;
        stage.work();
        assertThat(stage.starts).isEqualTo(1);
        watch(60);
        assertThat(stage.starts).isEqualTo(1);
    }

    /** With the screen off there is no picture to explain. The blank does not ask, it is protection. */
    @Test
    public void thePersonWindowWaitsForTheScreen() {
        shadowOf(app.getSystemService(PowerManager.class)).turnScreenOn(false);
        cover.person(true);
        watch(10);
        assertThat(stage.starts).isEqualTo(0);
        shadowOf(app.getSystemService(PowerManager.class)).turnScreenOn(true);
        watch(4);
        assertThat(stage.front()).isInstanceOf(PersonActivity.class);
        shadowOf(app.getSystemService(PowerManager.class)).turnScreenOn(false);
        assertThat(cover.blank()).isTrue();
    }

    /** A bright screensaver over the blank would show the picture that it has to cover. */
    @Test
    public void aScreensaverEndsForTheBlank() {
        Dreams.runs = true;
        assertThat(cover.blank()).isTrue();
        assertThat(Dreams.runs).isFalse();
        assertThat(stage.front().getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON).isNotEqualTo(0);
        cover.unblank();
        Dreams.runs = Dreams.refuses = true;
        assertThat(cover.blank()).isTrue();                                    // it is there when the screensaver ends
    }

    /** The light is down already, and somebody who walks past does not wake the projector. */
    @Test
    public void thePersonWindowWaitsForTheEndOfAScreensaver() {
        Dreams.runs = true;
        cover.person(true);
        watch(10);
        assertThat(Dreams.runs).isTrue();
        assertThat(stage.starts).isEqualTo(0);
        Dreams.runs = false;
        watch(4);
        assertThat(stage.front()).isInstanceOf(PersonActivity.class);
    }

    /** The blank wins while both are wanted, and the picture shows at no moment between the two. */
    @Test
    public void aBlankOverAPersonAndBack() {
        cover.person(true);
        stage.work();
        CoverActivity.say("a reason");
        stage.busy = true;
        assertThat(cover.blank()).isFalse();
        assertThat(stage.front()).isInstanceOf(PersonActivity.class);          // until the blank is there
        stage.busy = false;
        assertThat(cover.blank()).isTrue();
        assertThat(stage.front()).isInstanceOf(CoverActivity.class);
        assertThat(stage.words()).isEqualTo("a reason");
        assertThat(stage.has(PersonActivity.class)).isFalse();

        stage.busy = true;
        assertThat(cover.unblank()).isFalse();                                 // nothing to take its place yet
        assertThat(cover.blankShown()).isTrue();
        stage.busy = false;
        assertThat(cover.unblank()).isTrue();
        assertThat(stage.front()).isInstanceOf(PersonActivity.class);
        assertThat(stage.words()).isEqualTo("lumen_eye_person");
        assertThat(stage.has(CoverActivity.class)).isFalse();
    }

    /** The removal of the blank took too long and protection failed again: the window that is still there stays the blank. */
    @Test
    public void aBlankWantedAgainBeforeItIsGone() {
        assertThat(cover.blank()).isTrue();
        cover.person(true);
        stage.busy = true;
        assertThat(cover.unblank()).isFalse();
        assertThat(cover.blank()).isTrue();
        stage.busy = false;
        watch(5);
        assertThat(stage.front()).isInstanceOf(CoverActivity.class);
        assertThat(cover.blankShown()).isTrue();
        assertThat(stage.has(PersonActivity.class)).isFalse();
    }

    /** The reason stands on the blank as long as there is one, also on a window that was started again. */
    @Test
    public void theReasonIsOnTheBlank() {
        assertThat(cover.blank()).isTrue();
        assertThat(stage.words()).isNull();
        CoverActivity.say("a reason");
        assertThat(stage.words()).isEqualTo("a reason");
        CoverActivity.say("another reason");
        assertThat(stage.words()).isEqualTo("another reason");
        stage.front().finish();
        stage.work();
        assertThat(cover.blankShown()).isFalse();
        watch(4);
        assertThat(stage.front()).isInstanceOf(CoverActivity.class);
        assertThat(stage.words()).isEqualTo("another reason");
        CoverActivity.say(null);
        assertThat(stage.words()).isNull();
        assertThat(cover.blankShown()).isTrue();                               // covered without a word
    }

    /** No key gives the picture back here, so the window names none. */
    @Test
    public void noKeyEndsIt() {
        cover.person(true);
        stage.work();
        CoverActivity.say("a reason");
        for (int i = 0; i < 2; i++) {
            for (int key : new int[] {KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_ESCAPE}) {
                stage.front().dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, key));
                stage.front().dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, key));
            }
            stage.front().onBackPressed();
            stage.work();
            assertThat(stage.front()).isInstanceOf(CoverWindow.class);
            assertThat(cover.blank()).isTrue();
        }
    }
}
