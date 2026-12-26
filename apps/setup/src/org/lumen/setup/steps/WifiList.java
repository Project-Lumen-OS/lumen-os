// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.setup.steps;

import android.content.Context;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.lumen.icons.StateIcon;
import org.lumen.setup.L;
import org.lumen.setup.R;
import org.lumen.setup.net.ListState;
import org.lumen.setup.net.WifiUtil;
import org.lumen.setup.ui.ScrollBox;
import org.lumen.setup.ui.Ui;
import org.lumen.ui.page.PaneRow;
import org.lumen.ui.theme.Theme;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The networks nearby: the page with their rows, the empty page with "Search again" and the line while Wi-Fi comes on, with the focus
 * that follows them until the user moves it. It holds what the last scan found; what a press means is the {@link NetworkStep}'s.
 */
final class WifiList {
    private static final int MAX_ROWS = 40;
    /** the design notes design y: the list (its header), the empty block. */
    private static final int TOP_LIST = 236, TOP_NONE = 250;

    private final NetworkStep step;
    /** The networks of the last scan by their names, also while another page shows. */
    private final Map<String, WifiUtil.Ap> aps = new HashMap<>();
    /** A scan has ended since the list was opened or searched again. */
    private boolean scanned;
    /** The user moved the focus: from then on the list never moves it by itself. */
    private boolean userMoved;
    private int state = -1;

    private View page, head, header, empty, retry, sep, manual;
    private TextView status;
    private ScrollBox box;
    private LinearLayout rows;
    private final Map<String, PaneRow> rowOf = new HashMap<>();
    private final List<String> order = new ArrayList<>();

    WifiList(NetworkStep step) { this.step = step; }

    WifiUtil.Ap get(String ssid) { return aps.get(ssid); }

    void scanned() { scanned = true; }

    private boolean shown() { return page != null && step.showsList(); }

    private Context ctx() { return step.ctx(); }

    /** The page anew, empty until {@link #set} brings the networks. */
    View build() {
        userMoved = false;
        state = -1;
        LinearLayout v = Ui.vbox(ctx());
        v.setLayoutParams(Step.pageLp(TOP_LIST));
        page = v;
        // Wi-Fi switching on / first scan: a status line with the turning icon
        LinearLayout head = Ui.hbox(ctx());
        head.setPaddingRelative(Ui.px(Theme.Space.PAGE_PAD_H_SETUP_FIELD), 0, 0, Ui.px(Theme.Space.PAGE_PAD_V_SETUP_LIST));
        head.addView(new StateIcon(ctx(), R.drawable.lumen_ic_progress, Ui.TEXT), new LinearLayout.LayoutParams(Ui.px(32), Ui.px(32)));
        status = Ui.text(ctx(), Theme.Text.BODY_STRONG, Ui.TEXT_DIM);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sl.setMarginStart(Ui.px(Theme.Space.ICON_GAP));
        head.addView(status, sl);
        this.head = head;
        v.addView(head);
        // no network found: the disc with wifi_off, the title, the hint 760 wide, rows 40 below
        LinearLayout empty = Ui.vbox(ctx());
        empty.setPaddingRelative(Ui.px(Theme.Space.LIST_PAD_SETUP_EMPTY), 0, Ui.px(Theme.Space.LIST_PAD_SETUP_EMPTY), Ui.px(Theme.Space.LIST_PAD_SETUP_LIST_EMPTY));
        FrameLayout disc = new FrameLayout(ctx());
        disc.setBackground(Ui.roundRect(org.lumen.ui.Palette.alpha(Ui.TEXT, Ui.P.dark ? Theme.Alpha.TINT : Theme.Alpha.TINT_SETUP_LIST), Theme.Radius.PILL));
        StateIcon off = new StateIcon(ctx(), R.drawable.lumen_ic_wifi_off, Ui.TEXT);
        disc.addView(off, new FrameLayout.LayoutParams(Ui.px(52), Ui.px(52), Gravity.CENTER));
        empty.addView(disc, new LinearLayout.LayoutParams(Ui.px(104), Ui.px(104)));
        TextView et = Ui.text(ctx(), Theme.Text.TITLE, Ui.TEXT);
        et.setText(step.s(R.string.net_none_found));
        empty.addView(et, Ui.lpTop(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Theme.Space.SECTION_GAP_SETUP_LIST));
        TextView eh = Ui.body(ctx(), step.s(R.string.net_none_hint), Theme.Text.BODY);
        eh.setMaxWidth(Ui.px(760));
        empty.addView(eh, Ui.lpTop(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Theme.Space.TEXT_GAP_SETUP_LIST));
        this.empty = empty;
        v.addView(empty);
        header = Ui.header(ctx(), step.s(R.string.net_nearby));
        v.addView(header);

        // the networks scroll (never focusable themselves) and shrink first when the page is taller than the column
        box = new ScrollBox(ctx(), 48);
        rows = box.list;
        v.addView(box, ScrollBox.lp(ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        rowOf.clear();
        order.clear();

        LinearLayout acts = Ui.vbox(ctx());
        PaneRow retry = Ui.row(ctx(), R.drawable.lumen_ic_refresh, step.s(R.string.action_search_again), null);
        retry.setOnClickListener(x -> {
            L.i("wifi: search again");
            scanned = false;
            showState();
            step.startScan();
        });
        this.retry = retry;
        acts.addView(retry, rowLp());
        sep = Ui.separator(ctx());
        acts.addView(sep);
        PaneRow manual = Ui.row(ctx(), R.drawable.lumen_ic_add, step.s(R.string.net_add_manual), null);
        manual.setOnClickListener(x -> step.showManual());
        this.manual = manual;
        acts.addView(manual, rowLp());
        PaneRow later = Ui.row(ctx(), R.drawable.lumen_ic_arrow_forward, step.s(R.string.net_later), null);
        later.setOnClickListener(x -> step.later());
        acts.addView(later, rowLp());
        v.addView(acts);
        return v;
    }

    static LinearLayout.LayoutParams rowLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = Ui.px(Theme.Space.SECTION_GAP_SETUP_BOTTOM);
        return lp;
    }

    /**
     * The row the list page focuses by itself: the first network, else "Search again" when nothing
     * was found, else "Add network manually" while the first scan runs. Never the scrolling container.
     */
    private View firstAction() {
        switch (ListState.focus(state)) {
            case ListState.FOCUS_FIRST_NETWORK:
                if (rows != null && rows.getChildCount() > 0) return rows.getChildAt(0);
                return manual;
            case ListState.FOCUS_SEARCH_AGAIN:
                return retry;
            default:
                return manual;
        }
    }

    /** Arrows: the user's own focus wins over every later update of the list. */
    void onKey(KeyEvent e) {
        if (e.getAction() != KeyEvent.ACTION_DOWN) return;
        int k = e.getKeyCode();
        if (k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_DPAD_DOWN || k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT) userMoved = true;
    }

    /** Until the user moves, the focus follows the first actionable row as networks come and go. */
    void autoFocus() {
        if (!shown() || userMoved || !page.isAttachedToWindow()) return;
        View want = firstAction();
        if (want != null && !want.isFocused()) want.requestFocus();
    }

    /** Wi-Fi coming on, scanning, networks or none: what the page shows, and what has the focus. */
    void showState() {
        if (status == null) return;
        int st = ListState.of(step.wifiOn(), order.size(), scanned);
        status.setText(st == ListState.WIFI_OFF ? step.s(R.string.net_wifi_on) : step.s(R.string.net_scanning));
        head.setVisibility(st == ListState.WIFI_OFF || st == ListState.SCANNING ? View.VISIBLE : View.GONE);
        empty.setVisibility(st == ListState.NONE ? View.VISIBLE : View.GONE);
        retry.setVisibility(st == ListState.NONE ? View.VISIBLE : View.GONE);
        header.setVisibility(st == ListState.LIST ? View.VISIBLE : View.GONE);
        box.setVisibility(st == ListState.LIST ? View.VISIBLE : View.GONE);
        sep.setVisibility(st == ListState.LIST ? View.VISIBLE : View.GONE);
        if (st != state) {
            state = st;
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) page.getLayoutParams();
            int top = Ui.px(st == ListState.NONE ? TOP_NONE : TOP_LIST);
            if (lp != null && lp.topMargin != top) {
                lp.topMargin = top;
                page.setLayoutParams(lp);
            }
        }
        autoFocus();
    }

