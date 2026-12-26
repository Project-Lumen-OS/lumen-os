// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.files.ui;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.lumen.files.R;
import org.lumen.files.model.Fs;
import org.lumen.files.model.LocKind;
import org.lumen.files.model.Nav;
import org.lumen.files.model.TransferOp;
import org.lumen.ui.theme.Theme;

/** The line under the list: a hint, or how many rows are picked and what can be done with them, or "paste here". */
final class BottomLine {
    /** What its buttons do. */
    interface Acts {
        void clip(TransferOp op);

        void delete();

        void pickAll();

        void pickNone();

        void paste();

        void dropClip();
    }

    private final Context mContext;
    private final Words mWords;
    private final Acts mActs;
    private final TextView mHint;
    final LinearLayout view;

    BottomLine(Context c, Words words, Acts acts) {
        mContext = c;
        mWords = words;
        mActs = acts;
        view = new LinearLayout(c);
        view.setGravity(Gravity.CENTER_VERTICAL);
        view.setClipChildren(false);
        mHint = Ui.line(c, "", Theme.Text.CAPTION, Ui.P.text2);
        view.addView(mHint, new LinearLayout.LayoutParams(0, -2, 1f));
    }

    /**
     * The buttons for what is picked or waits now. The one that was pressed keeps the focus while it is still there; when it is gone
     * the answer is true, and the {@code list} holds the focus for one of its rows.
     */
    boolean show(Browser b, FileList list) {
        View f = view.findFocus();
        CharSequence had = f == null ? null : Pills.label((Box) f).getText();
        if (f != null) list.hold();
        while (view.getChildCount() > 1) view.removeViewAt(1);
        if (b.clip != null) clip(b);
        else if (!b.picked.empty()) picked(b);
        else mHint.setText(b.at(LocKind.NETWORK) ? R.string.net_hint : R.string.files_hint);
        for (int i = 1; had != null && i < view.getChildCount(); i++) {
            Box pill = (Box) view.getChildAt(i);
            if (!had.toString().contentEquals(Pills.label(pill).getText())) continue;
            pill.requestFocus();
            list.release();
            return false;
        }
        return had != null;
    }

    private void clip(Browser b) {
        Nav.Loc t = b.nav.top();
        mHint.setText(mContext.getString(b.clip.op == TransferOp.MOVE ? R.string.files_clip_move : R.string.files_clip_copy, b.clip.items.size()));
        if (b.at(LocKind.FOLDER) && b.clip.fits(t.fs, t.path)) pill(R.drawable.lumen_ic_copy, R.string.files_paste_here, mActs::paste);
        pill(R.drawable.lumen_ic_close, R.string.files_cancel, mActs::dropClip);
    }

    private void picked(Browser b) {
        long bytes = b.picked.bytes();
        mHint.setText(bytes > 0 ? mContext.getString(R.string.files_selected_size, b.picked.count(), mWords.size(bytes))
                : mContext.getString(R.string.files_selected, b.picked.count()));
        Fs fs = b.pickedFs();
        pill(R.drawable.lumen_ic_copy, R.string.files_copy, () -> mActs.clip(TransferOp.COPY));
        if (fs != null && fs.writable()) {
            pill(R.drawable.lumen_ic_move_to, R.string.files_move, () -> mActs.clip(TransferOp.MOVE));
            pill(R.drawable.lumen_ic_delete, R.string.files_delete, mActs::delete);
        }
        pill(R.drawable.lumen_ic_select_all, R.string.files_select_all, mActs::pickAll);
        pill(R.drawable.lumen_ic_close, R.string.files_unselect, mActs::pickNone);
    }

    private void pill(int icon, int label, Runnable then) {
        Pills.bottom(view, icon, mContext.getString(label), then);
    }
}
