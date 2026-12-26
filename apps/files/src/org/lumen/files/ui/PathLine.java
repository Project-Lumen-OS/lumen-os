// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.files.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.view.Gravity;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.lumen.files.R;
import org.lumen.files.model.LocKind;
import org.lumen.files.model.Nav;
import org.lumen.icons.Icons;
import org.lumen.ui.theme.Theme;

import java.util.List;

/** The line over the list: the last four steps of the way in, and how many rows there are. */
final class PathLine {
    private static final int STEPS = 4;

    private final Context mContext;
    private final LinearLayout mPath;
    private final TextView mCount;
    final LinearLayout view;

    PathLine(Context c) {
        mContext = c;
        view = new LinearLayout(c);
        view.setGravity(Gravity.CENTER_VERTICAL);
        mPath = new LinearLayout(c);
        mPath.setGravity(Gravity.CENTER_VERTICAL);
        view.addView(mPath, new LinearLayout.LayoutParams(0, -2, 1f));
        mCount = Ui.line(c, "", Theme.Text.CAPTION, Ui.P.text3);
        view.addView(mCount);
    }

    void show(Browser b) {
        path(b.nav);
        mCount.setText(b.at(LocKind.NETWORK) || b.loading ? "" : mContext.getString(R.string.files_items, b.rows.size() + b.cut));
    }

    private void path(Nav nav) {
        mPath.removeAllViews();
        List<String> c = nav.crumbs();
        if (nav.top() != null && nav.top().kind == LocKind.SEARCH) c.set(c.size() - 1, mContext.getString(R.string.files_search_title, nav.top().query));
        int from = Math.max(0, c.size() - STEPS);
        for (int i = from; i < c.size(); i++) {
            boolean last = i == c.size() - 1;
            if (i > from) chevron();
            mPath.addView(Ui.line(mContext, c.get(i), Theme.Text.CAPTION, last ? Ui.P.text1 : Ui.P.text2),
                    last ? new LinearLayout.LayoutParams(0, -2, 1f) : new LinearLayout.LayoutParams(-2, -2));
        }
    }

    private void chevron() {
        ImageView i = Icons.view(mContext, R.drawable.lumen_ic_chevron_right, 24);
        i.setImageTintList(ColorStateList.valueOf(Ui.P.text3));
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(Ui.px(26), Ui.px(26));
        l.setMarginStart(Ui.px(Theme.Space.ICON_GAP_FILES_CRUMBS));
        l.setMarginEnd(Ui.px(Theme.Space.ICON_GAP_FILES_CRUMBS));
        mPath.addView(i, l);
    }
}
