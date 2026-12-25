// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.setup.steps;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.wifi.ScanResult;
import android.net.wifi.WifiConfiguration;
import android.net.wifi.WifiManager;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.lumen.icons.StateIcon;
import org.lumen.setup.L;
import org.lumen.setup.R;
import org.lumen.setup.SetupActivity;
import org.lumen.setup.net.ListState;
import org.lumen.setup.net.WifiUtil;
import org.lumen.setup.ui.Field;
import org.lumen.setup.ui.ScrollBox;
import org.lumen.setup.ui.Ui;
import org.lumen.system.SettingsPage;
import org.lumen.system.SystemPages;
import org.lumen.ui.page.PaneRow;
import org.lumen.ui.page.PillButton;
import org.lumen.ui.theme.Theme;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Network (2.0 look the design notes): our own Wi-Fi list under "Wi-Fi networks nearby" (de-duplicated, by
 * signal, "Secured network" or "Open network", refreshed every 10 s), the empty state "No networks found" with
 * "Search again", password and hidden-network pages (the left column names the network and the password rule, a
 * wrong password marks the field and says so under it), inline progress (Connecting… -> Checking internet… ->
 * Connected), timeout / captive portal / no internet handling, Ethernet. A network of another kind (enterprise)
 * opens the Android Wi-Fi page. [Set up later] marks the wizard offline.
 */
public class NetworkStep extends Step {
    public static final String ID = "network";
    private static final long SCAN_MS = 10_000;
    private static final long POLL_MS = 500;
    private static final long CONNECT_TIMEOUT_MS = 30_000;
    private static final long NO_INTERNET_MS = 20_000;
    private static final int MAX_ROWS = 40;

    private static final int P_CONNECTED = 0, P_LIST = 1, P_PASSWORD = 2, P_MANUAL = 3, P_STATUS = 4;
    /** the design notes design y: the list (its header), the empty block, the password field's caption. */
    private static final int TOP_LIST = 236, TOP_NONE = 250, TOP_PASSWORD = 330 - 34 - org.lumen.setup.ui.Ring.INSET;

    private WifiManager mWm;
    private int mPage = -1;
    private boolean mEntered;
    private boolean mReceiverOn;

    // list page
    private LinearLayout mRows;
    private TextView mListStatus;
    private StateIcon mListSpinner;
    private View mListHead, mHeader, mEmpty, mRetry, mSep, mManual, mListPage;
    private ScrollBox mBox;
    /** The user moved the focus on the list page: from then on the list never moves it by itself. */
    private boolean mUserMoved;
    private int mListState = -1;
    private final Map<String, PaneRow> mRowBySsid = new HashMap<>();
    private final Map<String, WifiUtil.Ap> mAps = new HashMap<>();
    private final List<String> mOrder = new ArrayList<>();
    private boolean mScanSeen;

    // password page
    private Field mPw;
    private TextView mPwError;
    private View mPwErrorRow;
    private WifiUtil.Ap mTarget;

    // manual page
    private Field mManSsid;
    private Field mManPw;
    private int mManSec = WifiUtil.SEC_PSK;
    private TextView mManError;

    // attempt
    private boolean mActive;
    private String mASsid;
    private int mASec;
    private String mAPw;
    private boolean mAHidden;
    private int mANetId = -1;
    private boolean mANewConfig;
    private long mAStart;
    private long mAOnTarget;
    private int mABaseline;
    private long mALastSavedCheck;
    private boolean mAShownCaptive;
    private boolean mAShownNoInternet;
    private boolean mAWrongBroadcast;

    // status page
    private TextView mStTitle;
    private TextView mStText;
    private StateIcon mStIcon;
    private TextView mStMsg;
    private LinearLayout mStButtons;

    public NetworkStep(SetupActivity h) {
        super(h);
    }

    @Override
    public String id() { return ID; }

    @Override
    public CharSequence title() {
        if (mPage != P_PASSWORD || mTarget == null) return s(R.string.net_title);
        // a name without spaces must not break inside: it gets its own line, cut with an ellipsis when too long
        return s(R.string.net_password_title, Ui.fitTitleWord(mTarget.ssid, 660));
    }

    @Override
    public int titleLines() { return mPage == P_PASSWORD ? 2 : 3; }

    /** Every page places itself (the design notes: list 236, empty 250, password 330, the rest level with the title). */
    @Override
    public int rightTop() { return 0; }

    @Override
    public CharSequence subtitle() {
        if (mPage != P_PASSWORD) return s(R.string.net_subtitle);
        return mTarget != null && mTarget.sec == WifiUtil.SEC_PSK ? s(R.string.net_password_rule) : null;
    }

    /** The page changed: the left column follows (the password page names the network). */
    private void setPage(int page) {
        boolean titles = (page == P_PASSWORD) != (mPage == P_PASSWORD);
        mPage = page;
        if (titles && host.current() == this) host.refreshTitles();
    }

    private WifiManager wm() {
        if (mWm == null) mWm = host.getSystemService(WifiManager.class);
        return mWm;
    }

