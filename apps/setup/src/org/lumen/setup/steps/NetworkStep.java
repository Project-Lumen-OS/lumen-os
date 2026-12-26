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
import org.lumen.setup.net.WifiAttempt;
import org.lumen.setup.net.WifiUtil;
import org.lumen.setup.ui.Field;
import org.lumen.setup.ui.Ui;
import org.lumen.system.SettingsPage;
import org.lumen.system.SystemPages;
import org.lumen.ui.page.PaneRow;
import org.lumen.ui.page.PillButton;
import org.lumen.ui.theme.Theme;

import java.util.List;

/**
 * Network: our own Wi-Fi list under "Wi-Fi networks nearby" (de-duplicated, by
 * signal, "Secured network" or "Open network", refreshed every 10 s), the empty state "No networks found" with
 * "Search again", password and hidden-network pages (the left column names the network and the password rule, a
 * wrong password marks the field and says so under it), inline progress (Connecting… -> Checking internet… ->
 * Connected), timeout / captive portal / no internet handling, Ethernet. A network of another kind (enterprise)
 * opens the Android Wi-Fi page. [Set up later] marks the wizard offline.
 *
 * This class turns the pages and talks to Android; the networks nearby are {@link WifiList}, what a try has come to {@link WifiAttempt}.
 */
public class NetworkStep extends Step {
    public static final String ID = "network";
    private static final long SCAN_MS = 10_000;
    private static final long POLL_MS = 500;

    private static final int P_CONNECTED = 0, P_LIST = 1, P_PASSWORD = 2, P_MANUAL = 3, P_STATUS = 4;
    /** Design y of the password field's caption. */
    private static final int TOP_PASSWORD = 330 - 34 - org.lumen.setup.ui.Ring.INSET;

    private WifiManager mWm;
    private int mPage = -1;
    private boolean mEntered;
    private boolean mReceiverOn;
    private final WifiList mList = new WifiList(this);
    /** The network being joined, null: none is. */
    WifiAttempt mAttempt;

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

    // status page
    private TextView mStText;
    private StateIcon mStIcon;
    private LinearLayout mStButtons;
    private PillButton mStCancel;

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

