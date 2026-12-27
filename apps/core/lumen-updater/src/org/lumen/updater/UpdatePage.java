// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

import android.app.Activity;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.format.Formatter;
import android.text.style.BulletSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.lumen.qr.QrView;
import org.lumen.ui.page.PillButton;
import org.lumen.ui.theme.Theme;
import org.lumen.ui.theme.Theme.Size;
import org.lumen.ui.theme.Theme.Space;

import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * What the left side of the update screen is drawn of: title, text, buttons, the progress, the notes of a version. It knows no state of
 * an update; {@link UpdateScreens} says what stands on it.
 */
final class UpdatePage {
    private final Activity a;
    private final LinearLayout left;
    private Ui.ProgressLine progress;
    private TextView progressText, etaText, figure;
    /** The buttons of the screen being built, in their order. */
    private final List<PillButton> rowButtons = new ArrayList<>();

    UpdatePage(Activity a, LinearLayout left) { this.a = a; this.left = left; }

    void clear() {
        left.removeAllViews();
        progress = null;
        progressText = null;
        etaText = null;
        figure = null;
    }

    void brand() {
        left.addView(Ui.brand(a), Ui.margins(Ui.wrap(), 0, 0, 0, Ui.px(a, Space.TEXT_GAP_UPDATER_BRAND)));
    }

    TextView title(CharSequence s) {
        TextView t = Ui.text(a, s, Ui.TITLE, Ui.TEXT);
        left.addView(t, Ui.margins(Ui.match(), 0, 0, 0, Ui.px(a, Space.TEXT_GAP_UPDATER_TITLE)));
        return t;
    }

    TextView body(CharSequence s, int color) {
        TextView t = Ui.text(a, s, Ui.BODY, color);
        left.addView(t, Ui.margins(Ui.match(), 0, 0, 0, Ui.px(a, Space.TEXT_GAP_UPDATER_BODY)));
        return t;
    }

    LinearLayout buttons() {
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setClipChildren(false);
        row.setClipToPadding(false);
        int p = Ui.px(a, Space.BUTTON_PAD_H_UPDATER_BUTTONS);
        row.setPadding(0, p, 0, p);
        left.addView(row, Ui.margins(Ui.match(), 0, Ui.px(a, Space.ROW_GAP), 0, 0));
        rowButtons.clear();
        return row;
    }

    TextView addButton(LinearLayout row, int label, PillButton.Role role, View.OnClickListener l) {
        return addButton(row, label, role, 0, l);
    }

    /** A button of the row; {@code icon} 0 = none. */
    TextView addButton(LinearLayout row, int label, PillButton.Role role, int icon, View.OnClickListener l) {
        return addButton(row, a.getString(label), role, icon, l);
    }

    TextView addButton(LinearLayout row, String label, PillButton.Role role, int icon, View.OnClickListener l) {
        PillButton b = Ui.button(a, label, role, icon, l);
        row.addView(b, Ui.margins(Ui.wrap(), 0, 0, Ui.px(a, Space.ITEM_GAP_UPDATER_BUTTON), 0));
        rowButtons.add(b);
        return b;
    }

    /** The button that takes the focus when the screen opens, never one that throws something away. */
    View firstFocus() {
        return PillButton.first(rowButtons);
    }

