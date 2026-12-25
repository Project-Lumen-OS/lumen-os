// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import android.app.Activity;
import android.os.Bundle;
import android.os.SystemProperties;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.lumen.ui.TvFocus;
import org.lumen.ui.theme.Theme.Space;
import org.lumen.ui.theme.ThemeDimen;
import org.lumen.ui.theme.Ui;
import org.lumen.ui.theme.Theme.Size;

/**
 * About ("i" of every screen): the Lumen OS version, the projector and its XGIMI firmware, what the install does,
 * how to go back, the open-source licenses, the project page. Read-only: it only reads properties.
 * Every card is focusable so the D-pad scrolls through them.
 */
public class AboutActivity extends Activity {
    LinearLayout col;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Look.BG);
        sv.setDefaultFocusHighlightEnabled(false);
        col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setClipChildren(false);
        col.setClipToPadding(false);
        col.setPadding(dp(Space.PAGE_PAD_H_LIVE), dp(Space.PAGE_PAD_V_LIVE_COL_A), dp(Space.PAGE_PAD_H_LIVE), dp(Space.PAGE_PAD_V_LIVE_COL_A));
        sv.addView(col);
        setContentView(sv);

        TextView t = Look.text(this, getString(R.string.about_title), Look.TITLE, Look.TEXT);
        col.addView(t, lp(0, 0, 0, dp(Space.TEXT_GAP_LIVE_BOTTOM)));

        String model = SystemProperties.get("ro.boot.xgimi.modelname", "");
        if (model.isEmpty()) model = SystemProperties.get("ro.xgimi.modelname", "");
        Profile pr = Profile.of(model);
        String name = pr == null ? getString(R.string.about_unknown) : pr.name;
        String stock = SystemProperties.get("ro.vendor.build.version.incremental", "");
        String ver = SystemProperties.get("ro.lumen.version", "");
        card(R.string.about_device_title,
                getString(R.string.about_version, ver.isEmpty() ? getString(R.string.about_unknown) : ver),
                getString(R.string.about_device, name, model.isEmpty() ? "?" : model),
                getString(R.string.about_stock, stock.isEmpty() ? getString(R.string.about_unknown) : stock));
        card(R.string.about_what_title, getString(R.string.about_what_1), getString(R.string.about_what_2), getString(R.string.about_what_3));
        card(R.string.about_back_title, getString(R.string.about_back_1), getString(R.string.about_back_2));
        card(R.string.about_lic_title, getString(R.string.about_lic_lumen), getString(R.string.about_lic_aosp),
                getString(R.string.about_lic_google));
        card(R.string.about_project_title, getString(R.string.about_project_1), getString(R.string.about_project_2));

        Button back = new Button(this);
        back.setText(R.string.btn_back);
        TvFocus.button(back);
        Look.size(back, Look.BUTTON_TEXT);
        back.setMinWidth(dp(Size.PAGE_BUTTON_MIN_W_LIVE));
        back.setMinHeight(dp(Size.PAGE_BUTTON_H_LIVE));
        back.setPadding(dp(Space.BUTTON_PAD_H_LIVE_CARD), dp(Space.BUTTON_PAD_V), dp(Space.BUTTON_PAD_H_LIVE_CARD), dp(Space.BUTTON_PAD_V));
        back.setOnClickListener(v -> finish());
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(Space.LIST_PAD), dp(Space.LIST_PAD), dp(Space.LIST_PAD), dp(Space.LIST_PAD));
        row.addView(back);
        col.addView(row, lp(0, dp(Space.ROW_GAP_LIVE_CARD_A), 0, 0));
        back.post(back::requestFocus);
    }

    void card(int title, String... lines) {
        LinearLayout c = Look.card(this);
        Look.focusRow(c);
        c.addView(Look.text(this, getString(title), Look.CARD_TITLE, Look.ACC_SOFT));
        for (String l : lines) {
            TextView t = Look.text(this, l, Look.ITEM, Look.TEXT);
            t.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);      // the address of the project under its title in Arabic too
            c.addView(t, lp(0, dp(Space.ROW_GAP_LIVE_CARD), 0, 0));
        }
        col.addView(c, lp(0, 0, 0, dp(Space.ROW_GAP_LIVE_CARD_A)));
    }

    /** A theme size (design px) in real px. */
    int dp(@ThemeDimen float design) { return Ui.px(this, design); }

    LinearLayout.LayoutParams lp(int l, int t, int r, int b) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.setMargins(l, t, r, b);
        return p;
    }
}