    /** Every page places itself (list 236, empty 250, password 330, the rest level with the title). */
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
            if (mAttempt != null) showStatusPage();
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
        if (mAttempt != null) host.main.post(mPoll);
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
                // Android has taken it away already
            }
            mReceiverOn = false;
        }
        if (mPw != null) mPw.hideIme();
    }

    @Override
    public void onResume() {
        // back from TvSettings Wi-Fi or the captive portal login
        if (!mEntered) return;
        if (mAttempt != null) {
            host.main.removeCallbacks(mPoll);
            host.main.post(mPoll);
        } else if (online() && (mPage == P_LIST || mPage == -1)) {
            showConnected();
        }
    }

    @Override
    public void onNetChanged() {
        if (!mEntered || mAttempt != null) return;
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
                cancelAttempt("back");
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
                mList.scanned();
                refreshList();
            } else if (WifiManager.WIFI_STATE_CHANGED_ACTION.equals(a)) {
                int st = i.getIntExtra(WifiManager.EXTRA_WIFI_STATE, WifiManager.WIFI_STATE_UNKNOWN);
                if (st == WifiManager.WIFI_STATE_ENABLED) startScan();
                if (mPage == P_LIST) mList.showState();
            } else if (WifiManager.SUPPLICANT_STATE_CHANGED_ACTION.equals(a)) {
                if (mAttempt != null && i.getIntExtra(WifiManager.EXTRA_SUPPLICANT_ERROR, 0) == WifiManager.ERROR_AUTHENTICATING) mAttempt.refused = true;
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


    void startScan() {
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
        StateIcon ic = new StateIcon(ctx(), eth ? R.drawable.lumen_ic_lan : WifiList.bars(4), Ui.TEXT);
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
        View v = mList.build();
        refreshList();
        mList.showState();
        showPage(v, null);
        // after the page's own focus request: a ScrollView not laid out yet refuses focus to its rows, so the page
        // alone would land on "Add network manually" when the networks arrived first
        v.post(mList::autoFocus);
    }

    boolean showsList() { return mPage == P_LIST; }

    boolean wifiOn() {
        WifiManager w = wm();
        return w != null && w.isWifiEnabled();
    }

    /** The Wi-Fi network joined now, null for none. */
    String wifiName() { return host.net == null ? null : host.net.wifiSsid(); }

    /** "Set up later", or on without a change when there is a network. */
    void later() {
        host.state.setOffline(!online());
        host.next(online() ? "next" : "skip");
    }

    @Override
    public boolean onKey(KeyEvent e) {
        if (mPage == P_LIST) mList.onKey(e);
        return false;
    }

    /** The scan results and the saved networks, read on the worker thread. */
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
            List<WifiUtil.Ap> found = WifiUtil.group(res, saved);
            host.main.post(() -> mList.set(found));
        });
    }

    /** OK on a network of the list. */
    void pick(String ssid) {
        WifiUtil.Ap a = mList.get(ssid);
        if (a == null) return;
        if (ssid.equals(wifiName()) && online()) {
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
        rows.addView(show, WifiList.rowLp());
        PaneRow connect = Ui.row(ctx(), R.drawable.lumen_ic_wifi, s(R.string.net_connect), null);
        connect.setOnClickListener(x -> submitPassword());
        rows.addView(connect, WifiList.rowLp());
        PaneRow other = Ui.row(ctx(), R.drawable.lumen_ic_arrow_back, s(R.string.net_choose_other), null);
        other.setOnClickListener(x -> showList());
        rows.addView(other, WifiList.rowLp());
        v.addView(rows, Ui.lpTop(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Theme.Space.ROW_GAP));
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

    void showManual() {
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

    // ------------------------------------------------------------------ joining a network

    void startAttempt(String ssid, int sec, String pw, boolean hidden, int networkId) {
        WifiManager w = wm();
        if (w == null) return;
        final WifiAttempt a = mAttempt = new WifiAttempt(ssid, sec, pw, hidden, networkId, SystemClock.elapsedRealtime());
        L.i("wifi connect ssid_hash=" + L.hash(ssid) + " sec=" + sec + (hidden ? " hidden" : "") + " start");
        showStatusPage();
        host.bg.execute(() -> {
            try {
                a.before(WifiUtil.wrongPasswordCount(WifiUtil.findSaved(w.getPrivilegedConfiguredNetworks(), ssid)));
                WifiManager.ActionListener al = new WifiManager.ActionListener() {
                    @Override
                    public void onSuccess() { L.i("wifi connect ssid_hash=" + L.hash(ssid) + " accepted"); }

                    @Override
                    public void onFailure(int reason) { host.main.post(() -> fail(a, "error:" + reason, false)); }
                };
                if (networkId >= 0) w.connect(networkId, al);
                else w.connect(WifiUtil.config(ssid, sec, pw, hidden), al);
            } catch (RuntimeException e) {
                L.w("wifi connect", e);
                host.main.post(() -> fail(a, "error:exception", false));
            }
        });
        host.main.removeCallbacks(mPoll);
        host.main.postDelayed(mPoll, POLL_MS);
    }

    void cancelAttempt(String why) {
        if (mAttempt == null) return;
        L.i("wifi connect ssid_hash=" + L.hash(mAttempt.ssid) + " result=" + why);
        ended();
    }

    private void ended() {
        mAttempt = null;
        host.main.removeCallbacks(mPoll);
    }

    /** Twice a second while a network is being joined: what it has come to ({@link WifiAttempt#look}) and what follows. */
    private final Runnable mPoll = new Runnable() {
        @Override
        public void run() {
            final WifiAttempt a = mAttempt;
            if (a == null || !mEntered) return;
            long now = SystemClock.elapsedRealtime();
            boolean joined = a.ssid.equals(wifiName());
            WifiAttempt.Phase before = a.phase(), is = a.look(now, joined, joined && host.net.wifiValidated(), joined && host.net.wifiCaptive());
            switch (is) {
                case CONNECTED: success(a, now); return;
                case WRONG_PASSWORD: wrongPassword(a); return;
                case TIMEOUT: fail(a, "timeout", true); return;
                default: break;
            }
            if (is != before) {
                L.i("wifi connect ssid_hash=" + L.hash(a.ssid) + " " + is);
                showPhase(a);
            }
            if (!joined && a.asksSaved(now)) askSaved(a);
            host.main.postDelayed(this, POLL_MS);
        }
    };

    /** The saved network knows about a refused password also where no broadcast tells it. */
    private void askSaved(WifiAttempt a) {
        host.bg.execute(() -> {
            WifiConfiguration c = null;
            try {
                c = WifiUtil.findSaved(wm().getPrivilegedConfiguredNetworks(), a.ssid);
            } catch (RuntimeException ignored) {
                // without the saved network the broadcasts and the time of the try decide
            }
            if (a.wrong(WifiUtil.wrongPasswordCount(c), WifiUtil.disabledByWrongPassword(c), SystemClock.elapsedRealtime())) host.main.post(() -> wrongPassword(a));
        });
    }

    private void success(WifiAttempt a, long now) {
        L.i("wifi connect ssid_hash=" + L.hash(a.ssid) + " result=ok ms=" + (now - a.start));
        ended();
        host.state.setOffline(false);
        setStatus(R.drawable.lumen_ic_check_circle, s(R.string.net_ok));
        mStButtons.removeAllViews();
        host.main.postDelayed(() -> {
            if (host.current() == this && mPage == P_STATUS && mAttempt == null) host.next("next");
        }, 1000);
    }

    private void wrongPassword(WifiAttempt a) {
        if (mAttempt != a) return;
        L.i("wifi connect ssid_hash=" + L.hash(a.ssid) + " result=wrong_password");
        ended();
        forgetIfNew(a);
        if (a.hidden) {
            showManual();
            mManSsid.setText(a.ssid);
            mManError.setText(s(R.string.net_wrong_password));
            mManError.setVisibility(View.VISIBLE);
            mManPw.keepSelected(a.password);
            mManPw.setError(true);
            mManPw.requestFocus();
            return;
        }
        WifiUtil.Ap ap = mList.get(a.ssid);
        if (ap == null) ap = new WifiUtil.Ap(a.ssid);
        ap.sec = a.sec;
        ap.saved = false;
        ap.networkId = -1;
        showPassword(ap, s(R.string.net_wrong_password), a.password);
    }

    void fail(WifiAttempt a, String why, boolean forget) {
        if (mAttempt != a) return;
        L.i("wifi connect ssid_hash=" + L.hash(a.ssid) + " result=" + why);
        ended();
        if (forget) forgetIfNew(a);
        setStatus(R.drawable.lumen_ic_alert, s(R.string.net_cant_connect));
        buttons(s(R.string.net_try_again), v -> startAttempt(a.ssid, a.sec, a.password, a.hidden, a.networkId), s(R.string.net_choose_other), v -> chooseOther());
    }

    /** A config we created and that never worked is removed again (no stale disabled entries). */
    private void forgetIfNew(WifiAttempt a) {
        if (a.networkId >= 0) return;
        host.bg.execute(() -> {
            try {
                WifiConfiguration c = WifiUtil.findSaved(wm().getPrivilegedConfiguredNetworks(), a.ssid);
                if (c != null && !c.getNetworkSelectionStatus().hasEverConnected()) wm().forget(c.networkId, null);
            } catch (RuntimeException e) {
                L.w("forget " + a.networkId, e);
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

    // ------------------------------------------------------------------ status page

    /** The page of the network being joined, as far as that has come (built again after a new language or theme). */
    private void showStatusPage() {
        setPage(P_STATUS);
        LinearLayout v = Ui.vbox(ctx());
        TextView title = Ui.text(ctx(), Theme.Text.BODY_STRONG, Ui.TEXT);
        title.setText(mAttempt.ssid);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        v.addView(title);
        LinearLayout row = Ui.hbox(ctx());
        mStIcon = new StateIcon(ctx(), R.drawable.lumen_ic_progress, Ui.TEXT);
        row.addView(mStIcon, new LinearLayout.LayoutParams(Ui.px(40), Ui.px(40)));
        mStText = Ui.text(ctx(), Theme.Text.BODY_STRONG, Ui.TEXT);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tl.setMarginStart(Ui.px(Theme.Space.ICON_GAP));
        row.addView(mStText, tl);
        v.addView(row, Ui.lpTop(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Theme.Space.ROW_GAP_SETUP_FAILED_TOP));
        mStButtons = Ui.hbox(ctx());
        v.addView(mStButtons, Ui.lpTop(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Theme.Space.ROW_GAP));
        showPhase(mAttempt);
        showPage(v, mStButtons.getChildAt(0));
    }

    private void showPhase(WifiAttempt a) {
        switch (a.phase()) {
            case CAPTIVE:
                setStatus(R.drawable.lumen_ic_alert, s(R.string.net_captive));
                buttons(s(R.string.net_captive_open), v -> openCaptive(), s(R.string.net_choose_other), v -> chooseOther());
                return;
            case NO_INTERNET:
                setStatus(R.drawable.lumen_ic_alert, s(R.string.net_no_internet));
                buttons(s(R.string.action_continue), v -> {
                    cancelAttempt("continue_without_internet");
                    host.state.setOffline(true);
                    host.next("next");
                }, s(R.string.net_choose_other), v -> chooseOther());
                return;
            default:
                setStatus(R.drawable.lumen_ic_progress, s(a.phase() == WifiAttempt.Phase.CHECKING ? R.string.net_checking : R.string.net_connecting));
                // focus holder while connecting: a quiet Cancel
                if (mStCancel != null && mStCancel.getParent() == mStButtons) return;
                mStButtons.removeAllViews();
                mStCancel = Ui.button(ctx(), s(R.string.action_cancel), false);
                mStCancel.setOnClickListener(x -> chooseOther());
                mStButtons.addView(mStCancel);
                mStCancel.requestFocus();
        }
    }

    private void setStatus(int icon, String text) {
        int col = icon == R.drawable.lumen_ic_check_circle ? Ui.OK : icon == R.drawable.lumen_ic_alert ? Ui.ERROR : Ui.TEXT;
        mStIcon.show(icon, col);
        mStText.setTextColor(col);
        mStText.setText(text);
    }

    private void buttons(String a, View.OnClickListener la, String b, View.OnClickListener lb) {
        mStButtons.removeAllViews();
        PillButton pa = Ui.button(ctx(), a, true);
        pa.setOnClickListener(la);
        mStButtons.addView(pa);
        PillButton pb = Ui.button(ctx(), b, false);
        pb.setOnClickListener(lb);
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cl.setMarginStart(Ui.px(Theme.Space.ITEM_GAP));
        mStButtons.addView(pb, cl);
        pa.requestFocus();
    }
}
