// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.remote.art;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.view.View;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;

import org.lumen.ui.theme.Theme;

/**
 * The XGIMI remote with the keys to press: on the remote step of Lumen Setup and in the prompt about a lost remote. Stacked
 * vector layers with one viewport: the neutral remote (a lighter one on the dark theme), a warm glow and the lit Back and Home
 * keys, and the lit OK key with its halo. While searching only the alpha of the glow pulses (the vectors are drawn once, nothing
 * is redrawn for a frame). Once connected the lit keys and the glow fade out, and while OK is waited for ({@link #setAwaitOk})
 * the OK layer pulses the same way. The pulse runs only while attached and visible. For a remote with other keys to hold ({@link PairKeys}) nothing
 * is lit until OK is waited for: the text beside it names them.
 */
public final class RemoteArt extends FrameLayout {
    private static final long PULSE_MS = 1_100;

    private final ImageView mGlow;
    private final ImageView mKeys;
    private final ImageView mOk;
    private ObjectAnimator mPulse;
    private View mPulsing;
    private boolean mConnected;
    private boolean mAwaitOk;
    private boolean mLost;
    /** Back and Home are the keys to hold. */
    private final boolean mBackHome = PairKeys.ofThisProjector() == PairKeys.BACK_HOME;

    /** {@code dark}: on the dark theme. */
    public RemoteArt(Context c, boolean dark) {
        super(c);
        setClipChildren(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        layer(c, dark ? R.drawable.lumen_remote_xgimi_dark : R.drawable.lumen_remote_xgimi);   // dark: lighter body and rim
        mGlow = layer(c, R.drawable.lumen_remote_xgimi_glow);
        mKeys = layer(c, R.drawable.lumen_remote_xgimi_keys);
        mOk = layer(c, R.drawable.lumen_remote_xgimi_ok);
        mOk.setAlpha(0f);
        if (!mBackHome) {
            mGlow.setVisibility(GONE);
            mKeys.setVisibility(GONE);
        }
    }

    private ImageView layer(Context c, int res) {
        ImageView v = new ImageView(c);
        v.setImageResource(res);
        v.setScaleType(ImageView.ScaleType.FIT_CENTER);
        addView(v, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        return v;
    }

    public void setConnected(boolean c) {
        if (mConnected == c) return;
        mConnected = c;
        mKeys.animate().alpha(c ? 0f : 1f).setDuration(Theme.Motion.MS320).start();
        if (c) mGlow.animate().alpha(0f).setDuration(Theme.Motion.MS320).start();
        update();
    }

    /** No remote found in time: only the remote, dimmed, nothing lit. */
    public void setLost(boolean lost) {
        if (mLost == lost) return;
        mLost = lost;
        stopPulse();
        animate().alpha(lost ? Theme.Alpha.DIM_SETUP_LOST : 1f).setDuration(Theme.Motion.MS320).start();
        mGlow.animate().alpha(lost || mConnected ? 0f : 1f).setDuration(Theme.Motion.MS320).start();
        mKeys.animate().alpha(lost || mConnected ? 0f : 1f).setDuration(Theme.Motion.MS320).start();
        update();
    }

    /** Light the OK key and pulse it (the step waits for OK on the remote); false fades it out. */
    public void setAwaitOk(boolean a) {
        if (mAwaitOk == a) return;
        mAwaitOk = a;
        if (!a) mOk.animate().alpha(0f).setDuration(Theme.Motion.MS320).start();
        update();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        update();
    }

    @Override
    protected void onDetachedFromWindow() {
        stopPulse();
        super.onDetachedFromWindow();
    }

    @Override
    public void onVisibilityAggregated(boolean visible) {
        super.onVisibilityAggregated(visible);
        update();
    }

    private void update() {
        View target = mLost ? null : !mConnected ? (mBackHome ? mGlow : null) : mAwaitOk ? mOk : null;
        boolean want = target != null && isAttachedToWindow() && isShown();
        if (want && mPulsing != target) stopPulse();
        if (want && mPulse == null) {
            target.animate().cancel();
            mPulse = ObjectAnimator.ofFloat(target, View.ALPHA, target == mOk ? 0.45f : 0.15f, 1f);
            mPulse.setDuration(PULSE_MS);
            mPulse.setRepeatMode(ValueAnimator.REVERSE);
            mPulse.setRepeatCount(ValueAnimator.INFINITE);
            mPulse.setInterpolator(new AccelerateDecelerateInterpolator());
            mPulsing = target;
            mPulse.start();
        } else if (!want) {
            stopPulse();
        }
    }

    private void stopPulse() {
        if (mPulse == null) return;
        mPulse.cancel();
        mPulse = null;
        if (mPulsing == mGlow && !mConnected) mGlow.setAlpha(Theme.Alpha.GLOW);
        if (mPulsing == mOk && mAwaitOk) mOk.setAlpha(1f);   // lit, just not pulsing (detached / hidden)
        mPulsing = null;
    }
}