    private boolean online() { return host.net != null && host.net.online(); }

    // ------------------------------------------------------------------ lifecycle

    @Override
    public View createContent() {
        FrameLayout p = pages();
        mPage = -1;
        p.post(() -> {
            if (mActive) showStatusPage();
            else if (online()) showConnected();
            else showList();
        });
        return p;
    }

    @Override
    public View initialFocus() { return null; }

    @Override
    public void onEnter() {
        mEntered = true;
        if (!mReceiverOn) {
            IntentFilter f = new IntentFilter();
            f.addAction(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION);
            f.addAction(WifiManager.WIFI_STATE_CHANGED_ACTION);
            f.addAction(WifiManager.SUPPLICANT_STATE_CHANGED_ACTION);
            host.registerReceiver(mRcv, f, null, host.main, Context.RECEIVER_NOT_EXPORTED);
            mReceiverOn = true;
        }
        host.main.post(mScanTick);
        refreshList();
        if (mActive) host.main.post(mPoll);
    }

    @Override
    public void onExit() {
        mEntered = false;
        host.main.removeCallbacks(mScanTick);
        host.main.removeCallbacks(mPoll);
        if (mReceiverOn) {
            try {
                host.unregisterReceiver(mRcv);
            } catch (RuntimeException ignored) {
            }
            mReceiverOn = false;
        }
        if (mPw != null) mPw.hideIme();
    }

    @Override
    public void onResume() {
        // back from TvSettings Wi-Fi or the captive portal login
        if (!mEntered) return;
        if (mActive) {
            host.main.removeCallbacks(mPoll);
            host.main.post(mPoll);
        } else if (online() && (mPage == P_LIST || mPage == -1)) {
            showConnected();
        }
    }

    @Override
    public void onNetChanged() {
        if (!mEntered || mActive) return;
        if (online() && mPage == P_LIST) showConnected();
        else if (!online() && mPage == P_CONNECTED) showList();
    }

    @Override
    public boolean onBack() {
        switch (mPage) {
            case P_PASSWORD:
            case P_MANUAL:
                showList();
                return true;
            case P_STATUS:
                if (mActive) cancelAttempt("back");
                showList();
                return true;
            case P_LIST:
                if (online()) {      // came here through "Change network"
                    showConnected();
                    return true;
                }
                return false;
            default:
                return false;
        }
    }

