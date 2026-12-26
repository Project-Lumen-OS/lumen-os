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
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.lumen.icons.StateIcon;
import org.lumen.setup.L;
import org.lumen.setup.R;
import org.lumen.setup.SetupActivity;
import org.lumen.setup.net.WifiAttempt;
import org.lumen.setup.net.WifiUtil;
import org.lumen.setup.ui.Ui;
import org.lumen.system.SettingsPage;
import org.lumen.system.SystemPages;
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
 * This class turns the pages. The networks nearby are {@link WifiList}; {@link PasswordPage}, {@link ManualPage} and {@link JoinPage} are what
 * they are called; joining a network, and what has come of the try, is {@link WifiJoin}.
 */
public class NetworkStep extends Step {
    public static final String ID = "network";
    private static final long SCAN_MS = 10_000;

    private static final int P_CONNECTED = 0, P_LIST = 1, P_PASSWORD = 2, P_MANUAL = 3, P_STATUS = 4;
    private WifiManager mWm;
    private int mPage = -1;
    private boolean mEntered;
    private boolean mReceiverOn;
    private final WifiList mList = new WifiList(this);
    /** Joins the network that the user has picked. */
    final WifiJoin mJoin;
    /** The page of it while it shows, else null. */
    private JoinPage mJoinPage;
    /** The page for a password while it shows, else null, and its network. */
    private PasswordPage mPassword;
    private WifiUtil.Ap mTarget;
    /** What the page of a network by hand starts with: the last choice. */
    private int mManualSec = WifiUtil.SEC_PSK;

    public NetworkStep(SetupActivity h) {
        super(h);
        mJoin = new WifiJoin(h, new Joining());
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
        if (page != P_PASSWORD) mPassword = null;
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
            if (mJoin.now() != null) showJoining();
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
        mJoin.watch(true);
    }

    @Override
    public void onExit() {
        mEntered = false;
        host.main.removeCallbacks(mScanTick);
        mJoin.watch(false);
        if (mReceiverOn) {
            try {
                host.unregisterReceiver(mRcv);
            } catch (RuntimeException ignored) {
                // Android has taken it away already
            }
            mReceiverOn = false;
        }
        if (mPassword != null) mPassword.field.hideIme();
    }

    @Override
    public void onResume() {
        // back from TvSettings Wi-Fi or the captive portal login
        if (!mEntered) return;
        if (mJoin.now() != null) mJoin.look();
        else if (online() && (mPage == P_LIST || mPage == -1)) showConnected();
    }

    @Override
    public void onNetChanged() {
        if (!mEntered || mJoin.now() != null) return;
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
                mJoin.cancel("back");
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
                if (i.getIntExtra(WifiManager.EXTRA_SUPPLICANT_ERROR, 0) == WifiManager.ERROR_AUTHENTICATING) mJoin.refused();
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
            join(a.ssid, a.sec, null, false, a.networkId);
            return;
        }
        if (!a.secured()) {
            join(a.ssid, a.sec, null, false, -1);
            return;
        }
        showPassword(a, null, null);
    }

    /** Other options: the Android Wi-Fi page through the shared chain (lumen-system), as the remote step's page. */
    private void openWifiSettings() {
        if (SystemPages.open(host, SettingsPage.NETWORK)) L.i("wifi other options -> Android settings");
        else L.w("wifi settings: no way opens the Wi-Fi page");
    }

    // ------------------------------------------------------------------ the pages of one network

    /** After a wrong password {@code typed} comes back selected. */
    private void showPassword(WifiUtil.Ap a, String error, String typed) {
        mTarget = a;
        setPage(P_PASSWORD);
        PasswordPage p = new PasswordPage(this, a.sec, error, typed, pw -> join(a.ssid, a.sec, pw, false, -1), this::showList);
        mPassword = p;
        showPage(p.view, p.field);
        p.field.postDelayed(() -> {
            if (mPassword == p && p.field.isAttachedToWindow()) p.field.showIme();
        }, 280);
    }

    void showManual() { showManual(mManualSec); }

    private ManualPage showManual(int security) {
        setPage(P_MANUAL);
        ManualPage p = new ManualPage(this, security, (ssid, sec, pw) -> {
            mManualSec = sec;
            join(ssid, sec, pw, true, -1);
        }, this::showList);
        showPage(p.view, p.name);
        return p;
    }

    void join(String ssid, int sec, String pw, boolean hidden, int networkId) {
        join(new WifiAttempt(ssid, sec, pw, hidden, networkId, SystemClock.elapsedRealtime()));
    }

    private void join(WifiAttempt a) {
        mJoin.start(a);
        if (mJoin.now() == a) showJoining();
    }

    /** The page of the network being joined, as far as that has come (built again after a new language or theme). */
    private void showJoining() {
        setPage(P_STATUS);
        mJoinPage = new JoinPage(this, mJoin.now(), new JoinPresses());
        showPage(mJoinPage.view, mJoinPage.focus());
    }

    /** What comes of a try. */
    private final class Joining implements WifiJoin.Listener {
        @Override
        public void phase(WifiAttempt a) { mJoinPage.phase(a); }

        @Override
        public void joined() {
            host.state.setOffline(false);
            mJoinPage.joined();
            host.main.postDelayed(() -> {
                if (host.current() == NetworkStep.this && mPage == P_STATUS && mJoin.now() == null) host.next("next");
            }, 1000);
        }

        @Override
        public void wrongPassword(WifiAttempt a) {
            if (a.hidden) {
                showManual(a.sec).wrongPassword(a);
                return;
            }
            WifiUtil.Ap ap = mList.get(a.ssid);
            if (ap == null) ap = new WifiUtil.Ap(a.ssid);
            ap.sec = a.sec;
            ap.saved = false;
            ap.networkId = -1;
            showPassword(ap, s(R.string.net_wrong_password), a.password);
        }

        @Override
        public void failed(WifiAttempt a) { mJoinPage.failed(a); }
    }

    private final class JoinPresses implements JoinPage.Actions {
        @Override
        public void login() {
            Network n = host.net == null ? null : host.net.wifiNetwork();
            if (n == null) return;
            try {
                host.getSystemService(ConnectivityManager.class).startCaptivePortalApp(n);
                L.i("captive portal app started");
            } catch (RuntimeException e) {
                L.w("captive portal", e);
            }
        }

        @Override
        public void withoutInternet() {
            mJoin.cancel("continue_without_internet");
            host.state.setOffline(true);
            host.next("next");
        }

        @Override
        public void again(WifiAttempt a) { join(a.ssid, a.sec, a.password, a.hidden, a.networkId); }

        @Override
        public void other() {
            mJoin.cancel("choose_other");
            showList();
        }
    }
}
