// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home;

import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.StateListDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.lumen.home.data.AppSource;
import org.lumen.home.data.HomeLoader;
import org.lumen.home.proj.ProjectorBridge;
import org.lumen.ui.TvFocus;
import org.lumen.ui.theme.Theme.Color;
import org.lumen.ui.theme.Theme.Radius;
import org.lumen.ui.theme.Theme.Space;
import org.lumen.ui.theme.Theme.Type;
import org.lumen.ui.theme.ThemeDimen;
import org.lumen.ui.theme.Ui;

import java.text.Collator;
import java.util.ArrayList;
import java.util.List;
import org.lumen.ui.theme.TextStyle;
import org.lumen.ui.theme.Theme;

/**
 * Emergency home after 3 crashes within 60 s: a plain A-Z list of apps, Settings, "Switch to
 * the classic launcher" and "Try again". Only framework widgets and the Android focus system, no art,
 * no TvProvider, so it cannot share the bug that caused the crash loop. The theme's night page (Theme.Color.NIGHT_*)
 * at theme sizes; the text keeps the system font (no font asset is read in safe mode).
 */
final class SafeModeView extends ScrollView {
    SafeModeView(Context c, Runnable retry) {
        super(c);
        setBackgroundColor(Color.NIGHT_BG);
        setFillViewport(true);
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.px(c, Space.PAGE_PAD_H);
        col.setPadding(pad, Ui.px(c, Space.PAGE_PAD_V_HOME_SAFE), pad, Ui.px(c, Space.PAGE_PAD_V_HOME_SAFE));
        addView(col);
        TextView t = new TextView(c);
        t.setText(R.string.safe_mode_title);
        size(t, Theme.Text.HEADLINE);
        t.setTextColor(Color.NIGHT_TEXT);
        col.addView(t);
        TextView s = new TextView(c);
        s.setText(R.string.safe_mode_desc);
        size(s, Theme.Text.BODY);
        s.setTextColor(Color.NIGHT_BODY);
        s.setPadding(0, Ui.px(c, Space.TEXT_GAP), 0, Ui.px(c, Space.TEXT_GAP_HOME_SAFE_SAFE_MODE));
        col.addView(s);
        Button first = button(c, col, c.getString(R.string.safe_mode_retry), v -> retry.run());
        button(c, col, c.getString(R.string.tile_android_settings), v -> ProjectorBridge.openAndroidSettings(c));
        if (HomeLoader.classicAvailable(c)) {
            button(c, col, c.getString(R.string.safe_mode_classic), v -> ProjectorBridge.setLauncher(c, "classic"));
        }
        List<AppSource.Entry> l = new ArrayList<>(AppSource.load(c).entries);
        Collator col2 = Collator.getInstance();
        l.sort((a, b) -> col2.compare(a.label, b.label));
        for (AppSource.Entry a : l) {
            if (!a.leanback || c.getPackageName().equals(a.cn.getPackageName())) continue;
            final Intent i = new Intent(Intent.ACTION_MAIN).setComponent(a.cn).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            button(c, col, a.label, v -> Launch.app(c, a.cn.getPackageName(), i, "safe-mode app"));
        }
        first.requestFocus();
    }

    private static Button button(Context c, LinearLayout col, String text, View.OnClickListener l) {
        Button b = new Button(c);
        b.setText(text);
        b.setAllCaps(false);
        size(b, Theme.Text.BUTTON_HOME_SAFE);
        b.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        b.setPadding(Ui.px(c, Space.BUTTON_PAD_H), Ui.px(c, Space.BUTTON_PAD_V), Ui.px(c, Space.BUTTON_PAD_H),
                Ui.px(c, Space.BUTTON_PAD_V));
        int minH = Ui.px(c, 88);           // a long name at a large system text size wraps: the row grows
        b.setMinimumHeight(minH);
        b.setMinHeight(minH);
        b.setTextColor(new android.content.res.ColorStateList(new int[][]{{android.R.attr.state_focused}, {}},
                new int[]{Color.NIGHT_BG, Color.NIGHT_TEXT}));
        StateListDrawable sl = new StateListDrawable();
        int r = Ui.px(c, Radius.BUTTON_HOME_SAFE);
        sl.addState(new int[]{android.R.attr.state_focused}, TvFocus.card(Color.NIGHT_TEXT, r, 0));
        sl.addState(new int[]{}, TvFocus.card(Color.NIGHT_CARD, r, 0));
        b.setBackground(sl);
        b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.px(c, 840), LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.px(c, Space.TEXT_GAP_HOME_SAFE_BUTTON);
        col.addView(b, lp);
        return b;
    }

    /**
     * A theme text size (design px) handed to Android in sp (real px over the density), so the user's text size scales it
     * as before (non-linearly for big text since Android 14); the face stays the system font.
     */
    /** The size of a role in sp (the one font scale rule); the page keeps the system face. */
    private static void size(TextView t, TextStyle s) {
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, Ui.sp(t.getContext(), s.size));
    }
}
