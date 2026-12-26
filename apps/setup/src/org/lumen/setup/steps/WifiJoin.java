// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.setup.steps;

import android.net.wifi.WifiConfiguration;
import android.net.wifi.WifiManager;
import android.os.SystemClock;

import org.lumen.setup.L;
import org.lumen.setup.SetupActivity;
import org.lumen.setup.net.WifiAttempt;
import org.lumen.setup.net.WifiUtil;

/**
 * Joins one network: asks Android for it, looks twice a second what has come of the try ({@link WifiAttempt} knows what that means) and tells
 * the {@link Listener} its end once. One try at a time; an answer to an older one changes nothing. Main thread, Android is asked on the worker.
 */
final class WifiJoin {
    interface Listener {
        /** The try has come one step further, or needs the user (a login, no internet). */
        void phase(WifiAttempt a);

        void joined();

        void wrongPassword(WifiAttempt a);

        void failed(WifiAttempt a);
    }

    private static final long POLL_MS = 500;

    private final SetupActivity host;
    private final Listener told;
    private WifiAttempt now;
    /** The step is on screen. */
    private boolean watched;

    WifiJoin(SetupActivity host, Listener told) {
        this.host = host;
        this.told = told;
    }

    /** The try that is under way, null: none is. */
    WifiAttempt now() { return now; }

    private WifiManager wm() { return host.getSystemService(WifiManager.class); }

    void start(WifiAttempt a) {
        WifiManager w = wm();
        if (w == null) return;
        now = a;
        L.i("wifi connect ssid_hash=" + L.hash(a.ssid) + " sec=" + a.sec + (a.hidden ? " hidden" : "") + " start");
        host.bg.execute(() -> {
            try {
                a.before(WifiUtil.wrongPasswordCount(WifiUtil.findSaved(w.getPrivilegedConfiguredNetworks(), a.ssid)));
                WifiManager.ActionListener al = new WifiManager.ActionListener() {
                    @Override
                    public void onSuccess() { L.i("wifi connect ssid_hash=" + L.hash(a.ssid) + " accepted"); }

                    @Override
                    public void onFailure(int reason) { host.main.post(() -> fail(a, "error:" + reason, false)); }
                };
                if (a.networkId >= 0) w.connect(a.networkId, al);
                else w.connect(WifiUtil.config(a.ssid, a.sec, a.password, a.hidden), al);
            } catch (RuntimeException e) {
                L.w("wifi connect", e);
                host.main.post(() -> fail(a, "error:exception", false));
            }
        });
        look(POLL_MS);
    }

    void cancel(String why) {
        if (now == null) return;
        L.i("wifi connect ssid_hash=" + L.hash(now.ssid) + " result=" + why);
        ended();
    }

    /** The step is entered or left. A try goes on without it and is looked at again when it is back. */
    void watch(boolean on) {
        watched = on;
        if (on) look(0);
        else host.main.removeCallbacks(poll);
    }

    /** At once: the user is back from a page of Android. */
    void look() { look(0); }

    private void look(long in) {
        host.main.removeCallbacks(poll);
        if (now != null && watched) host.main.postDelayed(poll, in);
    }

    /** Android refuses the password. */
    void refused() { if (now != null) now.refused = true; }

    private void ended() {
        now = null;
        host.main.removeCallbacks(poll);
    }

    private final Runnable poll = this::poll;

    private void poll() {
        final WifiAttempt a = now;
        if (a == null || !watched) return;
        long t = SystemClock.elapsedRealtime();
        boolean joined = host.net != null && a.ssid.equals(host.net.wifiSsid());
        WifiAttempt.Phase before = a.phase(), is = a.look(t, joined, joined && host.net.wifiValidated(), joined && host.net.wifiCaptive());
        switch (is) {
            case CONNECTED:
                L.i("wifi connect ssid_hash=" + L.hash(a.ssid) + " result=ok ms=" + (t - a.start));
                ended();
                told.joined();
                return;
            case WRONG_PASSWORD: wrongPassword(a); return;
            case TIMEOUT: fail(a, "timeout", true); return;
            default: break;
        }
        if (is != before) {
            L.i("wifi connect ssid_hash=" + L.hash(a.ssid) + " " + is);
            told.phase(a);
        }
        if (!joined && a.asksSaved(t)) askSaved(a);
        look(POLL_MS);
    }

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

    private void wrongPassword(WifiAttempt a) {
        if (now != a) return;
        L.i("wifi connect ssid_hash=" + L.hash(a.ssid) + " result=wrong_password");
        ended();
        forgetIfNew(a);
        told.wrongPassword(a);
    }

    void fail(WifiAttempt a, String why, boolean forget) {
        if (now != a) return;
        L.i("wifi connect ssid_hash=" + L.hash(a.ssid) + " result=" + why);
        ended();
        if (forget) forgetIfNew(a);
        told.failed(a);
    }

    /** A config we created and that never worked is removed again (no stale disabled entries). */
    private void forgetIfNew(WifiAttempt a) {
        if (a.networkId >= 0) return;
        host.bg.execute(() -> {
            try {
                WifiConfiguration c = WifiUtil.findSaved(wm().getPrivilegedConfiguredNetworks(), a.ssid);
                if (c != null && !c.getNetworkSelectionStatus().hasEverConnected()) wm().forget(c.networkId, null);
            } catch (RuntimeException e) {
                L.w("forget", e);
            }
        });
    }
}