    private final BroadcastReceiver mRcv = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            String a = i.getAction();
            if (WifiManager.SCAN_RESULTS_AVAILABLE_ACTION.equals(a)) {
                mScanSeen = true;
                refreshList();
            } else if (WifiManager.WIFI_STATE_CHANGED_ACTION.equals(a)) {
                int st = i.getIntExtra(WifiManager.EXTRA_WIFI_STATE, WifiManager.WIFI_STATE_UNKNOWN);
                if (st == WifiManager.WIFI_STATE_ENABLED) startScan();
                updateListStatus();
            } else if (WifiManager.SUPPLICANT_STATE_CHANGED_ACTION.equals(a)) {
                if (mActive && i.getIntExtra(WifiManager.EXTRA_SUPPLICANT_ERROR, 0) == WifiManager.ERROR_AUTHENTICATING) {
                    mAWrongBroadcast = true;
                }
            }
        }
    };

    private final Runnable mScanTick = new Runnable() {
        @Override
        public void run() {
            if (!mEntered) return;
            if (mPage == P_LIST || mPage == -1) startScan();
            host.main.postDelayed(this, SCAN_MS);
        }
    };

    private void startScan() {
        host.bg.execute(() -> {
            try {
                WifiManager w = wm();
                if (w != null && w.isWifiEnabled()) w.startScan();
            } catch (RuntimeException e) {
                L.w("startScan", e);
            }
        });
    }

    // ------------------------------------------------------------------ connected page

    private String currentName() {
        if (host.net != null && host.net.defaultIsEthernet()) return s(R.string.net_ethernet);
        String n = host.net == null ? null : host.net.currentName();
        return n == null ? "Wi-Fi" : n;
    }

    private void showConnected() {
        setPage(P_CONNECTED);
        LinearLayout v = Ui.vbox(ctx());
        LinearLayout card = Ui.hbox(ctx());
        card.setBackground(Ui.card(Theme.Radius.TILE_SETUP));
        card.setPadding(Ui.px(Theme.Space.CARD_PAD_H_SETUP_DONE), Ui.px(Theme.Space.CARD_PAD_V), Ui.px(Theme.Space.CARD_PAD_H_SETUP_DONE), Ui.px(Theme.Space.CARD_PAD_V));
        boolean eth = host.net != null && host.net.defaultIsEthernet();
        StateIcon ic = new StateIcon(ctx(), eth ? R.drawable.lumen_ic_lan : bars(4), Ui.TEXT);
        card.addView(ic, new LinearLayout.LayoutParams(Ui.px(40), Ui.px(40)));
        TextView t = Ui.text(ctx(), Theme.Text.BODY_STRONG, Ui.TEXT);
        t.setText(s(R.string.net_connected, currentName()));
        t.setMaxLines(2);
        t.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tl.setMarginStart(Ui.px(Theme.Space.ICON_GAP_SETUP_CONNECTED));
        card.addView(t, tl);
        StateIcon ok = new StateIcon(ctx(), R.drawable.lumen_ic_check_circle, Ui.OK);
        card.addView(ok, new LinearLayout.LayoutParams(Ui.px(40), Ui.px(40)));
        v.addView(card, Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout btns = Ui.hbox(ctx());
        PillButton cont = Ui.button(ctx(), s(R.string.action_continue), true);
        cont.setOnClickListener(x -> {
            host.state.setOffline(false);
            host.next("next");
        });
        PillButton change = Ui.button(ctx(), s(R.string.net_change), false);
        change.setOnClickListener(x -> showList());
        btns.addView(cont);
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cl.setMarginStart(Ui.px(Theme.Space.ITEM_GAP));
        btns.addView(change, cl);
        v.addView(btns, Ui.lpTop(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Theme.Space.ROW_GAP));
        showPage(v, cont);
    }

    // ------------------------------------------------------------------ list page

    private void showList() {
        setPage(P_LIST);
        mUserMoved = false;
        mListState = -1;
        LinearLayout v = Ui.vbox(ctx());
        v.setLayoutParams(pageLp(TOP_LIST));
        mListPage = v;
        // Wi-Fi switching on / first scan: a status line with the turning icon
        LinearLayout head = Ui.hbox(ctx());
        head.setPaddingRelative(Ui.px(Theme.Space.PAGE_PAD_H_SETUP_FIELD), 0, 0, Ui.px(Theme.Space.PAGE_PAD_V_SETUP_LIST));
        mListSpinner = new StateIcon(ctx(), R.drawable.lumen_ic_progress, Ui.TEXT);
        head.addView(mListSpinner, new LinearLayout.LayoutParams(Ui.px(32), Ui.px(32)));
        mListStatus = Ui.text(ctx(), Theme.Text.BODY_STRONG, Ui.TEXT_DIM);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sl.setMarginStart(Ui.px(Theme.Space.ICON_GAP));
        head.addView(mListStatus, sl);
        mListHead = head;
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
        et.setText(s(R.string.net_none_found));
        empty.addView(et, Ui.lpTop(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Theme.Space.SECTION_GAP_SETUP_LIST));
        TextView eh = Ui.body(ctx(), s(R.string.net_none_hint), Theme.Text.BODY);
        eh.setMaxWidth(Ui.px(760));
        empty.addView(eh, Ui.lpTop(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Theme.Space.TEXT_GAP_SETUP_LIST));
        mEmpty = empty;
        v.addView(empty);
        mHeader = Ui.header(ctx(), s(R.string.net_nearby));
        v.addView(mHeader);

        // the networks scroll (never focusable themselves) and shrink first when the page is taller than the column
        mBox = new ScrollBox(ctx(), 48);
        mRows = mBox.list;
        v.addView(mBox, ScrollBox.lp(ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        mRowBySsid.clear();
        mOrder.clear();

        LinearLayout acts = Ui.vbox(ctx());
        PaneRow retry = Ui.row(ctx(), R.drawable.lumen_ic_refresh, s(R.string.action_search_again), null);
        retry.setOnClickListener(x -> {
            L.i("wifi: search again");
            mScanSeen = false;
            updateListStatus();
            startScan();
        });
        mRetry = retry;
        acts.addView(retry, rowLp());
        mSep = Ui.separator(ctx());
        acts.addView(mSep);
        PaneRow manual = Ui.row(ctx(), R.drawable.lumen_ic_add, s(R.string.net_add_manual), null);
        manual.setOnClickListener(x -> showManual());
        mManual = manual;
        acts.addView(manual, rowLp());
        PaneRow later = Ui.row(ctx(), R.drawable.lumen_ic_arrow_forward, s(R.string.net_later), null);
        later.setOnClickListener(x -> {
            host.state.setOffline(!online());
            host.next(online() ? "next" : "skip");
        });
        acts.addView(later, rowLp());
        v.addView(acts);

        refreshList();
        updateListStatus();
        showPage(v, null);
        // after the page's own focus request: a ScrollView not laid out yet refuses focus to its rows, so the page
        // alone would land on "Add network manually" when the networks arrived first
        v.post(this::autoFocus);
    }

    private static LinearLayout.LayoutParams rowLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = Ui.px(Theme.Space.SECTION_GAP_SETUP_BOTTOM);
        return lp;
    }

    /**
     * The row the list page focuses by itself: the first network, else "Search again" when nothing
     * was found, else "Add network manually" while the first scan runs. Never the scrolling container.
     */
    private View firstAction() {
        switch (ListState.focus(mListState)) {
            case ListState.FOCUS_FIRST_NETWORK:
                if (mRows != null && mRows.getChildCount() > 0) return mRows.getChildAt(0);
                return mManual;
            case ListState.FOCUS_SEARCH_AGAIN:
                return mRetry;
            default:
                return mManual;
        }
    }

    /** Arrows on the list page: the user's own focus wins over every later list update. */
    @Override
    public boolean onKey(KeyEvent e) {
        if (mPage == P_LIST && e.getAction() == KeyEvent.ACTION_DOWN) {
            int k = e.getKeyCode();
            if (k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_DPAD_DOWN || k == KeyEvent.KEYCODE_DPAD_LEFT
                    || k == KeyEvent.KEYCODE_DPAD_RIGHT) {
                mUserMoved = true;
            }
        }
        return false;
    }

    /** Until the user moves, the focus follows the first actionable row as networks come and go. */
    private void autoFocus() {
        if (mPage != P_LIST || mUserMoved || mListPage == null || !mListPage.isAttachedToWindow()) return;
        View want = firstAction();
        if (want != null && !want.isFocused()) want.requestFocus();
    }

    private void updateListStatus() {
        if (mListStatus == null) return;
        WifiManager w = wm();
        int st = ListState.of(w != null && w.isWifiEnabled(), mOrder.size(), mScanSeen);
        mListStatus.setText(st == ListState.WIFI_OFF ? s(R.string.net_wifi_on) : s(R.string.net_scanning));
        mListHead.setVisibility(st == ListState.WIFI_OFF || st == ListState.SCANNING ? View.VISIBLE : View.GONE);
        mEmpty.setVisibility(st == ListState.NONE ? View.VISIBLE : View.GONE);
        mRetry.setVisibility(st == ListState.NONE ? View.VISIBLE : View.GONE);
        mHeader.setVisibility(st == ListState.LIST ? View.VISIBLE : View.GONE);
        mBox.setVisibility(st == ListState.LIST ? View.VISIBLE : View.GONE);
        mSep.setVisibility(st == ListState.LIST ? View.VISIBLE : View.GONE);
        if (st != mListState) {
            mListState = st;
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) mListPage.getLayoutParams();
            int top = Ui.px(st == ListState.NONE ? TOP_NONE : TOP_LIST);
            if (lp != null && lp.topMargin != top) {
                lp.topMargin = top;
                mListPage.setLayoutParams(lp);
            }
        }
        autoFocus();
    }

    /** Scan results on the worker thread; rows updated in place so focus never jumps. */
    private void refreshList() {
        host.bg.execute(() -> {
            WifiManager w = wm();
            List<ScanResult> res = null;
            List<WifiConfiguration> saved = null;
            try {
                if (w != null) res = w.getScanResults();
            } catch (RuntimeException e) {
                L.w("scan results", e);
            }
            try {
                if (w != null) saved = w.getPrivilegedConfiguredNetworks();
            } catch (RuntimeException e) {
                L.w("saved networks", e);
            }
            List<WifiUtil.Ap> aps = WifiUtil.group(res, saved);
            final List<WifiUtil.Ap> fin = aps;
            host.main.post(() -> applyList(fin));
        });
    }

    private void applyList(List<WifiUtil.Ap> aps) {
        if (mRows == null || mPage != P_LIST) {
            mAps.clear();
            for (WifiUtil.Ap a : aps) mAps.put(a.ssid, a);
            return;
        }
        String connected = host.net == null ? null : host.net.wifiSsid();
        View focused = host.getCurrentFocus();
        Map<String, WifiUtil.Ap> now = new HashMap<>();
        for (WifiUtil.Ap a : aps) now.put(a.ssid, a);
        // drop vanished networks (keep the focused row)
        for (int i = mOrder.size() - 1; i >= 0; i--) {
            String ssid = mOrder.get(i);
            if (!now.containsKey(ssid)) {
                PaneRow r = mRowBySsid.get(ssid);
                if (r != null && r == focused) continue;
                if (r != null) mRows.removeView(r);
                mRowBySsid.remove(ssid);
                mOrder.remove(i);
            }
        }
        mAps.clear();
        mAps.putAll(now);
        int insertAt = mOrder.size();
        for (WifiUtil.Ap a : aps) {
            PaneRow r = mRowBySsid.get(a.ssid);
            if (r == null) {
                if (mOrder.size() >= MAX_ROWS) continue;
                r = Ui.row(ctx(), 0, a.ssid, null);
                r.setTag(a.ssid);
                final String ssid = a.ssid;
                r.setOnClickListener(x -> onNetworkClicked(ssid));
                mRows.addView(r, insertAt, rowLp());
                insertAt++;
                mRowBySsid.put(a.ssid, r);
                mOrder.add(a.ssid);
            }
            r.setIcon(ctx().getDrawable(bars(a.bars())));
            String sub = a.ssid.equals(connected) ? s(R.string.net_ok) : a.saved ? s(R.string.net_saved)
                    : a.secured() ? s(R.string.net_secured) : s(R.string.net_open);
            r.setSecond(sub);
        }
        updateListStatus();
    }

    /** The icon of a signal: 1 to 4 bars. */
    private static int bars(int n) {
        return n >= 4 ? R.drawable.lumen_ic_wifi_4 : n == 3 ? R.drawable.lumen_ic_wifi_3 : n == 2 ? R.drawable.lumen_ic_wifi_2 : R.drawable.lumen_ic_wifi_1;
    }

    private void onNetworkClicked(String ssid) {
        WifiUtil.Ap a = mAps.get(ssid);
        if (a == null) return;
        String connected = host.net == null ? null : host.net.wifiSsid();
        if (ssid.equals(connected) && online()) {
            showConnected();
            return;
        }
        if (a.sec == WifiUtil.SEC_OTHER) {
            openWifiSettings();
            return;
        }
        if (a.saved && a.networkId >= 0) {
            startAttempt(a.ssid, a.sec, null, false, a.networkId);
            return;
        }
        if (!a.secured()) {
            startAttempt(a.ssid, a.sec, null, false, -1);
            return;
        }
        showPassword(a, null, null);
    }

    /** Other options: the Android Wi-Fi page through the shared chain (lumen-system), as the remote step's page. */
    private void openWifiSettings() {
        if (SystemPages.open(host, SettingsPage.NETWORK)) L.i("wifi other options -> Android settings");
        else L.w("wifi settings: no way opens the Wi-Fi page");
    }

    // ------------------------------------------------------------------ password page

    /** The password page; after a wrong password {@code typed} comes back selected, so typing replaces it. */
    private void showPassword(WifiUtil.Ap a, String error, String typed) {
        mTarget = a;
        setPage(P_PASSWORD);
        LinearLayout v = Ui.vbox(ctx());
        v.setLayoutParams(pageLp(TOP_PASSWORD));
        TextView cap = Ui.text(ctx(), Theme.Text.CAPTION, Ui.TEXT3);
        cap.setText(s(R.string.net_password_hint));
        cap.setPaddingRelative(Ui.px(Theme.Space.INSET_SETUP_HEADER + org.lumen.setup.ui.Ring.INSET), 0, 0, Ui.px(Theme.Space.TEXT_GAP_SETUP_PASSWORD));
        v.addView(cap);
        mPw = new Field(ctx(), null, true);
        mPw.setError(error != null);
        mPw.keepSelected(typed);
        LinearLayout.LayoutParams fl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fl.setMarginStart(-Ui.px(org.lumen.setup.ui.Ring.INSET));
        fl.setMarginEnd(-Ui.px(org.lumen.setup.ui.Ring.INSET));
        v.addView(mPw, fl);
        LinearLayout err = Ui.hbox(ctx());
        err.addView(new StateIcon(ctx(), R.drawable.lumen_ic_alert, Ui.ERROR), new LinearLayout.LayoutParams(Ui.px(30), Ui.px(30)));
        mPwError = Ui.text(ctx(), Theme.Text.BODY_STRONG, Ui.ERROR);
        LinearLayout.LayoutParams el = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        el.setMarginStart(Ui.px(Theme.Space.ICON_GAP_SETUP_PASSWORD));
        err.addView(mPwError, el);
        err.setVisibility(error == null ? View.GONE : View.VISIBLE);
        if (error != null) mPwError.setText(error);
        mPwErrorRow = err;
        v.addView(err, Ui.lpTop(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Theme.Space.SECTION_GAP_SETUP_PASSWORD - org.lumen.setup.ui.Ring.INSET));
        LinearLayout rows = Ui.vbox(ctx());
        PaneRow show = Ui.row(ctx(), R.drawable.lumen_ic_visibility, s(R.string.net_show_password), null).withSwitch(false);
        show.setOnClickListener(x -> {
            show.setOn(!show.isOn());
            mPw.setPassword(true, show.isOn());
        });
        rows.addView(show, rowLp());
        PaneRow connect = Ui.row(ctx(), R.drawable.lumen_ic_wifi, s(R.string.net_connect), null);
        connect.setOnClickListener(x -> submitPassword());
        rows.addView(connect, rowLp());
        PaneRow other = Ui.row(ctx(), R.drawable.lumen_ic_arrow_back, s(R.string.net_choose_other), null);
        other.setOnClickListener(x -> showList());
        rows.addView(other, rowLp());
        v.addView(rows, Ui.lpTop(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Theme.Space.ROW_GAP_SETUP_PASSWORD));
        mPw.setOnEditorActionListener((tv, actionId, ev) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE || actionId == EditorInfo.IME_ACTION_GO
                    || (ev != null && ev.getKeyCode() == KeyEvent.KEYCODE_ENTER && ev.getAction() == KeyEvent.ACTION_UP)) {
                mPw.hideIme();
                submitPassword();
                return true;
            }
            return false;
        });
        showPage(v, mPw);
        mPw.postDelayed(() -> {
            if (mPage == P_PASSWORD && mPw.isAttachedToWindow()) mPw.showIme();
        }, 280);
    }

    private void submitPassword() {
        if (mTarget == null || mPw == null) return;
        String pw = mPw.getText().toString();
        int min = mTarget.sec == WifiUtil.SEC_PSK ? 8 : 1;
        if (pw.length() < min || pw.length() > 63) {
            mPwError.setText(s(R.string.net_password_short));
            mPwErrorRow.setVisibility(View.VISIBLE);
            mPw.setError(true);
            mPw.requestFocus();
            return;
        }
        mPw.hideIme();
        startAttempt(mTarget.ssid, mTarget.sec, pw, false, -1);
    }

    // ------------------------------------------------------------------ manual (hidden) page

    private void showManual() {
        setPage(P_MANUAL);
        LinearLayout v = Ui.vbox(ctx());
        TextView t = Ui.text(ctx(), Theme.Text.BODY, Ui.TEXT);
        t.setText(s(R.string.net_add_manual));
        v.addView(t);
        mManSsid = new Field(ctx(), s(R.string.net_ssid_hint), false);
        v.addView(mManSsid, Ui.lpTop(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Theme.Space.SECTION_GAP_SETUP_LIST));
        PaneRow sec = Ui.row(ctx(), 0, s(R.string.net_security), null);
        mManPw = new Field(ctx(), s(R.string.net_password_hint), true);
        Runnable bindSec = () -> {
            sec.setSecond(mManSec == WifiUtil.SEC_OPEN ? s(R.string.net_security_none) : s(R.string.net_security_wpa));
            mManPw.setVisibility(mManSec == WifiUtil.SEC_OPEN ? View.GONE : View.VISIBLE);
        };
        sec.setOnClickListener(x -> {
            mManSec = mManSec == WifiUtil.SEC_OPEN ? WifiUtil.SEC_PSK : WifiUtil.SEC_OPEN;
            bindSec.run();
        });
        bindSec.run();
        v.addView(sec, Ui.lpTop(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Theme.Space.ROW_GAP_SETUP_MANUAL));
        v.addView(mManPw, Ui.lpTop(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Theme.Space.SECTION_GAP));
        mManError = Ui.text(ctx(), Theme.Text.BODY, Ui.ERROR);
        mManError.setVisibility(View.GONE);
        v.addView(mManError, Ui.lpTop(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Theme.Space.TEXT_GAP_SETUP_LIST));
        LinearLayout btns = Ui.hbox(ctx());
        PillButton connect = Ui.button(ctx(), s(R.string.net_connect), true);
        connect.setOnClickListener(x -> submitManual());
        PillButton cancel = Ui.button(ctx(), s(R.string.action_cancel), false);
        cancel.setOnClickListener(x -> showList());
        btns.addView(connect);
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cl.setMarginStart(Ui.px(Theme.Space.ITEM_GAP_SETUP_MANUAL));
        btns.addView(cancel, cl);
        v.addView(btns, Ui.lpTop(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Theme.Space.ROW_GAP_SETUP_FAILED));
        mManSsid.setOnEditorActionListener((tv, id, ev) -> {
            mManSsid.hideIme();
            if (mManSec != WifiUtil.SEC_OPEN) mManPw.requestFocus();
            return true;
        });
        mManPw.setOnEditorActionListener((tv, id, ev) -> {
            mManPw.hideIme();
            submitManual();
            return true;
        });
        showPage(v, mManSsid);
    }

    private void submitManual() {
        String ssid = mManSsid.getText().toString().trim();
        if (ssid.isEmpty() || ssid.length() > 32) {
            mManError.setText(s(R.string.net_ssid_hint));
            mManError.setVisibility(View.VISIBLE);
            mManSsid.requestFocus();
            return;
        }
        String pw = mManSec == WifiUtil.SEC_OPEN ? null : mManPw.getText().toString();
        if (pw != null && (pw.length() < 8 || pw.length() > 63)) {
            mManError.setText(s(R.string.net_password_short));
            mManError.setVisibility(View.VISIBLE);
            mManPw.requestFocus();
            return;
        }
        mManSsid.hideIme();
        startAttempt(ssid, mManSec, pw, true, -1);
    }

    // ------------------------------------------------------------------ attempt + status page

    private void startAttempt(String ssid, int sec, String pw, boolean hidden, int networkId) {
        WifiManager w = wm();
        if (w == null) return;
        mActive = true;
        mASsid = ssid;
        mASec = sec;
        mAPw = pw;
        mAHidden = hidden;
        mANetId = networkId;
        mAStart = SystemClock.elapsedRealtime();
        mAOnTarget = 0;
        mALastSavedCheck = 0;
        mAShownCaptive = false;
        mAShownNoInternet = false;
        mAWrongBroadcast = false;
        mABaseline = 0;
        mANewConfig = networkId < 0;
        L.i("wifi connect ssid_hash=" + L.hash(ssid) + " sec=" + sec + (hidden ? " hidden" : "") + " start");
        showStatusPage();
        setStatus(R.drawable.lumen_ic_progress, s(R.string.net_connecting), null);
        host.bg.execute(() -> {
            try {
                List<WifiConfiguration> saved = w.getPrivilegedConfiguredNetworks();
                int base = WifiUtil.wrongPasswordCount(WifiUtil.findSaved(saved, ssid));
                WifiManager.ActionListener al = new WifiManager.ActionListener() {
                    @Override
                    public void onSuccess() {
                        L.i("wifi connect ssid_hash=" + L.hash(ssid) + " accepted");
                    }

                    @Override
                    public void onFailure(int reason) {
                        host.main.post(() -> {
                            if (mActive && ssid.equals(mASsid)) fail("error:" + reason, false);
                        });
                    }
                };
                host.main.post(() -> mABaseline = base);
                if (networkId >= 0) w.connect(networkId, al);
                else w.connect(WifiUtil.config(ssid, sec, pw, hidden), al);
            } catch (RuntimeException e) {
                L.w("wifi connect", e);
                host.main.post(() -> {
                    if (mActive && ssid.equals(mASsid)) fail("error:exception", false);
                });
            }
        });
        host.main.removeCallbacks(mPoll);
        host.main.postDelayed(mPoll, POLL_MS);
    }

    private void cancelAttempt(String why) {
        if (!mActive) return;
        L.i("wifi connect ssid_hash=" + L.hash(mASsid) + " result=" + why);
        mActive = false;
        host.main.removeCallbacks(mPoll);
    }

    private final Runnable mPoll = new Runnable() {
        @Override
        public void run() {
            if (!mActive || !mEntered) return;
            long now = SystemClock.elapsedRealtime();
            String cur = host.net == null ? null : host.net.wifiSsid();
            boolean onTarget = mASsid.equals(cur);
            if (onTarget && host.net.wifiValidated()) {
                success(now);
                return;
            }
            if (onTarget && host.net.wifiCaptive()) {
                if (!mAShownCaptive) {
                    mAShownCaptive = true;
                    L.i("wifi connect ssid_hash=" + L.hash(mASsid) + " captive portal");
                    setStatus(R.drawable.lumen_ic_alert, s(R.string.net_captive), null);
                    buttons(s(R.string.net_captive_open), v -> openCaptive(), s(R.string.net_choose_other), v -> chooseOther());
                }
            } else if (onTarget) {
                if (mAOnTarget == 0) {
                    mAOnTarget = now;
                    setStatus(R.drawable.lumen_ic_progress, s(R.string.net_checking), null);
                }
                if (!mAShownNoInternet && now - mAOnTarget > NO_INTERNET_MS) {
                    mAShownNoInternet = true;
                    L.i("wifi connect ssid_hash=" + L.hash(mASsid) + " result=no_internet");
                    setStatus(R.drawable.lumen_ic_alert, s(R.string.net_no_internet), null);
                    buttons(s(R.string.action_continue), v -> {
                        cancelAttempt("continue_without_internet");
                        host.state.setOffline(true);
                        host.next("next");
                    }, s(R.string.net_choose_other), v -> chooseOther());
                }
            } else {
                if (mAWrongBroadcast && secured()) {
                    wrongPassword();
                    return;
                }
                if (secured() && now - mALastSavedCheck >= 1000) {
                    mALastSavedCheck = now;
                    final String ssid = mASsid;
                    final long started = mAStart;
                    host.bg.execute(() -> {
                        WifiConfiguration c = null;
                        try {
                            c = WifiUtil.findSaved(wm().getPrivilegedConfiguredNetworks(), ssid);
                        } catch (RuntimeException ignored) {
                        }
                        boolean wrong = WifiUtil.wrongPasswordCount(c) > mABaseline
                                || (WifiUtil.disabledByWrongPassword(c) && SystemClock.elapsedRealtime() - started > 3000);
                        if (wrong) host.main.post(() -> {
                            if (mActive && ssid.equals(mASsid)) wrongPassword();
                        });
                    });
                }
                if (now - mAStart > CONNECT_TIMEOUT_MS) {
                    fail("timeout", true);
                    return;
                }
            }
            host.main.postDelayed(this, POLL_MS);
        }
    };

    private boolean secured() { return mASec == WifiUtil.SEC_PSK || mASec == WifiUtil.SEC_SAE; }

    private void success(long now) {
        L.i("wifi connect ssid_hash=" + L.hash(mASsid) + " result=ok ms=" + (now - mAStart));
        mActive = false;
        host.state.setOffline(false);
        setStatus(R.drawable.lumen_ic_check_circle, s(R.string.net_ok), null);
        if (mStButtons != null) mStButtons.removeAllViews();
        host.main.postDelayed(() -> {
            if (host.current() == this && mPage == P_STATUS && !mActive) host.next("next");
        }, 1000);
    }

    private void wrongPassword() {
        L.i("wifi connect ssid_hash=" + L.hash(mASsid) + " result=wrong_password");
        mActive = false;
        host.main.removeCallbacks(mPoll);
        forgetIfNew();
        WifiUtil.Ap a = mAps.get(mASsid);
        if (a == null) {
            a = new WifiUtil.Ap(mASsid);
        }
        a.sec = mASec;
        a.saved = false;
        a.networkId = -1;
        if (mAHidden) {
            showManual();
            mManSsid.setText(mASsid);
            mManError.setText(s(R.string.net_wrong_password));
            mManError.setVisibility(View.VISIBLE);
            mManPw.keepSelected(mAPw);
            mManPw.setError(true);
            mManPw.requestFocus();
        } else {
            showPassword(a, s(R.string.net_wrong_password), mAPw);
        }
    }

    private void fail(String why, boolean forget) {
        L.i("wifi connect ssid_hash=" + L.hash(mASsid) + " result=" + why);
        mActive = false;
        host.main.removeCallbacks(mPoll);
        if (forget) forgetIfNew();
        setStatus(R.drawable.lumen_ic_alert, s(R.string.net_cant_connect), null);
        buttons(s(R.string.net_try_again), v -> startAttempt(mASsid, mASec, mAPw, mAHidden, mANetId),
                s(R.string.net_choose_other), v -> chooseOther());
    }

    /** A config we created and that never worked is removed again (no stale disabled entries). */
    private void forgetIfNew() {
        if (!mANewConfig) return;
        final String ssid = mASsid;
        host.bg.execute(() -> {
            try {
                WifiConfiguration c = WifiUtil.findSaved(wm().getPrivilegedConfiguredNetworks(), ssid);
                if (c != null && !c.getNetworkSelectionStatus().hasEverConnected()) wm().forget(c.networkId, null);
            } catch (RuntimeException ignored) {
            }
        });
    }

    private void chooseOther() {
        cancelAttempt("choose_other");
        showList();
    }

    private void openCaptive() {
        Network n = host.net == null ? null : host.net.wifiNetwork();
        if (n == null) return;
        try {
            host.getSystemService(ConnectivityManager.class).startCaptivePortalApp(n);
            L.i("captive portal app started");
        } catch (RuntimeException e) {
            L.w("captive portal", e);
        }
    }

    private void showStatusPage() {
        setPage(P_STATUS);
        LinearLayout v = Ui.vbox(ctx());
        mStTitle = Ui.text(ctx(), Theme.Text.BODY_STRONG, Ui.TEXT);
        mStTitle.setText(mASsid);
        mStTitle.setMaxLines(2);
        mStTitle.setEllipsize(TextUtils.TruncateAt.END);
        v.addView(mStTitle);
        LinearLayout row = Ui.hbox(ctx());
        mStIcon = new StateIcon(ctx(), R.drawable.lumen_ic_progress, Ui.TEXT);
        row.addView(mStIcon, new LinearLayout.LayoutParams(Ui.px(40), Ui.px(40)));
        mStText = Ui.text(ctx(), Theme.Text.BODY_STRONG, Ui.TEXT);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tl.setMarginStart(Ui.px(Theme.Space.ICON_GAP));
        row.addView(mStText, tl);
        v.addView(row, Ui.lpTop(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Theme.Space.ROW_GAP_SETUP_FAILED_TOP));
        mStMsg = Ui.body(ctx(), "");
        mStMsg.setVisibility(View.GONE);
        v.addView(mStMsg, Ui.lpTop(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Theme.Space.TEXT_GAP));
        mStButtons = Ui.hbox(ctx());
        v.addView(mStButtons, Ui.lpTop(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Theme.Space.ROW_GAP));
        // focus holder while connecting: a quiet Cancel
        PillButton cancel = Ui.button(ctx(), s(R.string.action_cancel), false);
        cancel.setOnClickListener(x -> chooseOther());
        mStButtons.addView(cancel);
        showPage(v, cancel);
    }

    private void setStatus(int icon, String text, String msg) {
        if (mStIcon == null) return;
        int col = icon == R.drawable.lumen_ic_check_circle ? Ui.OK : icon == R.drawable.lumen_ic_alert ? Ui.ERROR : Ui.TEXT;
        mStIcon.show(icon, col);
        mStText.setTextColor(col);
        mStText.setText(text);
        mStMsg.setText(msg == null ? "" : msg);
        mStMsg.setVisibility(msg == null ? View.GONE : View.VISIBLE);
    }

    private void buttons(String a, View.OnClickListener la, String b, View.OnClickListener lb) {
        if (mStButtons == null) return;
        mStButtons.removeAllViews();
        PillButton pa = Ui.button(ctx(), a, true);
        pa.setOnClickListener(la);
        mStButtons.addView(pa);
        if (b != null) {
            PillButton pb = Ui.button(ctx(), b, false);
            pb.setOnClickListener(lb);
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            cl.setMarginStart(Ui.px(Theme.Space.ITEM_GAP));
            mStButtons.addView(pb, cl);
        }
        pa.requestFocus();
    }
}
