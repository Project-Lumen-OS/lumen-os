// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.info;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.lumen.info.core.Edid;
import org.lumen.info.core.Hb;
import org.lumen.info.data.Collector;
import org.lumen.info.data.Snapshot;
import org.lumen.info.ui.EdidText;
import org.lumen.info.ui.Rows;
import org.lumen.ui.Inter;
import org.lumen.ui.LumenTheme;
import org.lumen.ui.theme.Theme;
import org.lumen.ui.theme.Theme.Radius;
import org.lumen.ui.theme.Theme.Size;
import org.lumen.ui.theme.Theme.Space;
import org.lumen.ui.theme.Theme.Type;
import org.lumen.ui.theme.ThemeColor;
import org.lumen.ui.theme.ThemeDimen;
import org.lumen.ui.theme.Ui;

import java.util.ArrayList;
import java.util.List;
import org.lumen.ui.theme.TextStyle;

/**
 * The TV screen: sections on the left (Video, Audio, HDMI inputs, System, Overlay), live rows on the right,
 * refreshed every second. D-pad: up / down in either column, right / left between them; every row is focusable so
 * long pages scroll with the remote. Built in code (no layouts), dark, readable from the sofa.
 */
public final class MainActivity extends Activity implements Collector.Listener {
    private static final int OVERLAY = 4;
    private static final int C_BG = Theme.Color.BG_1X, C_PANEL = Theme.Color.PANEL_1X, C_FOCUS = Theme.Color.INFO_FOCUS,
            C_TEXT = Theme.Color.NIGHT_TEXT, C_DIM = Theme.Color.IDLE_TEXT, C_ACCENT = LumenTheme.DARK.markCore;

