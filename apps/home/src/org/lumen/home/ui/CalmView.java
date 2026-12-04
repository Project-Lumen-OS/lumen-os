// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.lumen.ui.theme.Theme.Space;
import org.lumen.ui.theme.Theme.Type;
import org.lumen.ui.theme.Theme.Weight;
import org.lumen.ui.theme.Theme.Text;


/**
 * The calm screen's block (CalmBlock): greeting, the big clock (168/200, tabular digits), the day and
 * the weather. Shown when there is nothing to watch and no showcase (no network, no cache).
 */
public class CalmView extends LinearLayout {
    private final TextView mGreet, mClock, mDay, mWx;
    private final ImageView mWxIcon;
    private final View mDot;

    public CalmView(Context c) {
        super(c);
        setOrientation(VERTICAL);
        mGreet = new TextView(c);
        addView(mGreet);
        mClock = new TextView(c);
        LayoutParams cp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        cp.topMargin = Theme.px(Space.TEXT_GAP_HOME_CALM);
        addView(mClock, cp);
        LinearLayout day = new LinearLayout(c);
        day.setOrientation(HORIZONTAL);
        day.setGravity(Gravity.CENTER_VERTICAL);
        mDay = new TextView(c);
        day.addView(mDay);
        mDot = new View(c) {
            private final Paint mP = new Paint(Paint.ANTI_ALIAS_FLAG);

            @Override
            protected void onDraw(Canvas cv) {
                mP.setColor(Theme.TEXT3);
                cv.drawCircle(getWidth() / 2f, getHeight() / 2f, getWidth() / 2f, mP);
            }
        };
        LayoutParams dp = new LayoutParams(Theme.px(6), Theme.px(6));
        dp.setMarginStart(Theme.px(Space.ICON_GAP_HOME_B));
        dp.setMarginEnd(Theme.px(Space.ICON_GAP_HOME_B));
        day.addView(mDot, dp);
        mWxIcon = new ImageView(c);
        day.addView(mWxIcon, new LayoutParams(Theme.px(32), Theme.px(32)));
        mWx = new TextView(c);
        LayoutParams wp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        wp.setMarginStart(Theme.px(Space.ICON_GAP_HOME_STATUS));
        day.addView(mWx, wp);
        LayoutParams lp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        lp.topMargin = Theme.px(Space.ROW_GAP_HOME_A);
        addView(day, lp);
        restyle();
    }

    public void restyle() {
        Theme.text(mGreet, Text.BODY, Theme.TEXT2);
        Theme.text(mClock, Text.CLOCK, Theme.TEXT1);
        mClock.setFontFeatureSettings("tnum");
        mClock.setLineHeight(Theme.px(Text.CLOCK.size));
        Theme.text(mDay, Text.CAPTION, Theme.TEXT2);
        Theme.text(mWx, Text.CAPTION, Theme.TEXT2);
        mWxIcon.setColorFilter(Theme.TEXT2);
        mDot.invalidate();
    }

    public void set(String greeting, String clock, String day) {
        mGreet.setText(greeting);
        mClock.setText(clock);
        mDay.setText(day);
    }

    public void setWeather(int icon, String text) {
        boolean on = icon != 0 && text != null && !text.isEmpty();
        mDot.setVisibility(on ? VISIBLE : GONE);
        mWxIcon.setVisibility(on ? VISIBLE : GONE);
        mWx.setVisibility(on ? VISIBLE : GONE);
        if (on) {
            mWxIcon.setImageResource(icon);
            mWx.setText(text);
        }
    }
}
