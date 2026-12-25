// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import org.lumen.icons.KeyHintView;
import org.lumen.menu.FocusChart;
import org.lumen.projector.R;
import org.lumen.ui.theme.Theme;
import org.lumen.ui.theme.Ui;

/**
 * The manual focus, its picture and its keys, the same in every window it lives in: the tool window of the overlay projectors
 * (ManualFocusWindow) and the panel of the MT9681 family (FocusPanel). A small bar at the bottom over the picture, and behind it
 * the stock's focus chart where the model has one.
 *
 * <p>Keys, as the stock FocusAdjust: LEFT and RIGHT move the lens while they are held, and turn the rings of the chart; the volume
 * keys pass; any other key stops the lens and closes. OK shows or hides the chart (a tester, 2026-11-27), and the bar says so. No
 * timer closes it, unlike the stock (3 s after the last key): that is meant (2026-11-28).
 */
public final class FocusCard {
    /** The focus motor. */
    public interface Lens {
        /** {@link #LEFT} or {@link #RIGHT} went down. */
        void start(int way);

        /** It is still held. */
        void feed();

        void stop();
    }

    public enum Answer { USED, PASSES, CLOSES }

    /** The numbers of the vendors. */
    public static final int LEFT = 1, RIGHT = 0;

    private final Lens lens;
    private final FrameLayout view;
    private final FocusChartView chart;

    public FocusCard(Context app, Lens lens) {
        this.lens = lens;
        view = new FrameLayout(app);
        view.setFocusableInTouchMode(true);                                   // the activity host gives the keys to a view with the focus
        view.setDefaultFocusHighlightEnabled(false);
        String style = FocusChart.style(MenuController.profile(app));
        chart = new FocusChartView(app, FocusChart.drawn(style));
        chart.setVisibility(FocusChart.shownAtOpen(style) ? View.VISIBLE : View.GONE);
        view.addView(chart, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        view.addView(bar(app), below(app));
    }

    public View view() { return view; }

    private static View bar(Context c) {
        KeyHintView bar = new KeyHintView(c);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Theme.Color.KEY_HINT_BG);
        bg.setCornerRadius(Ui.boxDp(c, Theme.Radius.CHIP_FOCUS / 2));
        bg.setStroke(Ui.boxDp(c, Theme.Stroke.W2 / 2), Theme.Color.KEY_HINT_EDGE);
        bar.setBackground(bg);
        int h = Ui.boxDp(c, Theme.Space.CHIP_PAD_H_FOCUS / 2), v = Ui.boxDp(c, Theme.Space.CHIP_PAD_V_FOCUS / 2);
        bar.setPaddingRelative(h, v, h, v);
        bar.setTextColor(Theme.Color.KEY_HINT_TEXT);
        bar.setTextSize(TypedValue.COMPLEX_UNIT_PX, Ui.sizeSp(c, Theme.Text.HINT));
        bar.setText(c.getString(R.string.manual_focus_panel) + "     " + c.getString(R.string.lumen_focus_chart_hint));
        return bar;
    }

    private static FrameLayout.LayoutParams below(Context c) {
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        lp.bottomMargin = Ui.boxDp(c, Theme.Space.EDGE / 2);
        return lp;
    }

    /** One key of the window. */
    public Answer key(KeyEvent ev) {
        int code = ev.getKeyCode();
        boolean down = ev.getAction() == KeyEvent.ACTION_DOWN, first = down && ev.getRepeatCount() == 0;
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                boolean left = code == KeyEvent.KEYCODE_DPAD_LEFT;
                if (first) lens.start(left ? LEFT : RIGHT);
                else if (down) lens.feed();
                else lens.stop();                                  // any UP, also a cancelled one
                if (down) chart.turn(left ? 1 : -1);
                return Answer.USED;
            case KeyEvent.KEYCODE_VOLUME_UP:
            case KeyEvent.KEYCODE_VOLUME_DOWN:
            case KeyEvent.KEYCODE_VOLUME_MUTE:
                return Answer.PASSES;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
                // at the DOWN: the UP of the press that opened the window does nothing
                if (first) chart.setVisibility(chart.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE);
                return Answer.USED;
            case KeyEvent.KEYCODE_UNKNOWN:
                // a scancode that no layout knows (the report of weak batteries was one) never reaches a window of the stock
                return Answer.USED;
            default:
                if (!down) return Answer.USED;                     // the UP of the key that closes stays here too
                lens.stop();
                return Answer.CLOSES;
        }
    }
}