    /**
     * The progress block: the big figure (per cent) beside the bytes and speed over the time left, then the bar. While
     * checking only the gliding bar.
     */
    void addProgress(boolean withFigure) {
        if (withFigure) {
            LinearLayout line = new LinearLayout(a);
            line.setOrientation(LinearLayout.HORIZONTAL);
            line.setGravity(Gravity.BOTTOM);
            figure = Ui.text(a, "", Ui.FIGURE, Ui.TEXT);
            figure.setTextDirection(View.TEXT_DIRECTION_LTR);   // digits and the per cent sign stay in reading order
            line.addView(figure, Ui.wrap());
            LinearLayout col = new LinearLayout(a);
            col.setOrientation(LinearLayout.VERTICAL);
            progressText = Ui.text(a, "", Ui.BODY, Ui.DIM);
            etaText = Ui.text(a, "", Ui.BODY, Ui.TEXT);
            col.addView(progressText, Ui.match());
            col.addView(etaText, Ui.match());
            line.addView(col, Ui.margins(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                    Ui.px(a, Space.ITEM_GAP_UPDATER_BUTTON), 0, 0, 0));
            left.addView(line, Ui.margins(Ui.match(), 0, Ui.px(a, Space.ROW_GAP_UPDATER_CHANGELOG), 0, 0));
        }
        progress = new Ui.ProgressLine(a);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.px(a, Space.SECTION_GAP));
        left.addView(progress, Ui.margins(lp, 0, Ui.px(a, withFigure ? Space.ROW_GAP_UPDATER_PROGRESS : Space.ROW_GAP), 0, 0));
    }

    /** How far the download or the install is, in place: the page stays. */
    void showProgress(Store st) {
        if (progress == null) return;
        switch (Shown.of(st.state(), st.installQueued())) {
            case DOWNLOADING -> {
                showShare(st);
                if (st.dlTotal() > 0) showSpeed(st.dlBytes(), st.dlTotal(), st.dlSpeed());
            }
            case PAUSED -> showShare(st);
            case INSTALLING -> showInstall(Shown.preparing(st.state(), st.installQueued()), st.progress());
            case CHECKING -> progress.set(-1f);
            default -> { }
        }
    }

    private void showShare(Store st) {
        long total = st.dlTotal();
        float share = total > 0 ? (float) st.dlBytes() / total : -1f;
        progress.set(share);
        if (figure != null) figure.setText(share >= 0 ? percent(share) : "");
    }

    private void showSpeed(long bytes, long total, long speed) {
        progressText.setText(a.getString(R.string.dl_progress, Formatter.formatShortFileSize(a, bytes),
                Formatter.formatShortFileSize(a, total), Formatter.formatShortFileSize(a, speed)));
        int min = speed > 0 ? (int) Math.max(1, (total - bytes) / speed / 60) : 0;
        etaText.setText(min > 0 ? a.getResources().getQuantityString(R.plurals.dl_eta, min, min) : a.getString(R.string.dl_waiting_network));
    }

    /** {@code preparing}: no per cent yet (the stored one is of the last install), the bar glides. */
    private void showInstall(boolean preparing, float share) {
        progress.set(preparing ? -1f : share);
        if (figure != null) figure.setText(preparing ? "" : percent(share));
        if (progressText != null) progressText.setText(preparing ? a.getString(R.string.inst_preparing) : "");
        if (etaText != null) etaText.setText("");
    }

    /** The share done as the figure: a whole per cent in this language's digits and sign. */
    private static String percent(float f) {
        return NumberFormat.getPercentInstance(Locale.getDefault()).format(Math.max(0f, Math.min(1f, f)));
    }

    /** The notes of the offer under the buttons: a card with its head; lines of the notes become a list. */
    void changelog(UpdateManifest m) {
        String text = m.changelogFor(Locale.getDefault());
        if (text.isEmpty()) return;
        LinearLayout c = Ui.card(a);
        int p = Ui.px(a, Space.PAGE_PAD_H_UPDATER_CHANGELOG);
        TextView h = Ui.text(a, a.getString(R.string.avail_whats_new), Ui.HEAD, Ui.DIM);
        h.setPaddingRelative(p, p, p, 0);
        c.addView(h);
        List<String> lines = Changelog.lines(text);
        int n = Math.min(lines.size(), Changelog.MAX_LINES);
        SpannableStringBuilder sb = new SpannableStringBuilder();
        for (int i = 0; i < n; i++) {
            int start = sb.length();
            sb.append(lines.get(i));
            if (i == n - 1 && lines.size() > n) sb.append(" \u2026");
            if (i < n - 1) sb.append('\n');
            if (lines.size() > 1) {
                sb.setSpan(new BulletSpan(Ui.px(a, Space.ICON_GAP), Ui.ACCENT),
                        start, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
        TextView t = Ui.text(a, sb, Ui.BODY, Ui.TEXT);   // the page's one body size
        t.setLineSpacing(Ui.px(a, Space.TEXT_GAP_UPDATER_NOTES), 1f);
        t.setPaddingRelative(p, p / 2, p, p);
        c.addView(t);
        left.addView(c, Ui.margins(Ui.match(), 0, Ui.px(a, Space.ROW_GAP_UPDATER_CHANGELOG), 0, 0));
    }

    /** The first line in sight again: the page before was longer. */
    void toTop() { if (left.getParent() instanceof View) ((View) left.getParent()).scrollTo(0, 0); }

    /** The words beside the figure of a progress that stands still. */
    void progressSays(int res) { progressText.setText(res); }

    /** Buttons with long labels one under the other, so that any language fits. */
    void stack(LinearLayout row) {
        row.setOrientation(LinearLayout.VERTICAL);
        row.setGravity(Gravity.START);
        for (int i = 0; i < row.getChildCount(); i++) {
            ((LinearLayout.LayoutParams) row.getChildAt(i).getLayoutParams()).bottomMargin = Ui.px(a, Space.SECTION_GAP_UPDATER_MAIN);
        }
    }

    /** {@code text} with the code of {@code url} beside it; the gap stays between them in a right to left language. */
    void withCode(View text, String url, int below) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.addView(text, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        int s = Ui.px(a, Size.QR);
        box.addView(new QrView(a, url).corner(org.lumen.ui.theme.Ui.pxf(a, Theme.Radius.CARD)),
                Ui.margins(new LinearLayout.LayoutParams(s, s), Ui.px(a, Space.ITEM_GAP_UPDATER_PROBLEM), 0, 0, 0));
        left.addView(box, Ui.margins(Ui.match(), 0, 0, 0, below));
    }
}
