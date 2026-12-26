// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.sky;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.text.format.DateFormat;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextClock;
import android.widget.TextView;

import org.lumen.home.weather.Weather;
import org.lumen.ui.Palette;
import org.lumen.ui.theme.TextStyle;
import org.lumen.ui.theme.Theme;
import org.lumen.ui.theme.Theme.Color;
import org.lumen.ui.theme.Theme.Elevation;
import org.lumen.ui.theme.Theme.Space;
import org.lumen.ui.theme.Ui;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * The clock of Lumen's screensavers, bottom left (prototype D_Saver): the big clock (Prata, thin) and under it the date
 * with the temperature Home already has. One look for the living sky ({@link SkyDreamService}) and the photo
 * screensavers (org.lumen.home.photos: Photos, and Gallery with the clock bottom right). Also the line style of the screensavers' other texts ({@link #style}).
 */
public final class DreamClock {
    private static final int TEXT = Color.NIGHT_TEXT;
    private static final int DATE = Color.NIGHT_DATE;                         // D_Saver date line
    private static final int SHADOW = Color.BLACK_SHADOW;
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;
    /** The strength of the bottom scrim the clock reads on (D_Saver: 0.7; SkyView.setScrim). */
    public static final float SCRIM = 0.7f;

    private final Context c;
    private final float scale;
    private final LinearLayout col;
    private final TextClock mClock;
    private final TextView mDate;

    /** {@code scale}: the screen's long side over 1920 (the screensavers draw at design size times this). */
    public DreamClock(Context c, float scale) {
        this.c = c;
        this.scale = scale;
        col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        // it registers for the time with its own context. That of a screensaver may end before the window does, and takes the receiver with it
        mClock = new TextClock(c.getApplicationContext());
        Locale loc = Locale.getDefault();
        mClock.setFormat24Hour(DateFormat.getBestDateTimePattern(loc, "Hm"));
        mClock.setFormat12Hour(noAmPm(DateFormat.getBestDateTimePattern(loc, "hm")));
        style(mClock, Theme.Text.DISPLAY_SKY_CLOCK, false, TEXT);
        col.addView(mClock, new LinearLayout.LayoutParams(WRAP, WRAP));
        mDate = new TextView(c);
        style(mDate, Theme.Text.BODY, true, DATE);
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(WRAP, WRAP);
        dl.topMargin = px(Space.TEXT_GAP);
        col.addView(mDate, dl);
    }

    /** The clock and date column, placed bottom left of {@code root}. */
    public void addTo(FrameLayout root) {
        addTo(root, false);
    }

    /** The clock and date column bottom left of {@code root}, or bottom right ({@code end}: the Gallery), lined up there. */
    public void addTo(FrameLayout root, boolean end) {
        FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM | (end ? Gravity.END : Gravity.START));
        if (end) cl.setMarginEnd(px(Space.EDGE_SKY_CAPL_A));
        else cl.setMarginStart(px(Space.EDGE_SKY_CAPL_A));
        cl.bottomMargin = px(Space.EDGE);
        col.setGravity(end ? Gravity.END : Gravity.START);
        root.addView(col, cl);
    }

    /**
     * The living sky's bottom scrim at the screensavers' strength, for a screensaver without the sky (Photos): the
     * same band SkyView draws under the clock, full width, from the bottom up. Add it under the clock.
     */
    public View bottomScrim(final int bg) {
        return new View(c) {
            private final Paint p = new Paint(Paint.DITHER_FLAG);
            private float top;

            @Override
            protected void onSizeChanged(int w, int h, int ow, int oh) {
                top = h - SkyPainter.SCRIM_H * SCRIM * scale;
                p.setShader(new LinearGradient(0, h, 0, top,
                        new int[] {Palette.alpha(bg, SCRIM), Palette.alpha(bg, SCRIM), Palette.alpha(bg, 0f)},
                        new float[] {0, SkyPainter.SCRIM_SOLID, 1}, Shader.TileMode.CLAMP));
            }

            @Override
            protected void onDraw(Canvas cv) {
                cv.drawRect(0, top, getWidth(), getHeight(), p);
            }
        };
    }

    /** The date line: weekday, day and month in the locale's order, then the temperature when there is one. */
    public void update(Weather.Now n) {
        Locale loc = Locale.getDefault();
        String d = new SimpleDateFormat(DateFormat.getBestDateTimePattern(loc, "EEEEdMMMM"), loc).format(new Date());
        if (!d.isEmpty()) d = d.substring(0, 1).toUpperCase(loc) + d.substring(1);
        if (n != null && n.temp != null && !n.temp.isEmpty()) d = d + " · " + n.temp;
        mDate.setText(d);
    }

    /**
     * The locale's 12-hour pattern without the day period, kept out of the big clock: 'a' outside quoted
     * text goes, and the spaces around it (ICU puts a narrow no-break space before it, which trim()
     * keeps); 'K' (0..11, Japanese) becomes 'h' so 12:30 is not shown as 0:30.
     */
    static String noAmPm(String p) {
        StringBuilder b = new StringBuilder(p.length());
        boolean quoted = false;
        for (int i = 0; i < p.length(); i++) {
            char ch = p.charAt(i);
            if (ch == '\'') quoted = !quoted;
            if (!quoted && ch == 'a') continue;
            b.append(!quoted && ch == 'K' ? 'h' : ch);
        }
        int s = 0, e = b.length();
        while (s < e && Character.isSpaceChar(b.charAt(s))) s++;
        while (e > s && Character.isSpaceChar(b.charAt(e - 1))) e--;
        return s < e ? b.substring(s, e) : p;
    }

    /** A line of a screensaver in a role; {@code follows} = it follows the user's text size (Ui.sizeSp). */
    public void style(TextView t, TextStyle s, boolean follows, int color) {
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, follows ? Ui.sizeSp(c, s) : s.size * scale);
        t.setTypeface(Ui.font(c, s));
        if (s.tracking != 0f) t.setLetterSpacing(s.tracking);
        t.setTextColor(color);
        t.setIncludeFontPadding(false);
        t.setSingleLine(true);
        t.setShadowLayer(Elevation.E12 * scale, 0, Elevation.E2 * scale, SHADOW);
        t.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
    }

    public int px(float design) {
        return Math.round(design * scale);
    }
}
