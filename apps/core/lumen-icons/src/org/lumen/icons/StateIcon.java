// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.icons;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.ColorStateList;
import android.view.View;
import android.view.animation.LinearInterpolator;
import android.widget.ImageView;

/**
 * An icon of this set on its own in one colour, that says how something goes: {@link #show} puts another one in its place. The arc
 * of a running job ({@code lumen_ic_progress}) turns, and only while it can be seen.
 */
public final class StateIcon extends ImageView {
    private ObjectAnimator turn;
    private boolean runs;

    public StateIcon(Context c, int icon, int color) {
        super(c);
        setFocusable(false);
        show(icon, color);
    }

    public void show(int icon, int color) {
        setImageResource(icon);
        setImageTintList(ColorStateList.valueOf(color));
        runs = icon == R.drawable.lumen_ic_progress;
        turn();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        turn();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        turn();
    }

    @Override
    public void onVisibilityAggregated(boolean seen) {
        super.onVisibilityAggregated(seen);
        turn();
    }

    private void turn() {
        boolean want = runs && isAttachedToWindow() && isShown();
        if (want == (turn != null)) return;
        if (want) {
            turn = ObjectAnimator.ofFloat(this, View.ROTATION, 0f, 360f);
            turn.setDuration(1000);   // theme: Motion.MS1000, one turn a second (no lumen-ui here: PublicModuleTest)
            turn.setRepeatCount(ValueAnimator.INFINITE);
            turn.setInterpolator(new LinearInterpolator());
            turn.start();
        } else {
            turn.cancel();
            turn = null;
            setRotation(0f);
        }
    }
}
