// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.keyboard;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.InputMethodInfo;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.android.inputmethod.leanback.R;

import org.lumen.ui.LumenTheme;
import org.lumen.ui.Palette;
import org.lumen.ui.theme.TextStyle;
import org.lumen.ui.theme.Theme;
import org.lumen.ui.theme.Ui;

import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;

/**
 * Keyboard languages: the keyboard's settings screen (Settings, Device Preferences, Keyboard, "Lumen Keyboard
 * settings", and a long OK on the language key). One row per language with a page; OK turns it on or off; the
 * last one stays on. Remote only: D-pad up and down, OK, BACK. Rows and switches look like the Lumen menu's: the
 * focused row is the accent colour, the switch at the row's end is the Material Symbols toggle of apps/core/lumen-icons.
 * Every look value is a theme token (the dark set of the Lumen palette, sizes in design px).
 */
public final class LanguagesActivity extends Activity {
    private static final int ACCENT = Theme.Color.LUMEN_BLUE;
    private static final int TEXT = LumenTheme.DARK.text1;
    private static final int MUTED = Palette.alpha(TEXT, Theme.Alpha.MUTED_LANGUAGES);
    /** The Lumen menu switch (QpdStyle): white track on a focused row, a pale outline when off. */
    private static final int SWITCH_FOCUSED = Theme.Color.WHITE_TRACK_LANGUAGES_SWITCH_FOCUSED;
    private static final int SWITCH_OFF = Theme.Color.WHITE_TRACK_LANGUAGES_SWITCH_OFF;
    private static final TextStyle TITLE = Theme.Text.HEADLINE,
            HINT = Theme.Text.HINT,
            NOTE = Theme.Text.HINT,
            NAME = Theme.Text.LABEL_KEYBOARD_LANGUAGE,
            NAME_IN_UI = Theme.Text.CAPTION;
    /** Geometry (design px): the hint's width, a row's width, the switch. */
    private static final int HINT_W = 1520, ROW_W = 1120, MARK = 88;

    private InputMethodInfo mMe;
    private final Set<KeyboardLanguage> mOn = EnumSet.noneOf(KeyboardLanguage.class);
    private TextView mNote;
    /** A right to left UI language: the screen mirrors itself (see onCreate). */
    private boolean mRtl;
    private final ImageView[] mMarks = new ImageView[KeyboardLanguage.values().length];

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setBackgroundDrawable(new ColorDrawable(Theme.Color.PANEL_1X));
        mMe = ImeLanguages.self(this);
        if (mMe != null) mOn.addAll(ImeLanguages.on(this, mMe));

        Locale ui = getResources().getConfiguration().getLocales().get(0);
        // The keyboard app keeps left to right geometry (no supportsRtl: the IME's views are placed by hand), so in a
        // right to left language this screen mirrors itself: everything at the right edge, the switch at a row's left.
        mRtl = android.text.TextUtils.getLayoutDirectionFromLocale(ui) == View.LAYOUT_DIRECTION_RTL;
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(side());
        col.setPadding(px(Theme.Space.PAGE_PAD_H_LANGUAGES), px(Theme.Space.PAGE_PAD_V_LANGUAGES_COL_TOP), px(Theme.Space.PAGE_PAD_H_LANGUAGES), px(Theme.Space.PAGE_PAD_V_LANGUAGES_COL));
        col.addView(text(getString(R.string.lumen_languages_title), TITLE, TEXT));
        TextView hint = text(getString(R.string.lumen_languages_hint), HINT, MUTED);
        hint.setPadding(0, px(Theme.Space.CARD_PAD_V_LANGUAGES_HINT), 0, px(Theme.Space.CARD_PAD_V_LANGUAGES_HINT_BOTTOM));
        hint.setMaxWidth(px(HINT_W));
        col.addView(hint);

        View first = null;
        for (KeyboardLanguage l : KeyboardLanguage.values()) {
            View row = row(l, ui);
            col.addView(row);
            if (first == null) first = row;
        }
        mNote = text("", NOTE, MUTED);
        int noteIn = px(Theme.Space.BUTTON_PAD_H_LANGUAGES);
        mNote.setPadding(mRtl ? 0 : noteIn, px(Theme.Space.BUTTON_PAD_V), mRtl ? noteIn : 0, 0);
        col.addView(mNote);

