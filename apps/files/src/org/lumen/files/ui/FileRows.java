// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.files.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.lumen.files.R;
import org.lumen.files.model.Entry;
import org.lumen.icons.Icons;
import org.lumen.ui.Palette;
import org.lumen.ui.theme.Theme;

/** Makes the rows of the list: a file or a folder, a server, a line that only says something. */
final class FileRows {
    private final Context mContext;
    private final Words mWords;

    FileRows(Context c, Words words) {
        mContext = c;
        mWords = words;
    }

    /** A file or a folder; {@code where}: its folder stands in place of its kind (what was found on several drives). */
    Box entry(Entry e, boolean where, boolean picked, Runnable open) {
        String size = e.dir() || e.size <= 0 ? "" : mWords.size(e.size);
        Box b = row(picked ? R.drawable.lumen_ic_checkbox_on : Words.icon(e.kind), e.name, where ? e.where : mWords.kind(e.kind), size,
                e.modified > 0 ? mWords.date(e.modified) : "", e.name, open);
        b.setPicked(picked, Palette.alpha(Ui.P.accentOnBg, Theme.Alpha.TINT_FILES));
        b.setTag(e);
        return b;
    }

    /** A row with its columns (null: no such column); {@code id} is its name for the focus. */
    Box row(int icon, CharSequence name, CharSequence meta, CharSequence size, CharSequence date, String id, Runnable open) {
        Palette p = Ui.P;
        Box b = new Box(mContext);
        b.radius = 16;
        b.setGravity(Gravity.CENTER_VERTICAL);
        b.setPadding(Ui.px(Theme.Space.ROW_PAD_H), 0, Ui.px(Theme.Space.ROW_PAD_H_FILES_BASE_ROW), 0);
        b.addView(b.inked(Icons.view(mContext, icon, 24)), new LinearLayout.LayoutParams(Ui.px(34), Ui.px(34)));
        TextView n = Ui.line(mContext, name, Theme.Text.LABEL, p.text1);
        n.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);     // a Latin name next to its icon in right-to-left too
        LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(0, -2, 1f);
        nl.setMarginStart(Ui.px(Theme.Space.ICON_GAP_FILES_BASE_ROW));
        b.addView(b.inked(n), nl);
        column(b, meta, 420, Gravity.START);
        column(b, size, 170, Gravity.END);
        column(b, date, 220, Gravity.END);
        b.look(0, p.surface2, p.text1, p.text1);
        b.setTag(R.id.files_name, id);
        b.setOnClickListener(v -> open.run());
        return b;
    }

    private void column(Box b, CharSequence s, int w, int gravity) {
        if (s == null) return;
        TextView t = Ui.line(mContext, s, Theme.Text.CAPTION, Ui.P.text3);
        t.setGravity(gravity);
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(Ui.px(w), -2);
        l.setMarginStart(Ui.px(Theme.Space.ICON_GAP_FILES_BASE_ROW));
        b.addView(t, l);
    }

    /** A line that takes no focus: the list is empty, is being read, could not be read. */
    View says(int icon, CharSequence text) {
        LinearLayout r = new LinearLayout(mContext);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(Ui.px(Theme.Space.PAGE_PAD_H_FILES), 0, Ui.px(Theme.Space.PAGE_PAD_H_FILES), 0);
        ImageView i = Icons.view(mContext, icon, 24);
        i.setImageTintList(ColorStateList.valueOf(Ui.P.text3));
        r.addView(i, new LinearLayout.LayoutParams(Ui.px(32), Ui.px(32)));
        TextView t = Ui.line(mContext, text, Theme.Text.BODY, Ui.P.text2);
        t.setSingleLine(false);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, -2, 1f);
        tl.setMarginStart(Ui.px(Theme.Space.ICON_GAP_FILES_INFO));
        r.addView(t, tl);
        return r;
    }
}
