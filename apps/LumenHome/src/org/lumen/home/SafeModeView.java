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
        int pad = Ui.px(c, Space.S96);
        col.setPadding(pad, Ui.px(c, Space.S64), pad, Ui.px(c, Space.S64));
        addView(col);
        TextView t = new TextView(c);
        t.setText(R.string.safe_mode_title);
        size(t, Type.T52);
        t.setTextColor(Color.NIGHT_TEXT);
        col.addView(t);
        TextView s = new TextView(c);
        s.setText(R.string.safe_mode_desc);
        size(s, Type.T30);
        s.setTextColor(Color.SAFE_MODE_SUB);
        s.setPadding(0, Ui.px(c, Space.S16), 0, Ui.px(c, Space.S32));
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
            button(c, col, a.label, v -> Launch.start(c, i, "safe-mode app"));
        }
        first.requestFocus();
    }

    private static Button button(Context c, LinearLayout col, String text, View.OnClickListener l) {
        Button b = new Button(c);
        b.setText(text);
        b.setAllCaps(false);
        size(b, Type.T34);
        b.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        b.setPadding(Ui.px(c, Space.S40), 0, Ui.px(c, Space.S40), 0);
        b.setTextColor(new android.content.res.ColorStateList(new int[][]{{android.R.attr.state_focused}, {}},
                new int[]{Color.NIGHT_BG, Color.NIGHT_TEXT}));
        StateListDrawable sl = new StateListDrawable();
        int r = Ui.px(c, Radius.R44);
        sl.addState(new int[]{android.R.attr.state_focused}, TvFocus.card(Color.NIGHT_TEXT, r, 0));
        sl.addState(new int[]{}, TvFocus.card(Color.NIGHT_CARD, r, 0));
        b.setBackground(sl);
        b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.px(c, 840), Ui.px(c, 88));
        lp.topMargin = Ui.px(c, Space.S12);
        col.addView(b, lp);
        return b;
    }

    /**
     * A theme text size (design px) handed to Android in sp (real px over the density), so the user's text size scales it
     * as before (non-linearly for big text since Android 14); the face stays the system font.
     */
    private static void size(TextView t, @ThemeDimen int design) {
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, Ui.pxf(t.getContext(), design) / t.getResources().getDisplayMetrics().density);
    }
}
