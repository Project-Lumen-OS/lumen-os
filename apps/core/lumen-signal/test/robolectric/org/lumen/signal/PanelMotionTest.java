// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.signal;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Outline;
import android.graphics.Rect;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;

import com.google.common.collect.Range;

import java.util.concurrent.atomic.AtomicInteger;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.ShadowLooper;

/**
 * PanelMotion on a real Android 14 View tree (Robolectric, no device): the full panel grows out of the small card's
 * place with its content fading in, folding runs it backwards, the rounded clip is dropped at the end and the end
 * callback runs once; without Android's animations PanelMotion.on() is false.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@LooperMode(LooperMode.Mode.PAUSED)
public final class PanelMotionTest {
    private static final int W = 560, H = 900;
    private static final float RADIUS = 24f;

    @After
    public void animationsBack() {
        ValueAnimator.setDurationScale(1f);
    }

    /** The full panel's box with two rows, laid out at its size. */
    private static FrameLayout box() {
        Context c = RuntimeEnvironment.getApplication();
        FrameLayout box = new FrameLayout(c);
        box.addView(new View(c));
        box.addView(new View(c));
        box.measure(View.MeasureSpec.makeMeasureSpec(W, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(H, View.MeasureSpec.EXACTLY));
        box.layout(0, 0, W, H);
        return box;
    }

    private static Rect outline(View v) {
        Outline o = new Outline();
        v.getOutlineProvider().getOutline(v, o);
        Rect r = new Rect();
        assertThat(o.getRect(r)).isTrue();
        return r;
    }

    /** Runs the main looper's frames until {@code ms} have passed (idleFor would run the whole animation at once). */
    private static void advance(long ms) {
        long until = SystemClock.uptimeMillis() + ms;
        ShadowLooper main = shadowOf(Looper.getMainLooper());
        while (SystemClock.uptimeMillis() < until && !main.isIdle()) main.runOneTask();
    }

    @Test
    public void cardInSitsOnTheRightEdge() {
        assertThat(PanelMotion.cardIn(W, 440, 200, 136)).isEqualTo(new Rect(120, 136, 560, 336));
        assertThat(PanelMotion.cardIn(400, 440, 200, 0)).isEqualTo(new Rect(0, 0, 400, 200));
    }

    @Test
    public void growStartsAtTheCardAndEndsOpen() {
        FrameLayout box = box();
        Rect card = PanelMotion.cardIn(W, 440, 200, 136);
        AtomicInteger ends = new AtomicInteger();
        PanelMotion.grow(box, card, RADIUS, ends::incrementAndGet);

        assertThat(box.getClipToOutline()).isTrue();
        assertThat(outline(box)).isEqualTo(card);
        for (int i = 0; i < box.getChildCount(); i++) assertThat(box.getChildAt(i).getAlpha()).isEqualTo(0f);

        advance(PanelMotion.GROW_MS / 2);
        Rect mid = outline(box);
        assertThat(mid.left).isIn(Range.open(0, card.left));
        assertThat(mid.bottom).isIn(Range.open(card.bottom, H));
        assertThat(ends.get()).isEqualTo(0);

        advance(PanelMotion.GROW_MS);
        assertThat(ends.get()).isEqualTo(1);
        assertThat(box.getClipToOutline()).isFalse();
        assertThat(box.getOutlineProvider()).isSameInstanceAs(ViewOutlineProvider.BACKGROUND);
        for (int i = 0; i < box.getChildCount(); i++) assertThat(box.getChildAt(i).getAlpha()).isEqualTo(1f);
    }

    @Test
    public void foldRunsBackIntoTheCard() {
        FrameLayout box = box();
        Rect card = PanelMotion.cardIn(W, 440, 200, 136);
        AtomicInteger ends = new AtomicInteger();
        PanelMotion.fold(box, card, RADIUS, ends::incrementAndGet);

        assertThat(box.getClipToOutline()).isTrue();
        for (int i = 0; i < box.getChildCount(); i++) assertThat(box.getChildAt(i).getAlpha()).isEqualTo(1f);
        advance(PanelMotion.FOLD_MS / 2);
        Rect mid = outline(box);
        assertThat(mid.left).isIn(Range.open(0, card.left));
        assertThat(box.getChildAt(0).getAlpha()).isLessThan(1f);

        advance(PanelMotion.FOLD_MS);
        assertThat(ends.get()).isEqualTo(1);
        assertThat(box.getClipToOutline()).isFalse();
        for (int i = 0; i < box.getChildCount(); i++) assertThat(box.getChildAt(i).getAlpha()).isEqualTo(0f);
    }

    @Test
    public void growWithoutAnEndCallback() {
        FrameLayout box = box();
        PanelMotion.grow(box, PanelMotion.cardIn(W, 440, 200, 136), RADIUS, null);
        advance(PanelMotion.GROW_MS * 2);
        assertThat(box.getClipToOutline()).isFalse();
    }

    @Test
    public void offWhenAnimationsAreRemoved() {
        assertThat(PanelMotion.on()).isTrue();
        ValueAnimator.setDurationScale(0f);
        assertThat(PanelMotion.on()).isFalse();
        assertThat(ValueAnimator.areAnimatorsEnabled()).isFalse();
    }
}