        ScrollView sv = new ScrollView(this);
        // the column spans the screen, so its gravity puts the rows at the right edge in a right to left language
        sv.addView(col, new ScrollView.LayoutParams(ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.WRAP_CONTENT));
        setContentView(sv);
        if (first != null) first.requestFocus();
    }

    private View row(KeyboardLanguage l, Locale ui) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        int in = px(Theme.Space.ROW_PAD_H_LANGUAGES), out = px(Theme.Space.ROW_PAD_H);
        r.setPadding(mRtl ? out : in, px(Theme.Space.ROW_PAD_V_LANGUAGES), mRtl ? in : out, px(Theme.Space.ROW_PAD_V_LANGUAGES));
        r.setFocusable(true);
        r.setBackground(rowBackground());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(px(ROW_W), LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = px(Theme.Space.ROW_GAP_LANGUAGES);
        r.setLayoutParams(lp);

        LinearLayout names = new LinearLayout(this);
        names.setOrientation(LinearLayout.VERTICAL);
        names.setGravity(side());
        String own = LanguagePolicy.ownName(l, ui);
        // a right to left name (Arabic) in a left to right UI: a left to right mark keeps it at the row's start
        names.addView(text(mRtl ? own : "\u200E" + own, NAME, TEXT));
        Locale shown = l == KeyboardLanguage.LATIN ? LanguagePolicy.latinLocale(ui) : new Locale(l.tag);
        String inUi = shown.getDisplayLanguage(ui);
        if (!inUi.isEmpty() && !inUi.equalsIgnoreCase(own)) names.addView(text(inUi, NAME_IN_UI, MUTED));
        ImageView mark = new ImageView(this);
        mark.setDuplicateParentStateEnabled(true);
        mark.setScaleType(ImageView.ScaleType.FIT_CENTER);
        // the name at the reading start, the switch at the row's end (its left in a right to left language)
        LinearLayout.LayoutParams markLp = new LinearLayout.LayoutParams(px(MARK), px(MARK));
        if (mRtl) r.addView(mark, markLp);
        r.addView(names, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        if (!mRtl) r.addView(mark, markLp);
        mMarks[l.ordinal()] = mark;
        showMark(l);

        r.setOnClickListener(v -> toggle(l));
        return r;
    }

    private void toggle(KeyboardLanguage l) {
        if (mMe == null) return;
        if (mOn.contains(l)) {
            if (!LanguagePolicy.canTurnOff(mOn, l)) {
                mNote.setText(R.string.lumen_languages_last);
                return;
            }
            mOn.remove(l);
        } else {
            mOn.add(l);
        }
        mNote.setText("");
        ImeLanguages.set(this, mMe, mOn);
        showMark(l);
    }

    private void showMark(KeyboardLanguage l) {
        ImageView m = mMarks[l.ordinal()];
        boolean on = mOn.contains(l);
        m.setImageDrawable(toggle(on));
        m.setContentDescription(getString(on ? R.string.btn_on : R.string.btn_off));
    }

    /** The switch: accent track with a white knob when on, accent knob on a white track in the focused row. */
    private Drawable toggle(boolean on) {
        Drawable icon = getDrawable(on ? R.drawable.lumen_ic_toggle_on : R.drawable.lumen_ic_toggle_off).mutate();
        icon.setTintList(focusedOr(SWITCH_FOCUSED, on ? ACCENT : SWITCH_OFF));
        if (!on) return icon;
        Drawable knob = getDrawable(R.drawable.lumen_toggle_knob).mutate();
        knob.setTintList(focusedOr(ACCENT, Theme.Color.WHITE));
        return new LayerDrawable(new Drawable[]{knob, icon});
    }

    private static ColorStateList focusedOr(int focused, int other) {
        return new ColorStateList(new int[][]{{android.R.attr.state_focused}, {}}, new int[]{focused, other});
    }

    private StateListDrawable rowBackground() {
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_focused}, round(ACCENT));
        s.addState(new int[0], round(Theme.Color.WHITE_TINT_LANGUAGES));
        return s;
    }

    private GradientDrawable round(int fill) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(Ui.pxf(this, Theme.Radius.CARD_LANGUAGES));
        return g;
    }

    private TextView text(String s, TextStyle style, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        Ui.textSp(t, style, color);
        // every line at the screen's reading start: an Arabic name in a left to right UI at the left like the other
        // rows, a Latin name in a right to left UI at the right
        t.setGravity(side());
        return t;
    }

    /** The reading start of the screen, as an absolute side (the views themselves stay left to right). */
    private int side() {
        return mRtl ? Gravity.RIGHT : Gravity.LEFT;
    }

    private int px(float design) {
        return Ui.px(this, design);
    }
}
