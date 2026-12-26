// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.View;
import android.view.animation.Interpolator;
import android.view.ViewOutlineProvider;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.lumen.home.R;
import org.lumen.ui.FocusRing;
import org.lumen.ui.Grid;
import org.lumen.ui.RingPaint;
import org.lumen.ui.theme.Curves;
import org.lumen.ui.theme.Theme.Alpha;
import org.lumen.ui.theme.Theme.Color;
import org.lumen.ui.theme.Theme.Elevation;
import org.lumen.ui.theme.Theme.Focus;
import org.lumen.ui.theme.Theme.Motion;
import org.lumen.ui.theme.Theme.Radius;
import org.lumen.ui.theme.Theme.Space;
import org.lumen.ui.theme.Theme.Type;
import org.lumen.ui.theme.Theme.Weight;
import org.lumen.ui.theme.Theme.Text;

/**
 * The shelf of the Витрина (Home A): bottom left over the art, 9 columns wide. Eyebrow (the app's icon, \"Lumen Play ·
 * Продолжить просмотр\", 22/600), the title once (80/88, 700, one line), the season line (28/36, 600), the progress
 * bar with the time left (24/32), the buttons Продолжить / Подробнее (64 high, pill). Over art every text is white
 * with a soft shadow; on the bare field (no art) it takes the theme's ink. A focused button turns white (on the bare
 * field the theme's focus colour), grows to 1.06, casts a shadow and wears the accent ring, in 260 ms.
 */
public class ShelfView extends LinearLayout {
    public static final int BUTTON_H = 64;
    /** The tag of the first button; the second one has the next number. */
    public static final int BUTTON_TAG = 10;
    static final int EYEBROW_H = 32, BADGE = 32, TITLE_LINE = 88, META_LINE = 36,
            LINE = 32, BAR_W = 248, BAR_H = 6;
    private static final float FOCUS_SCALE = Focus.HERO_BUTTON;

    private final LinearLayout mEyebrow, mProgressLine, mButtons;
    private final ImageView mBadge;
    private final TextView mEyebrowText, mTitle, mMeta, mLeft;
    private final TextView[] mBtn = new TextView[2];
    private final RingPaint mRing = new RingPaint();
    private final Bar mBar;
    private final Dots mDots;
    private static final int DOTS_W = 200;
    private int mFocus = -1;
    private boolean mOnArt = true;
    private Bitmap mBadgeBmp;
    private CharSequence mEyebrowApp = "", mEyebrowTail = "";

