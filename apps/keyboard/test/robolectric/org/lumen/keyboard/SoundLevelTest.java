// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.keyboard;

import static com.google.common.truth.Truth.assertWithMessage;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.os.Looper;
import android.widget.FrameLayout;

import com.android.inputmethod.leanback.R;
import com.android.inputmethod.leanback.voice.BitmapSoundLevelView;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

/** The circle behind the microphone of the keyboard draws itself anew only while it listens and is seen. Else it kept the projector busy behind every app. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "en-w1920dp-h1080dp-mdpi", shadows = {NamedResources.class, NoVirtualDevices.class})
public final class SoundLevelTest {
    private BitmapSoundLevelView circle;
    private int drawn;

    @Before
    public void setUp() {
        NamedResources.use(R.class);
        Activity window = Robolectric.buildActivity(Activity.class).setup().get();
        FrameLayout keyboard = new FrameLayout(window);
        circle = new BitmapSoundLevelView(window) {
            @Override public void invalidate() {
                super.invalidate();
                drawn++;
            }
        };
        keyboard.addView(circle, 100, 100);
        window.setContentView(keyboard);
    }

    /** A few steps of the looper one by one: a movement without an end never lets it come to rest. */
    private static void frames() {
        ShadowLooper main = shadowOf(Looper.getMainLooper());
        for (int step = 0; step < 20 && !main.isIdle(); step++) main.runOneTask();
    }

    private void draws(String when, boolean wanted) {
        frames();
        int before = drawn;
        frames();
        assertWithMessage(when).that(drawn > before).isEqualTo(wanted);
    }

    /** What Android tells a view when its window comes and goes. A window of these tests is never on a screen, so it says nothing here. */
    private void seen(boolean on) { circle.onVisibilityAggregated(on); }

    @Test
    public void itMovesOnlyWhileItListensAndIsSeen() {
        seen(true);
        draws("nobody listens", false);
        circle.setEnabled(true);
        draws("listening", true);
        seen(false);
        draws("the keyboard is away", false);
        seen(true);
        draws("back while it listens", true);
        circle.setEnabled(false);
        draws("no longer listening", false);
    }
}