    /** The networks of a scan: rows are updated in place, so the focus never jumps. */
    void set(List<WifiUtil.Ap> found) {
        aps.clear();
        for (WifiUtil.Ap a : found) aps.put(a.ssid, a);
        if (!shown()) return;
        String connected = step.wifiName();
        View focused = step.host.getCurrentFocus();
        // drop vanished networks (keep the focused row)
        for (int i = order.size() - 1; i >= 0; i--) {
            String ssid = order.get(i);
            if (!aps.containsKey(ssid)) {
                PaneRow r = rowOf.get(ssid);
                if (r != null && r == focused) continue;
                if (r != null) rows.removeView(r);
                rowOf.remove(ssid);
                order.remove(i);
            }
        }
        int insertAt = order.size();
        for (WifiUtil.Ap a : found) {
            PaneRow r = rowOf.get(a.ssid);
            if (r == null) {
                if (order.size() >= MAX_ROWS) continue;
                r = Ui.row(ctx(), 0, a.ssid, null);
                r.setTag(a.ssid);
                final String ssid = a.ssid;
                r.setOnClickListener(x -> step.pick(ssid));
                rows.addView(r, insertAt, rowLp());
                insertAt++;
                rowOf.put(a.ssid, r);
                order.add(a.ssid);
            }
            r.setIcon(ctx().getDrawable(bars(a.bars())));
            String sub = a.ssid.equals(connected) ? step.s(R.string.net_ok) : a.saved ? step.s(R.string.net_saved)
                    : a.secured() ? step.s(R.string.net_secured) : step.s(R.string.net_open);
            r.setSecond(sub);
        }
        showState();
    }

    /** The icon of a signal: 1 to 4 bars. */
    static int bars(int n) {
        return n >= 4 ? R.drawable.lumen_ic_wifi_4 : n == 3 ? R.drawable.lumen_ic_wifi_3 : n == 2 ? R.drawable.lumen_ic_wifi_2 : R.drawable.lumen_ic_wifi_1;
    }
}
