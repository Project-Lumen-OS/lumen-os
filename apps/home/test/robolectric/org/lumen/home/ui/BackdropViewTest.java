// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.ui;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.os.Looper;
import android.view.View;

import java.time.Duration;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.home.model.ArtRule;
import org.lumen.testkit.NoVirtualDevices;
import org.lumen.ui.theme.Theme.Motion;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowChoreographer;

/**
 * The art behind the shelf is drawn once, into a layer: a window that draws it with every step of the focus stutters on a small GPU. What is out of
 * sight keeps neither its art nor a layer, each of which takes 8 MB.
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w1920dp-h1080dp-mdpi", shadows = NoVirtualDevices.class)
public final class BackdropViewTest {
    private BackdropView backdrop;

    @Before public void onAScreen() {
        ShadowChoreographer.setPaused(true);                     // the fade goes frame by frame, not at once
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16));
        Activity a = Robolectric.buildActivity(Activity.class).setup().get();
        backdrop = new BackdropView(a);
        a.setContentView(backdrop);
        pass(100);
        assertThat(backdrop.getWidth()).isEqualTo(1920);
    }

    private static void pass(long ms) { for (long t = 0; t < ms; t += 16) shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16)); }

    private static Bitmap art(int color) {
        Bitmap b = Bitmap.createBitmap(192, 108, Bitmap.Config.ARGB_8888);
        b.eraseColor(color);
        return b;
    }

    private void show(int color, boolean animate) { backdrop.set(ArtRule.FULL, art(color), null, 0, 0, -1, animate); }

    /** The face that is drawn last is the one in front. */
    private View face(boolean front) { return backdrop.getChildAt(front ? 1 : 0); }

    private int seen(View v) {
        Bitmap b = Bitmap.createBitmap(1920, 1080, Bitmap.Config.ARGB_8888);
        v.draw(new Canvas(b));
        return b.getPixel(1700, 400);
    }

    @Test public void anArtLiesInALayer() {
        show(Color.RED, false);
        View shown = backdrop.getChildAt(0), other = backdrop.getChildAt(1);
        assertThat(shown.getLayerType()).isEqualTo(View.LAYER_TYPE_HARDWARE);
        assertThat(shown.getAlpha()).isEqualTo(1f);
        assertThat(other.getLayerType()).isEqualTo(View.LAYER_TYPE_NONE);
        assertThat(seen(backdrop)).isEqualTo(Color.RED);
    }

    @Test public void theOldArtGoesWhenTheNewOneIsThere() {
        show(Color.RED, false);
        show(Color.BLUE, true);
        pass(Motion.HERO_FADE / 2);
        assertThat(face(true).getAlpha()).isGreaterThan(0.2f);
        assertThat(face(true).getAlpha()).isLessThan(0.98f);
        for (boolean front : new boolean[] {true, false}) assertWithMessage("in the middle").that(face(front).getLayerType()).isEqualTo(View.LAYER_TYPE_HARDWARE);
        assertThat(seen(face(false))).isEqualTo(Color.RED);
        pass(Motion.HERO_FADE);
        assertThat(seen(backdrop)).isEqualTo(Color.BLUE);
        assertThat(face(true).getLayerType()).isEqualTo(View.LAYER_TYPE_HARDWARE);
        assertThat(face(false).getLayerType()).isEqualTo(View.LAYER_TYPE_NONE);
        assertThat(face(false).getAlpha()).isEqualTo(0f);
        assertWithMessage("its art is let go").that(seen(face(false))).isEqualTo(Theme.P.bg);
    }

    /** A new page before the last one is there: that one jumps to its end, and its picture is what the next one comes over. */
    @Test public void aChangeInTheMiddleOfAChange() {
        show(Color.RED, false);
        show(Color.BLUE, true);
        pass(Motion.HERO_FADE / 2);
        show(Color.GREEN, true);
        assertThat(seen(face(false))).isEqualTo(Color.BLUE);
        assertThat(face(false).getAlpha()).isEqualTo(1f);
        pass(2 * Motion.HERO_FADE);
        assertThat(seen(backdrop)).isEqualTo(Color.GREEN);
        assertThat(face(false).getLayerType()).isEqualTo(View.LAYER_TYPE_NONE);
    }

    @Test public void thePlainFieldNeedsNoLayer() {
        show(Color.RED, false);
        backdrop.set(ArtRule.NONE, null, null, 0, 0, -1, false);
        for (int i = 0; i < 2; i++) assertThat(backdrop.getChildAt(i).getLayerType()).isEqualTo(View.LAYER_TYPE_NONE);
        assertThat(seen(backdrop)).isEqualTo(Theme.P.bg);
    }
}
