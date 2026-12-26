// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.eye;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.lumen.ui.theme.TextStyle;
import org.lumen.ui.theme.Theme;
import org.lumen.ui.theme.ThemeColor;
import org.lumen.ui.theme.Ui;

/**
 * The eye protection window, one look on every model where Lumen draws it (README.md): black, a disc with an eye, a title,
 * a text and a key hint at the bottom. The places are those of the stock card HDNativeUI_MultTof, in design px (1920 wide).
 * It only shows: the window, the keys and the moment it goes belong to the app that puts it up.
 */
public final class EyeMaskView extends FrameLayout {
    /** The disc, the eye on it, and how wide a text and the hint may get. */
    private static final int DISC = 128, EYE = 64, TEXT_W = 1400, HINT_W = 1600;

    /** {@code hint}: what the keys do, null where no key does anything. */
    public EyeMaskView(Context c, CharSequence title, CharSequence text, CharSequence hint) { this(c, title, text, hint, false); }

    /** {@code seen}: a camera has to see who stands in front of the lens, so the screen is as grey as the stock card for it. */
    public EyeMaskView(Context c, CharSequence title, CharSequence text, CharSequence hint, boolean seen) {
        super(c);
        setBackgroundColor(seen ? Theme.Color.EYE_MASK_SEEN : Theme.Color.BLACK);

        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.addView(new Disc(c), new LinearLayout.LayoutParams(Ui.px(c, DISC), Ui.px(c, DISC)));
        TextView head = text(c, title, Theme.Text.EYE_MASK, Theme.Color.EYE_MASK_TITLE, TEXT_W);
        head.setTypeface(Ui.font(c, Theme.Text.EYE_MASK));
        col.addView(head, below(Ui.px(c, Theme.Space.ITEM_GAP_EYE_MASK_MASK_A)));
        col.addView(text(c, text, Theme.Text.EYE_MASK_TEXT, Theme.Color.EYE_MASK_TEXT, TEXT_W),
                below(Ui.px(c, Theme.Space.ITEM_GAP_EYE_MASK_MASK)));
        LayoutParams middle = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        middle.bottomMargin = Ui.px(c, Theme.Space.ROW_GAP_EYE_MASK);     // a little above the middle, as stock
        addView(col, middle);

        if (hint == null) return;
        LayoutParams foot = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        foot.bottomMargin = Ui.px(c, Theme.Space.TEXT_GAP_EYE_MASK);
        addView(text(c, hint, Theme.Text.EYE_MASK_HINT, Theme.Color.EYE_MASK_HINT, HINT_W), foot);
    }

    /** A text in the middle, as many lines as it needs (the reasons of LumenEyeGuard are long). */
    private static TextView text(Context c, CharSequence s, TextStyle style, @ThemeColor int color, int maxW) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextColor(color);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, Ui.size(c, style));
        t.setGravity(Gravity.CENTER);
        t.setMaxWidth(Ui.px(c, maxW));
        return t;
    }

    private static LinearLayout.LayoutParams below(int gap) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = gap;
        return lp;
    }

    /** The disc and our own line drawing of an eye on it: almond, iris, pupil and three lashes, on a grid of 24. */
    private static final class Disc extends View {
        private static final float GRID = 24f, LINE = 1.6f;
        private final Paint disc = new Paint(Paint.ANTI_ALIAS_FLAG), fill = new Paint(Paint.ANTI_ALIAS_FLAG),
                line = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path eye = new Path();

        Disc(Context c) {
            super(c);
            disc.setColor(Theme.Color.EYE_MASK_DISC);
            fill.setColor(Theme.Color.EYE_MASK_EYE);
            line.setColor(Theme.Color.EYE_MASK_EYE);
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeWidth(LINE);
            line.setStrokeCap(Paint.Cap.ROUND);
            line.setStrokeJoin(Paint.Join.ROUND);
            eye.moveTo(2.5f, 13f);
            eye.cubicTo(5f, 8.6f, 8.4f, 6.8f, 12f, 6.8f);
            eye.cubicTo(15.6f, 6.8f, 19f, 8.6f, 21.5f, 13f);
            eye.cubicTo(19f, 17.4f, 15.6f, 19.2f, 12f, 19.2f);
            eye.cubicTo(8.4f, 19.2f, 5f, 17.4f, 2.5f, 13f);
            eye.close();
            eye.addCircle(12f, 13f, 3.2f, Path.Direction.CW);
            eye.moveTo(12f, 3.2f);
            eye.lineTo(12f, 4.9f);
            eye.moveTo(6.6f, 4.6f);
            eye.lineTo(7.5f, 6.1f);
            eye.moveTo(17.4f, 4.6f);
            eye.lineTo(16.5f, 6.1f);
        }

        @Override protected void onDraw(Canvas canvas) {
            float r = getWidth() / 2f, size = (float) getWidth() * EYE / DISC;
            canvas.drawCircle(r, r, r, disc);
            canvas.save();
            canvas.translate(r - size / 2f, r - size / 2f);
            canvas.scale(size / GRID, size / GRID);
            canvas.drawPath(eye, line);
            canvas.drawCircle(12f, 13f, 1.4f, fill);
            canvas.restore();
        }
    }
}
