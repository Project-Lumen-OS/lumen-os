// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.search;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.view.View;

import org.lumen.home.R;
import org.lumen.home.ui.Theme;
import org.lumen.ui.theme.Theme.Alpha;

/** The round mic button: listening grows a soft ring with the voice level. */
final class MicView extends View {
    private final Paint mP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Drawable mIcon;
    private boolean mFocused, mListening;
    private float mLevel;

    MicView(Context c) {
        super(c);
        mIcon = c.getDrawable(R.drawable.ic_mic).mutate();
        setClickable(true);
    }

    void setFocusedState(boolean f) {
        mFocused = f;
        invalidate();
    }

    void setListening(boolean l) {
        mListening = l;
        mLevel = 0;
        invalidate();
    }

    void setLevel(float rmsDb) {
        mLevel = Math.max(0f, Math.min(1f, (rmsDb + 2f) / 12f));
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), r = w / 2f;
        if (mListening) {
            mP.setColor(Theme.alpha(Theme.P.accent, Alpha.TINT_HOME_B));
            c.drawCircle(r, r, r * (0.9f + 0.25f * mLevel), mP);
        }
        mP.setColor(mFocused || mListening ? Theme.P.focus : Theme.alpha(Theme.P.text1, Alpha.TINT_HOME_A));
        c.drawCircle(r, r, r * 0.86f, mP);
        int s = Theme.px(34), o = (int) (r - s / 2f);
        mIcon.setTint(mFocused || mListening ? Theme.P.onFocus : Theme.P.text1);
        mIcon.setBounds(o, o, o + s, o + s);
        mIcon.draw(c);
    }
}