    private Collector collector;
    private Prefs prefs;
    private LinearLayout nav, list;
    private ScrollView scroll;
    private final List<TextView> navItems = new ArrayList<>();
    private int section = Rows.VIDEO;
    private final List<String> shownKeys = new ArrayList<>();
    private final List<TextView> shownValues = new ArrayList<>();
    private Snapshot last;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        collector = Collector.get(this);
        prefs = new Prefs(this);
        setContentView(build());
        select(Rows.VIDEO, false);
        navItems.get(0).requestFocus();
    }

    @Override
    protected void onStart() {
        super.onStart();
        collector.addListener(this);
        collector.acquire(this, true);
    }

    @Override
    protected void onStop() {
        collector.removeListener(this);
        collector.release(this);
        super.onStop();
    }

    // ================================================================ layout
    /** A theme size (design px) in real px. */
    private int dp(@ThemeDimen float design) {
        return Ui.px(this, design);
    }

    private View build() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setBackgroundColor(C_BG);
        int safe = dp(Space.SAFE);
        root.setPadding(safe, safe, safe, safe);

        nav = new LinearLayout(this);
        nav.setOrientation(LinearLayout.VERTICAL);
        TextView title = text(getString(R.string.app_name), Theme.Text.HEADLINE, C_TEXT);
        nav.addView(title);
        TextView sub = text(getString(R.string.app_subtitle), Theme.Text.CAPTION, C_DIM);
        sub.setPadding(0, dp(Space.TEXT_GAP_INFO_DETAILS), 0, dp(Space.TEXT_GAP_INFO_SUB));
        nav.addView(sub);
        int[] names = {R.string.sec_video, R.string.sec_audio, R.string.sec_hdmi, R.string.sec_system, R.string.sec_overlay};
        for (int i = 0; i < names.length; i++) {
            final int sec = i;
            TextView t = focusable(getString(names[i]), Theme.Text.LABEL_INFO_SECTION);
            t.setOnFocusChangeListener((v, has) -> { if (has) select(sec, false); });
            t.setOnClickListener(v -> select(sec, true));
            nav.addView(t, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            navItems.add(t);
        }
        root.addView(nav, new LinearLayout.LayoutParams(dp(Size.INFO_NAV_W), ViewGroup.LayoutParams.MATCH_PARENT));

        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        GradientDrawable panel = new GradientDrawable();
        panel.setColor(C_PANEL);
        panel.setCornerRadius(dp(Radius.PANEL));
        scroll.setBackground(panel);
        scroll.setPadding(dp(Space.LIST_PAD_INFO_SCROLL_A), dp(Space.LIST_PAD_INFO_SCROLL), dp(Space.LIST_PAD_INFO_SCROLL_A), dp(Space.LIST_PAD_INFO_SCROLL));
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        sp.leftMargin = dp(Space.ITEM_GAP_INFO);
        root.addView(scroll, sp);
        return root;
    }

    /** A text in the system sans ({@link Theme.Type#SYSTEM}) in a text role. */
    private TextView text(String s, TextStyle style, @ThemeColor int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, Ui.sp(this, style.size)); // in sp: it follows the user's text size
        t.setTextColor(color);
        t.setTypeface(Inter.face(Type.SYSTEM, style.weight));
        return t;
    }

    private StateListDrawable focusBg() {
        GradientDrawable f = new GradientDrawable();
        f.setColor(C_FOCUS);
        f.setCornerRadius(dp(Radius.ROW));
        StateListDrawable d = new StateListDrawable();
        d.addState(new int[] {android.R.attr.state_focused}, f);
        d.addState(new int[] {}, new ColorDrawable(Color.TRANSPARENT));
        return d;
    }

    private TextView focusable(String s, TextStyle style) {
        TextView t = text(s, style, C_TEXT);
        t.setFocusable(true);
        t.setClickable(true);
        t.setBackground(focusBg());
        t.setPadding(dp(Space.ROW_PAD_H_INFO), dp(Space.ROW_PAD_V), dp(Space.ROW_PAD_H_INFO), dp(Space.ROW_PAD_V));
        return t;
    }

    // ================================================================ sections
    private void select(int sec, boolean moveFocus) {
        if (sec == section && list.getChildCount() > 0 && !moveFocus) return;
        section = sec;
        for (int i = 0; i < navItems.size(); i++) navItems.get(i).setTextColor(i == sec ? C_ACCENT : C_TEXT);
        rebuild();
        scroll.scrollTo(0, 0);
        if (moveFocus && list.getChildCount() > 0) {
            View first = firstFocusable(list);
            if (first != null) first.requestFocus();
        }
    }

    private View firstFocusable(ViewGroup g) {
        for (int i = 0; i < g.getChildCount(); i++) if (g.getChildAt(i).isFocusable()) return g.getChildAt(i);
        return null;
    }

    private void rebuild() {
        list.removeAllViews();
        shownKeys.clear();
        shownValues.clear();
        if (section == OVERLAY) {
            overlayPage();
            return;
        }
        List<Rows.Row> rows = rows(last);
        for (Rows.Row r : rows) addRow(r);
        if (section == Rows.HDMI) hdmiPage();
    }

    private List<Rows.Row> rows(Snapshot s) {
        List<Rows.Row> rows = new ArrayList<>(Rows.section(this, s, section));
        if (section == Rows.SYSTEM) rows.addAll(Rows.about(this, s));
        return rows;
    }

    private void addRow(Rows.Row r) {
        LinearLayout line = new LinearLayout(this);
        line.setOrientation(LinearLayout.HORIZONTAL);
        line.setFocusable(true);
        line.setBackground(focusBg());
        line.setPadding(dp(Space.ROW_PAD_H), dp(Space.ROW_PAD_V_INFO), dp(Space.ROW_PAD_H), dp(Space.ROW_PAD_V_INFO));
        TextView l = text(r.label, Theme.Text.LABEL_INFO_ROW, C_DIM);
        TextView v = text(r.value == null ? getString(R.string.na) : r.value, Theme.Text.VALUE_INFO, r.value == null ? C_DIM : C_TEXT);
        line.addView(l, new LinearLayout.LayoutParams(dp(Size.INFO_LABEL_W), ViewGroup.LayoutParams.WRAP_CONTENT));
        line.addView(v, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        list.addView(line, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        shownKeys.add(r.key);
        shownValues.add(v);
    }

    @Override
    public void onSnapshot(Snapshot s) {
        String before = hdmiShape(last);
        last = s;
        if (section == OVERLAY) return;
        List<Rows.Row> rows = rows(s);
        boolean same = rows.size() == shownKeys.size();
        for (int i = 0; same && i < rows.size(); i++) same = rows.get(i).key.equals(shownKeys.get(i));
        if (!same || (section == Rows.HDMI && !before.equals(hdmiShape(s)))) {
            View f = getCurrentFocus();
            boolean inList = f != null && f.getParent() == list;
            int idx = inList ? list.indexOfChild(f) : -1;
            rebuild();
            if (inList) {
                View n = list.getChildAt(Math.min(idx, list.getChildCount() - 1));
                if (n != null) n.requestFocus();
            }
            return;
        }
        for (int i = 0; i < rows.size(); i++) {
            Rows.Row r = rows.get(i);
            TextView v = shownValues.get(i);
            String text = r.value == null ? getString(R.string.na) : r.value;
            if (!text.contentEquals(v.getText())) {
                v.setText(text);
                v.setTextColor(r.value == null ? C_DIM : C_TEXT);
            }
        }
    }

    // ================================================================ HDMI page
    /** What the HDMI page's buttons depend on: rebuilt when it changes. */
    private static String hdmiShape(Snapshot s) {
        if (s == null) return "";
        return (s.ports != null) + "/" + s.edidVersion + "/" + s.vendor + "/" + (s.builtinFiles != null);
    }

    private void hdmiPage() {
        Snapshot s = last;
        if (s != null && !s.vendor && s.time > 0 && s.inputSource == null) {
            TextView t = text(getString(R.string.not_hb), Theme.Text.BODY, C_DIM);
            t.setPadding(dp(Space.INSET), dp(Space.TEXT_GAP_INFO_HDMI_PAGE), dp(Space.INSET), dp(Space.TEXT_GAP));
            list.addView(t);
            return;
        }
        TextView note = text(getString(R.string.hdmi_note), Theme.Text.CAPTION, C_DIM);
        note.setPadding(dp(Space.INSET), dp(Space.TEXT_GAP_INFO_HDMI_PAGE), dp(Space.INSET), dp(Space.TEXT_GAP));
        list.addView(note);
        if (s != null && s.ports != null) {
            for (Snapshot.Port p : s.ports) {
                if (p.file == null) continue;   // game mode request, unknown value or no model: no file to show
                final Snapshot.Port port = p;
                final String name = p.file.substring(p.file.lastIndexOf('/') + 1);
                action(getString(R.string.btn_details_port, p.port), v -> details(port.edid, name));
                action(getString(R.string.btn_export_port, p.port), v -> export(name, port.edid));
            }
        }
        action(getString(R.string.btn_builtin), v -> builtin());
    }

    private void action(String label, View.OnClickListener l) {
        TextView t = focusable(label, Theme.Text.LABEL_INFO_ACTION);
        t.setTextColor(C_ACCENT);
        t.setOnClickListener(l);
        list.addView(t, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private void details(Edid e, String name) {
        if (e == null) {
            Toast.makeText(this, R.string.v_edid_unreadable, Toast.LENGTH_SHORT).show();
            return;
        }
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(Space.CARD_PAD_H_INFO_DETAILS), dp(Space.CARD_PAD_V), dp(Space.CARD_PAD_H_INFO_DETAILS), dp(Space.CARD_PAD_V));
        for (EdidText.Line l : EdidText.lines(this, e, name)) {
            TextView t = text(l.label + ": " + l.value, Theme.Text.BODY, C_TEXT);
            t.setFocusable(true);
            t.setBackground(focusBg());
            t.setPadding(dp(Space.INSET_INFO), dp(Space.TEXT_GAP_INFO_DETAILS), dp(Space.INSET_INFO), dp(Space.TEXT_GAP_INFO_DETAILS));
            box.addView(t);
        }
        TextView raw = text(getString(R.string.e_raw) + ":\n" + e.hexDump(), Theme.Text.BODY, C_DIM);
        raw.setTypeface(Inter.face(Type.MONO, Theme.Text.BODY.weight));
        raw.setFocusable(true);
        raw.setPadding(dp(Space.INSET_INFO), dp(Space.TEXT_GAP), dp(Space.INSET_INFO), dp(Space.TEXT_GAP_INFO_DETAILS));
        box.addView(raw);
        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(name)
                .setView(sv)
                .setPositiveButton(R.string.export, (d, w) -> export(name, e))
                .setNegativeButton(R.string.close, null)
                .show();
    }

    private void export(String name, Edid e) {
        String txt = e == null ? null : EdidText.text(this, e, name);
        collector.export(name, txt, path -> Toast.makeText(this,
                path == null ? getString(R.string.export_failed) : getString(R.string.exported, path),
                Toast.LENGTH_LONG).show());
    }

    private void builtin() {
        Snapshot s = last;
        if (s == null || s.builtinFiles == null || s.builtinFiles.isEmpty()) {
            Toast.makeText(this, R.string.v_edid_unreadable, Toast.LENGTH_SHORT).show();
            return;
        }
        final String[] names = s.builtinFiles.toArray(new String[0]);
        final String[] shown = new String[names.length];
        for (int i = 0; i < names.length; i++) {
            String l = s.builtinLinks == null ? null : s.builtinLinks.get(names[i]);
            shown[i] = l == null ? names[i] : names[i] + "  \u2192 " + l;  // lumen-icons: not an icon (a link target)
        }
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(s.edidDir == null ? getString(R.string.builtin_title) : getString(R.string.builtin_title) + ": " + s.edidDir)
                .setItems(shown, (d, w) -> collector.decodeBuiltin(names[w], e -> details(e, names[w])))
                .setNegativeButton(R.string.close, null)
                .show();
    }

    // ================================================================ overlay page
    private void overlayPage() {
        String[] layouts = {getString(R.string.o_layout_video), getString(R.string.o_layout_full)};
        String[] corners = {getString(R.string.o_corner_tl), getString(R.string.o_corner_tr),
                            getString(R.string.o_corner_bl), getString(R.string.o_corner_br)};
        String[] sizes = {getString(R.string.o_size_s), getString(R.string.o_size_m), getString(R.string.o_size_l)};
        setting(getString(R.string.o_show), () -> getString(prefs.enabled() ? R.string.on : R.string.off),
                () -> OverlayService.setEnabled(this, !prefs.enabled()));
        setting(getString(R.string.o_layout), () -> layouts[prefs.layout()], () -> prefs.setLayout(1 - prefs.layout()));
        setting(getString(R.string.o_corner), () -> corners[prefs.corner()], () -> prefs.setCorner((prefs.corner() + 1) % 4));
        setting(getString(R.string.o_size), () -> sizes[prefs.size()], () -> prefs.setSize((prefs.size() + 1) % 3));
        TextView hint = text(getString(R.string.o_hint), Theme.Text.HINT, C_DIM);
        hint.setPadding(dp(Space.CARD_PAD_H_INFO_SETTING), dp(Space.CARD_PAD_V_INFO_HINT), dp(Space.CARD_PAD_H_INFO_SETTING), dp(Space.CARD_PAD_V_INFO_SETTING));
        list.addView(hint);
    }

    private interface Value { String get(); }

    private void setting(String label, Value value, Runnable change) {
        LinearLayout line = new LinearLayout(this);
        line.setOrientation(LinearLayout.HORIZONTAL);
        line.setFocusable(true);
        line.setClickable(true);
        line.setBackground(focusBg());
        line.setPadding(dp(Space.ROW_PAD_H), dp(Space.ROW_PAD_V), dp(Space.ROW_PAD_H), dp(Space.ROW_PAD_V));
        TextView l = text(label, Theme.Text.LABEL_INFO_OVERLAY, C_TEXT);
        TextView v = text(value.get(), Theme.Text.VALUE_INFO_OVERLAY, C_ACCENT);
        v.setGravity(Gravity.END);
        line.addView(l, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        line.addView(v, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        line.setOnClickListener(x -> {
            change.run();
            v.setText(value.get());
        });
        line.setOnKeyListener((x, code, ev) -> {
            if (ev.getAction() != KeyEvent.ACTION_DOWN) return false;
            if (code == KeyEvent.KEYCODE_DPAD_RIGHT) {
                change.run();
                v.setText(value.get());
                return true;
            }
            return false;
        });
        list.addView(line, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }
}
