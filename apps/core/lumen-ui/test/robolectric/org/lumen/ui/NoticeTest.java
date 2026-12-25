// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ui;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.Application;
import android.os.Looper;
import android.view.View;
import android.view.WindowManager;
import android.widget.TextView;
import android.widget.Toast;

import java.time.Duration;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.testkit.NoVirtualDevices;
import org.lumen.ui.theme.Overlays;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSettings;
import org.robolectric.shadows.ShadowToast;
import org.robolectric.util.ReflectionHelpers;

/** Where a notice of an app shows ({@link TvFocus#toast}): in the look of Lumen where Android lets it, and never nowhere. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w1920dp-h1080dp-mdpi", shadows = NoVirtualDevices.class)
public final class NoticeTest {
    private final Application app = RuntimeEnvironment.getApplication();

    @Before
    public void nothingOnScreen() {
        ReflectionHelpers.setStaticField(TvFocus.class, "shown", null);
        ReflectionHelpers.setStaticField(ToastCard.class, "shown", null);
    }

    private static void idle(long ms) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms)); }

    private static View card() { return ReflectionHelpers.getStaticField(ToastCard.class, "shown"); }

    private static Activity inFront() {
        ActivityController<Activity> c = Robolectric.buildActivity(Activity.class).setup();
        return c.windowFocusChanged(true).get();
    }

    @Test
    public void aScreenInFrontShowsThePill() {
        TvFocus.toast(inFront(), "Saved", true);
        Toast t = ShadowToast.getLatestToast();
        assertThat(((TextView) t.getView()).getText().toString()).isEqualTo("Saved");
        assertThat(t.getDuration()).isEqualTo(Toast.LENGTH_LONG);
        assertThat(card()).isNull();
    }

    /** Android drops the view of an app that has nothing on screen, without a word: the system shows the text then. */
    @Test
    public void fromTheBackgroundTheWordsAreNotLost() {
        TvFocus.toast(app, "The picture could not be covered", true);
        assertThat(ShadowToast.getLatestToast().getView()).isNull();
        assertThat(ShadowToast.getTextOfLatestToast()).isEqualTo("The picture could not be covered");
    }

    @Test
    public void anAppWithTheRightDrawsItsOwnCardForTheTimeOfAToast() {
        ShadowSettings.setCanDrawOverlays(true);
        TvFocus.toast(app, "First", false);
        idle(0);
        View first = card();
        TvFocus.toast(app, "Second", true);
        idle(0);
        View second = card();
        assertThat(first.isAttachedToWindow()).isFalse();
        assertThat(((TextView) second).getText().toString()).isEqualTo("Second");
        assertThat(ShadowToast.shownToastCount()).isEqualTo(0);
        idle(3_400);
        assertThat(second.isAttachedToWindow()).isTrue();
        idle(200);
        assertThat(second.isAttachedToWindow()).isFalse();
    }

    @Test
    public void aNoticeOfAnotherThreadShowsToo() throws Exception {
        Thread t = new Thread(() -> TvFocus.toast(app, "Done", false));
        t.start();
        t.join();
        idle(0);
        assertThat(ShadowToast.getTextOfLatestToast()).isEqualTo("Done");
    }

    /** A card takes no key, and it lets touches through only when Android draws it in full colour all the same. */
    @Test
    public void theWindowsOverAPictureTakeNoKey() {
        int keys = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, touch = WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        assertThat(Overlays.passive(true, 1, 1, 0).flags & (keys | touch)).isEqualTo(keys | touch);
        assertThat(Overlays.passive(false, 1, 1, 0).flags & (keys | touch)).isEqualTo(keys);
        assertThat(Overlays.panel(1, 1, 0).flags & (keys | touch)).isEqualTo(0);
        WindowManager.LayoutParams curtain = Overlays.system(1, 1, 0);
        assertThat(curtain.type).isEqualTo(WindowManager.LayoutParams.TYPE_SYSTEM_OVERLAY);
        assertThat(curtain.flags & (keys | touch)).isEqualTo(keys | touch);
    }
}
