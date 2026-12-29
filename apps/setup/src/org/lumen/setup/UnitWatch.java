// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.setup;

import android.os.Bundle;

import org.lumen.setup.net.TimeZones;
import org.lumen.setup.net.TzLookup;
import org.lumen.setup.steps.NetworkStep;
import org.lumen.setup.steps.Step;
import org.lumen.setup.steps.ThemeStep;
import org.lumen.setup.steps.WelcomeStep;

import java.util.TimeZone;

/**
 * What the wizard finds out about the projector while the user is at the steps: whether the projector app answers, whether the remote is
 * connected, whether there is Alice, and the time zone of the place. The steps read it. Main thread.
 */
public final class UnitWatch {
    /** On the first start of a projector the projector app may need its time: it is asked again until it answers. */
    private static final long AGAIN_MS = 3_000;
    /** The servers that know the place of an address: this often, with this much time in between. */
    private static final int PLACE_TRIES = 4;
    private static final long PLACE_AGAIN_MS = 20_000;

    private final SetupActivity host;
    /** null = not known yet, then whether the projector app (SetupBridge) has answered. */
    public Boolean bridgeOk;
    /** Lumen moves the focus and the keystone of this projector. The projector app says it when it has none of them. */
    public boolean placesPicture = true;
    public boolean remoteConnected;
    /** Alice of this projector, null = none, or not known yet. */
    public Bundle alice;
    private int placeTries;
    /** The place may be asked for: no answer is under way, and none has come. */
    private boolean placeDue = true;
    private final Runnable again = this::ask, remoteAgain = this::remoteAhead, placeAgain = () -> {
        placeDue = true;
        place();
    };

    UnitWatch(SetupActivity host) { this.host = host; }

    void start() { ask(); }

    /** The end of the setup runs. */
    void stop() {
        host.main.removeCallbacks(again);
        host.main.removeCallbacks(remoteAgain);
        host.main.removeCallbacks(placeAgain);
    }

    private boolean over() { return host.isDestroyed() || host.finishing(); }

    private void ask() {
        Bridge.ping(host, r -> {
            if (over()) return;
            boolean ok = Bridge.ok(r) && r.getInt("version", 0) >= Bridge.API;
            if (bridgeOk == null || ok != bridgeOk) L.i("bridge ping ok=" + ok + " projector=" + (r == null ? "?" : r.get("projectorVersion")));
            bridgeOk = ok;
            if (ok) placesPicture = r.getBoolean("picture", true);
            host.refreshDots();
            if (!ok) {
                host.main.postDelayed(again, AGAIN_MS);
                return;
            }
            Bridge.remoteState(host, this::remoteSaid);
            Bridge.feature(host, "alice", f -> {
                alice = Bridge.ok(f) && f.getBoolean("enabled", false) ? f : null;
                host.refreshDots();
            });
            host.main.postDelayed(remoteAgain, AGAIN_MS);
        });
    }

    // ------------------------------------------------------------------ the remote

    /** Between the remote step and the last one that shows it: a remote that connects late is known by then. */
    private void remoteAhead() {
        Step s = host.current();
        if (s == null || over()) return;
        String id = s.id();
        if (!WelcomeStep.ID.equals(id) && !ThemeStep.ID.equals(id) && !NetworkStep.ID.equals(id)) return;
        Bridge.remoteState(host, this::remoteSaid);
        host.main.postDelayed(remoteAgain, AGAIN_MS);
    }

    private void remoteSaid(Bundle r) { if (Bridge.ok(r)) remote(r.getBoolean("connected", false)); }

    /** The XGIMI remote is connected (its keys work) or not. */
    public void remote(boolean connected) {
        if (connected && !remoteConnected) L.i("remote connected (bridge)");
        remoteConnected = connected;
        if (connected) host.state.setRemoteSeen(true);
    }

    // ------------------------------------------------------------------ the time zone

    /** There is internet: the time zone of the place is asked for, once it is known never again. */
    void online() { place(); }

    private void place() {
        if (!placeDue || over() || host.state.tzManual() || host.net == null || !host.net.online()) return;
        placeDue = false;
        placeTries++;
        Thread t = new Thread(() -> {
            TzLookup.Result r = TzLookup.lookup(host.getApplicationContext());
            host.main.post(() -> placed(r));
        }, "lumen-setup-geo");
        t.setDaemon(true);
        t.start();
    }

    private void placed(TzLookup.Result r) {
        if (r == null) {
            L.i("tz source=none try=" + placeTries + " id=" + TimeZone.getDefault().getID());
            if (placeTries < PLACE_TRIES && !over()) host.main.postDelayed(placeAgain, PLACE_AGAIN_MS);
            return;
        }
        host.state.setGeoCountry(r.country);
        if (host.state.tzManual() || !TimeZones.apply(host, r.tz)) return;
        host.state.setTzSource(r.src);
        TimeZone.setDefault(TimeZone.getTimeZone(r.tz));
        L.i("tz source=" + r.src + " id=" + r.tz);
        Step s = host.current();
        if (s != null) s.onNetChanged(); // lets the summary re-read the zone
    }
}