    public ShelfView(Context c, View.OnClickListener click) {
        super(c);
        setOrientation(VERTICAL);
        setClipChildren(false);
        setClipToPadding(false);
        mEyebrow = new LinearLayout(c);
        mEyebrow.setOrientation(HORIZONTAL);
        mEyebrow.setGravity(Gravity.CENTER_VERTICAL);
        mBadge = new ImageView(c);
        mBadge.setScaleType(ImageView.ScaleType.CENTER_CROP);
        mBadge.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View v, Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), Theme.pxf(Radius.BAR_HOME));
            }
        });
        mBadge.setClipToOutline(true);
        LayoutParams bp = new LayoutParams(Theme.px(BADGE), Theme.px(BADGE));
        bp.setMarginEnd(Theme.px(Space.ICON_GAP_HOME_A));
        mEyebrow.addView(mBadge, bp);
        mEyebrowText = new TextView(c);
        mEyebrowText.setSingleLine(true);
        mEyebrow.addView(mEyebrowText);
        addView(mEyebrow, new LayoutParams(LayoutParams.WRAP_CONTENT, Theme.px(EYEBROW_H)));
        // Android puts a line's whole height under its first baseline, CSS splits it: 9 here is the mock's 16
        mTitle = text(c, Space.ITEM_GAP_HOME_TITLE);
        mMeta = text(c, Space.ITEM_GAP);
        mProgressLine = new LinearLayout(c);
        mProgressLine.setOrientation(HORIZONTAL);
        mProgressLine.setGravity(Gravity.CENTER_VERTICAL);
        mBar = new Bar(c);
        LayoutParams barLp = new LayoutParams(Theme.px(BAR_W), Theme.px(BAR_H));
        barLp.setMarginEnd(Theme.px(Space.ITEM_GAP));
        mProgressLine.addView(mBar, barLp);
        mLeft = new TextView(c);
        mLeft.setSingleLine(true);
        mProgressLine.addView(mLeft);
        LayoutParams pl = new LayoutParams(LayoutParams.MATCH_PARENT, Theme.px(LINE));
        pl.topMargin = Theme.px(Space.ROW_GAP_HOME_TOP);
        addView(mProgressLine, pl);
        mButtons = new LinearLayout(c);
        mButtons.setOrientation(HORIZONTAL);
        mButtons.setClipChildren(false);
        mButtons.setClipToPadding(false);
        LayoutParams blp = new LayoutParams(LayoutParams.WRAP_CONTENT, Theme.px(BUTTON_H));
        blp.topMargin = Theme.px(Space.SECTION_GAP_HOME_B);
        addView(mButtons, blp);
        int[] icons = { org.lumen.icons.R.drawable.lumen_ic_play, org.lumen.icons.R.drawable.lumen_ic_info };
        int[] labels = { R.string.hero_resume, R.string.hero_more };
        for (int i = 0; i < 2; i++) {
            final int k = i;
            TextView b = new TextView(c) {
                @Override
                public void draw(Canvas cv) {
                    super.draw(cv);
                    float r = Theme.pxf(BUTTON_H / 2f);
                    mRing.draw(cv, Theme.P.focusRing, 0, 0, getWidth(), getHeight(), r, Theme.pxf(1f), getScaleX(),
                            FocusRing.alpha(k == mFocus, 1f));
                }
            };
            b.setGravity(Gravity.CENTER_VERTICAL);
            b.setText(labels[i]);
            b.setSingleLine(true);
            b.setCompoundDrawablePadding(Theme.px(Space.ICON_GAP_HOME_A));
            Drawable d = c.getDrawable(icons[i]).mutate();
            int s = Theme.px(i == 0 ? 34 : 30);
            d.setBounds(0, 0, s, s);
            b.setCompoundDrawablesRelative(d, null, null, null);
            b.setPaddingRelative(Theme.px(Space.BUTTON_PAD_H_HOME_START), 0, Theme.px(Space.BUTTON_PAD_H_HOME_END), 0);
            b.setTag(BUTTON_TAG + i);
            b.setOnClickListener(click);
            b.setFocusable(false); // the focus is Home's own (FocusMap), the framework never holds it on a button
            LayoutParams lp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT);
            if (i > 0) lp.setMarginStart(Theme.px(Space.ICON_GAP));
            mButtons.addView(b, lp);
            mBtn[i] = b;
        }
        mDots = new Dots(c);
        mDots.setVisibility(GONE);
        LayoutParams dl = new LayoutParams(Theme.px(DOTS_W), Theme.px(10));
        dl.setMarginStart(Theme.px(Space.ICON_GAP_HOME_C));
        dl.gravity = Gravity.CENTER_VERTICAL;
        mButtons.addView(mDots, dl);
        restyle();
    }

    private TextView text(Context c, int top) {
        TextView t = new TextView(c);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        LayoutParams lp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        lp.topMargin = Theme.px(top);
        addView(t, lp);
        return t;
    }

    /** The small shelf of a look (Minimal, or rows of apps taking the room): a smaller title, no season line. */
    private static final int TITLE_SMALL_LINE = 60;
    private boolean mSmall;

    public void setSmall(boolean small) {
        if (small == mSmall) return;
        mSmall = small;
        if (small) mMeta.setVisibility(GONE);
        restyle();
    }

    /** White over art, the theme's ink on the bare field. */
    public void setInk(boolean onArt) {
        if (onArt == mOnArt) return;
        mOnArt = onArt;
        restyle();
    }

    public void restyle() {
        int t1 = mOnArt ? Theme.WHITE : Theme.TEXT1, t2 = mOnArt ? Color.WHITE_MUTED_HOME_B : Theme.TEXT2,
                t3 = mOnArt ? Color.WHITE_MUTED_HOME_A : Theme.TEXT2;
        Theme.text(mEyebrowText, Text.SECTION, t2);
        mEyebrowText.setLineHeight(Theme.px(28));
        setEyebrowText();
        Theme.text(mTitle, mSmall ? Text.HERO_SMALL : Text.HERO, t1);
        mTitle.setLineHeight(Theme.px(mSmall ? TITLE_SMALL_LINE : TITLE_LINE));
        Theme.text(mMeta, Text.BODY_STRONG, t1);
        mMeta.setLineHeight(Theme.px(META_LINE));
        Theme.text(mLeft, Text.CAPTION, t3);
        mLeft.setLineHeight(Theme.px(LINE));
        mLeft.setFontFeatureSettings("tnum");
        if (mOnArt) {
            mTitle.setShadowLayer(Theme.pxf(Elevation.E12), 0, Theme.pxf(Elevation.E2), Color.BLACK_SHADOW_HOME_TITLE);
            mMeta.setShadowLayer(Theme.pxf(Elevation.E8), 0, Theme.pxf(1), Color.BLACK_SHADOW_HOME_META);
        } else {
            mTitle.setShadowLayer(0, 0, 0, 0);
            mMeta.setShadowLayer(0, 0, 0, 0);
        }
        for (TextView b : mBtn) Theme.text(b, Text.BUTTON, Theme.WHITE);
        mBar.invalidate();
        mDots.invalidate();
        setButtonFocus(mFocus, false);
    }

    private void setEyebrowText() {
        SpannableStringBuilder b = new SpannableStringBuilder(mEyebrowApp);
        if (mEyebrowTail.length() > 0) {
            if (b.length() > 0) {
                int s = b.length();
                b.append("  ·  ");
                int col = mOnArt ? Color.WHITE_MUTED_HOME_EYEBROW_TEXT : Theme.TEXT3;
                b.setSpan(new ForegroundColorSpan(col), s, b.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            b.append(mEyebrowTail);
        }
        mEyebrowText.setText(b);
    }

    /**
     * A Continue item: the app (its icon comes through {@link #setBadge}), \"Продолжить просмотр\", the title ONCE,
     * the season line, the time left beside the bar; the buttons only on a hero page (not over a Continue row).
     */
    public void showItem(String app, String tail, String title, String season, String left, int progress, boolean buttons,
                         boolean resume) {
        mEyebrowApp = app == null ? "" : app;
        mEyebrowTail = tail == null ? "" : tail;
        setEyebrowText();
        mTitle.setText(title);
        mMeta.setText(season);
        mMeta.setVisibility(mSmall || season == null || season.isEmpty() ? GONE : VISIBLE);
        mLeft.setText(left);
        mBar.set(progress);
        mBar.setVisibility(progress >= 0 ? VISIBLE : GONE);
        boolean line = progress >= 0 || (left != null && !left.isEmpty());
        mProgressLine.setVisibility(line ? VISIBLE : GONE);
        mBtn[0].setText(resume ? R.string.hero_resume : R.string.hero_watch);
        mButtons.setVisibility(buttons ? VISIBLE : GONE);
    }

    /** A showcase page (TMDB): \"Сейчас популярно\", the title, its line, the watch button ({@code watch}) / Подробнее. */
    public void showFeature(String eyebrow, String title, String meta, String watch) {
        mEyebrowApp = "";
        mEyebrowTail = eyebrow == null ? "" : eyebrow;
        setEyebrowText();
        mTitle.setText(title);
        mMeta.setText(meta);
        mMeta.setVisibility(mSmall || meta == null || meta.isEmpty() ? GONE : VISIBLE);
        mProgressLine.setVisibility(GONE);
        if (watch == null || watch.isEmpty()) mBtn[0].setText(R.string.hero_watch);
        else mBtn[0].setText(watch);
        mButtons.setVisibility(VISIBLE);
    }

    /**
     * The app icon before the eyebrow: the icon, an empty slot of the same size while it loads ({@code slot}), or none
     * (a showcase page). Unchanged values touch nothing, so the eyebrow never shifts.
     */
    public void setBadge(Bitmap b, boolean slot) {
        if (b != mBadgeBmp) {
            mBadgeBmp = b;
            mBadge.setImageBitmap(b);
        }
        int v = b != null ? VISIBLE : slot ? INVISIBLE : GONE;
        if (mBadge.getVisibility() != v) mBadge.setVisibility(v);
    }

    /** Button in focus: -1 none, 0 Продолжить / Смотреть, 1 Подробнее. */
    public void setButtonFocus(int i, boolean animate) {
        mFocus = i;
        for (int k = 0; k < 2; k++) {
            TextView b = mBtn[k];
            boolean f = k == i;
            GradientDrawable g = new GradientDrawable();
            g.setCornerRadius(Theme.pxf(BUTTON_H / 2f));
            int bg, fg;
            if (mOnArt) {
                bg = f ? Theme.WHITE : Color.WHITE_TINT_HOME_BUTTON_FOCUS;
                fg = f ? Color.INK_ON_WHITE : Theme.WHITE;
            } else {
                bg = f ? Theme.FOCUS : Theme.dark() ? Color.WHITE_TINT : Theme.SURFACE;
                fg = f ? Theme.ON_FOCUS : Theme.TEXT1;
            }
            g.setColor(bg);
            b.setBackground(g);
            b.setTextColor(fg);
            Drawable d = b.getCompoundDrawablesRelative()[0];
            if (d != null) d.setTint(fg);
            b.setElevation(f ? Theme.pxf(Elevation.E14) : !mOnArt && !Theme.dark() ? Theme.pxf(Elevation.E2) : 0);
            b.invalidate(); // the accent ring (draw) follows mFocus
            float s = f && Theme.animations() ? FOCUS_SCALE : 1f;
            b.animate().scaleX(s).scaleY(s).setDuration(animate ? Motion.SHOWCASE : 0).setInterpolator(Curves.EASE_OUT)
                    .start();
        }
    }

    /** The title's width in columns: 9, or 7 beside the sharp frame of small art (column 9), so they never touch. */
    public void setTitleColumns(int cols) {
        int w = Theme.px(Grid.span(cols));
        if (mTitle.getMaxWidth() != w) mTitle.setMaxWidth(w);
    }

    /** The hero's pages: dots after the buttons (10 x 10, the current one 34 wide), only from 2 pages. */
    public void setPages(int page, int pages) {
        mDots.set(page, pages);
    }

    /**
     * A new page's text, apart from the art's change: the old text fades out (220 ms), {@code bind} puts the new one
     * in, it fades in (480 ms). At once without animations or before the first layout. While it runs
     * {@link #swapping} is true: the caller must not bind meanwhile, the end binds the page current then.
     */
    public void swapText(Runnable bind) {
        animate().cancel();
        if (!Theme.animations() || !isLaidOut() || getVisibility() != VISIBLE) {
            mSwapping = false;
            bind.run();
            setAlpha(1f);
            return;
        }
        mSwapping = true;
        animate().alpha(0f).setDuration(Motion.HERO_TEXT_OUT).setInterpolator(TEXT_OUT).withEndAction(() -> {
            mSwapping = false;
            bind.run();
            animate().alpha(1f).setDuration(Motion.HERO_TEXT_IN).setInterpolator(Theme.DECEL).start();
        }).start();
    }

    public boolean swapping() {
        return mSwapping;
    }

    private static final Interpolator TEXT_OUT = Curves.ACCEL;
    private boolean mSwapping;

    /** Design height of the shelf with its buttons (for the Continue row variant without them, minus the buttons). */
    public static int designHeight(boolean buttons) {
        int h = EYEBROW_H + 16 + TITLE_LINE + 16 + META_LINE + 8 + LINE; // the mock's boxes
        return buttons ? h + 28 + BUTTON_H : h;
    }

    /** Width of the shelf: 9 columns. */
    public static int designWidth() {
        return Grid.span(Grid.SHELF_COLS);
    }

    /** Page dots: white over art (others at 45 %), the theme's ink on the bare field. */
    private final class Dots extends View {
        private int mPage, mPages;
        private final Paint mP = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF mR = new RectF();

        Dots(Context c) {
            super(c);
        }

        void set(int page, int pages) {
            mPage = page;
            mPages = pages;
            setVisibility(pages > 1 ? VISIBLE : GONE);
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            float h = getHeight(), r = h / 2, x = 0;
            for (int i = 0; i < mPages; i++) {
                float w = Theme.pxf(i == mPage ? 34 : 10);
                int on = mOnArt ? Theme.WHITE : Theme.TEXT1, off = mOnArt ? Color.WHITE_TRACK_HOME_OFF_A : Theme.alpha(Theme.TEXT1, Alpha.TRACK);
                mP.setColor(i == mPage ? on : off);
                mR.set(x, 0, x + w, h);
                c.drawRoundRect(mR, r, r, mP);
                x += w + Theme.pxf(10);
            }
        }
    }

    /** The progress bar: 248 x 6, round ends; white over art, the theme's progress colour on the bare field. */
    private final class Bar extends View {
        private int mPermille = -1;
        private final Paint mP = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF mR = new RectF();

        Bar(Context c) {
            super(c);
        }

        void set(int p) {
            mPermille = p;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), r = h / 2f;
            mP.setColor(mOnArt ? Color.WHITE_TRACK : Theme.alpha(Theme.TEXT1, Alpha.TRACK_HOME_A));
            mR.set(0, 0, w, h);
            c.drawRoundRect(mR, r, r, mP);
            if (mPermille < 0) return;
            mP.setColor(mOnArt ? Theme.WHITE : Theme.PROGRESS);
            mR.set(0, 0, w * Math.min(1000, mPermille) / 1000f, h);
            c.drawRoundRect(mR, r, r, mP);
        }
    }
}
