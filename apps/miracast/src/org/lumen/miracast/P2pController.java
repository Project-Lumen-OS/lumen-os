// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.miracast;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.MacAddress;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.wifi.WifiManager;
import android.net.wifi.p2p.WifiP2pConfig;
import android.net.wifi.p2p.WifiP2pDevice;
import android.net.wifi.p2p.WifiP2pGroup;
import android.net.wifi.p2p.WifiP2pInfo;
import android.net.wifi.p2p.WifiP2pManager;
import android.net.wifi.p2p.WifiP2pWfdInfo;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import org.lumen.miracast.core.Diag;
import org.lumen.miracast.core.DiscoveryHold;
import org.lumen.miracast.core.P2pCapability;
import org.lumen.miracast.core.P2pHealth;
import org.lumen.miracast.core.P2pRules;
import org.lumen.miracast.core.P2pState;
import org.lumen.miracast.core.P2pVerdict;

import java.util.Locale;

/**
 * Wi-Fi Direct side of the receiver, on the main thread.
 *
 * - Announces the projector as a WFD primary sink (setWfdInfo: CONFIGURE_WIFI_DISPLAY) under the
 *   chosen name (setDeviceName: NETWORK_SETTINGS), and stays discoverable with periodic discoverPeers like the
 *   stock XGIMI service. Never startListening: on the MediaTek TV vendors the framework turns it into a supplicant
 *   call the vendor lacks (configureExtListenWithParams) and loses its P2P interface until the next set-up.
 * - Watches that the framework's link to Wi-Fi Direct still answers ({@link P2pHealth}): calls failing with ERROR,
 *   or the link lost right after accepting a connection, reopen the channel so Android sets the interface up again,
 *   and the fault names the cause for the status line.
 * - Takes over the framework's "accept invitation?" dialog with an external approver bound to the
 *   broadcast address (Android 13+ treats it as the approver for every peer), so the receiver shows
 *   its own prompt or accepts by itself (MANAGE_WIFI_NETWORK_SELECTION). The framework drops that
 *   approver after every answer ({@link P2pRules#reattach}), so it is attached again each time.
 * - Reports group formation / loss to the service, which then runs the RTSP session.
 * - Finds out whether this unit can do Wi-Fi Direct at all ({@link P2pCapability}: what the framework answered, never
 *   the model or the chip) and reports the verdict, so the service shows or hides the quick menu tile.
 * Every step goes to the {@link Diag} stages (logcat tag LumenMiracastDiag).
 */
final class P2pController {
    static final String TAG = "LumenMiracast";

    interface Callback {
        /** A peer asks to connect: answer with {@link #answer}. type = WifiP2pManager.ExternalApproverRequestListener.REQUEST_TYPE_*. */
        void onConnectionRequest(WifiP2pDevice device, WifiP2pConfig config, int type);

        /** The framework made a PIN the peer must type (we show it). */
        void onPin(String peerAddress, String pin);

        void onGroupFormed(WifiP2pInfo info, WifiP2pGroup group);

        void onGroupGone();

        void onStateChanged();

        /** Wi-Fi Direct proven (YES) or missing (NO); definitive = NO that nothing can change on this boot. */
        void onCapability(P2pVerdict verdict, String why, boolean definitive);

        /** The link died right after a connection was accepted: keep it for this system build. */
        void onConnectBroken();
    }

    private static final long REASSERT_MS = 60_000;
    private static final long DISCOVER_RETRY_MS = 8_000;
    private static final long REATTACH_MS = 500;
    /** A closed channel lets Android tear the P2P interface down; the next call after this sets it up again. */
    private static final long REOPEN_MS = 3_000;
    /** After an accepted request: one harmless call this much later tells whether the link survived it. */
    private static final long ACCEPT_PROBE_MS = 4_000;
    /** After a wake the radio first finds the Wi-Fi network again; the search for phones would take it away from that. */
    private static final long AFTER_WAKE_MS = 15_000;
    /** So long something has to play before the search stops for it: a click or a short preview is no film. */
    private static final long FILM_STARTS_MS = 5_000;
    /** And so long it has to be quiet before the search goes on. A stream that waits for the network is silent too, and then needs the radio most. */
    private static final long FILM_ENDS_MS = 15_000;

    private final Context ctx;
    private final Callback cb;
    private final Diag diag;
    private final Handler main = new Handler(Looper.getMainLooper());
    private WifiP2pManager mgr;
    private WifiP2pManager.Channel channel;
    private boolean receiverOn, p2pEnabled, groupFormed, running, approverAttached, removingApprover;
    private String name;
    private P2pState state = P2pState.STOPPED;
    /** For the dump. */
    private String lastError;
    private final P2pCapability cap = new P2pCapability();
    private final P2pHealth health = new P2pHealth();
    private P2pVerdict reported = P2pVerdict.UNKNOWN;
    private boolean wifiOn;
    private WifiP2pWfdInfo wfd;
    /** Discovery held off while another receiver plays (AirPlay): its scans take the radio off the AP's channel. */
    private final DiscoveryHold hold = new DiscoveryHold();
    /** From the screen going off until {@link #AFTER_WAKE_MS} after it is on again. */
    private boolean asleep;
    /** An app can be heard, since when, and for how long it was heard before that without a real pause. */
    private boolean sounds;
    private long since, heard;
    /** That is a film or music, and the network of the projector is Wi-Fi: both together are {@link #quiet}. */
    private boolean film, overWifi;
    private volatile boolean quiet;

    P2pController(Context ctx, Callback cb, Diag diag) {
        this.ctx = ctx;
        this.cb = cb;
        this.diag = diag;
    }

    P2pState state() {
        return state;
    }

    /** What the status line names beyond the state (P2pHealth). */
    P2pHealth.Fault fault() {
        return health.fault();
    }

    /** The link died after an accepted connection on an earlier start of this system build. */
    void knownConnectBroken() {
        health.knownConnectBroken();
    }

    /** One line for dumpsys and the status page. */
    String summary() {
        return "state=" + state + " p2p=" + p2pEnabled + " group=" + groupFormed + " approver=" + approverAttached
                + " visible=discovery held=" + hold.remaining(now()) + "ms asleep=" + asleep + " film=" + film + " overWifi=" + overWifi + " fault=" + health.fault() + " lastError=" + lastError
                + " wifi=" + wifiOn + " wifiDirect=" + cap.verdict() + " (" + cap.why() + ")";
    }

    void start(String deviceName) {
        name = deviceName;
        running = true;
        mgr = ctx.getSystemService(WifiP2pManager.class);
        if (mgr == null || !ctx.getPackageManager().hasSystemFeature(PackageManager.FEATURE_WIFI_DIRECT)) {
            mgr = null;
            setState(P2pState.UNSUPPORTED);
            diag.fail(Diag.Stage.P2P, "no WifiP2pManager: android.hardware.wifi.direct missing");
            Log.w(TAG, "no WifiP2pManager: android.hardware.wifi.direct missing");
            decide(cap.noFramework("android.hardware.wifi.direct missing"));
            return;
        }
        openChannel();
        if (channel == null) return;
        WifiManager wm = ctx.getSystemService(WifiManager.class);
        onWifi(wm != null && wm.isWifiEnabled());
        if (!receiverOn) {
            IntentFilter f = new IntentFilter();
            f.addAction(WifiManager.WIFI_STATE_CHANGED_ACTION);
            f.addAction(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION);
            f.addAction(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION);
            f.addAction(WifiP2pManager.WIFI_P2P_DISCOVERY_CHANGED_ACTION);
            ctx.registerReceiver(receiver, f, Context.RECEIVER_NOT_EXPORTED);
            ctx.getSystemService(ConnectivityManager.class).registerDefaultNetworkCallback(network, main);
            receiverOn = true;
        }
        setState(P2pState.STARTING);
        main.postDelayed(reassert, REASSERT_MS);
    }

    void stop() {
        running = false;
        main.removeCallbacksAndMessages(null);
        cap.wifi(false, now());   // a stopped receiver makes no Wi-Fi Direct call: its time proves nothing
        if (mgr != null && channel != null) {
            try {
                mgr.stopPeerDiscovery(channel, null);
                if (approverAttached) {
                    removingApprover = true;
                    mgr.removeExternalApprover(channel, MacAddress.BROADCAST_ADDRESS, null);
                }
                WifiP2pWfdInfo off = new WifiP2pWfdInfo();
                off.setEnabled(false);
                mgr.setWfdInfo(channel, off, null);
                if (groupFormed) mgr.removeGroup(channel, null);
            } catch (Throwable t) {
                Log.w(TAG, "p2p stop: " + t);
            }
            channel.close();
        }
        channel = null;
        approverAttached = false;
        if (receiverOn) {
            ctx.getSystemService(ConnectivityManager.class).unregisterNetworkCallback(network);
            try {
                ctx.unregisterReceiver(receiver);
            } catch (IllegalArgumentException ignored) {
                // not registered
            }
            receiverOn = false;
        }
        setState(P2pState.STOPPED);
    }

    void rename(String deviceName) {
        name = deviceName;
        if (running && p2pEnabled) setName();
    }

    /** Answer for a pending request by the peer's device address. accept=false declines; how: for the diagnostics. */
    void answer(String deviceAddress, boolean accept, String how) {
        String what = (accept ? "accepted" : "declined") + " (" + how + ")";
        if (mgr == null || channel == null || deviceAddress == null) {
            diag.fail(Diag.Stage.ANSWER, what + " but there is no channel to answer " + deviceAddress);
            return;
        }
        try {
            mgr.setConnectionRequestResult(channel, MacAddress.fromString(deviceAddress),
                    accept ? WifiP2pManager.CONNECTION_REQUEST_ACCEPT : WifiP2pManager.CONNECTION_REQUEST_REJECT,
                    stageListener("answer " + what, Diag.Stage.ANSWER, what));
        } catch (Throwable t) {
            diag.fail(Diag.Stage.ANSWER, what + ": " + t);
            Log.w(TAG, "answer: " + t);
        }
        if (accept) {
            main.removeCallbacks(acceptProbe);
            main.postDelayed(acceptProbe, ACCEPT_PROBE_MS);
        }
    }

    /**
     * Did the link survive the accepted request? The framework answers it with a supplicant call; on a vendor that
     * lacks that call the framework loses its P2P interface and every later call fails with ERROR. Setting the same
     * WFD information again is a harmless call that tells it.
     */
    private final Runnable acceptProbe = () -> {
        if (!running || groupFormed || mgr == null || channel == null || wfd == null) return;
        mgr.setWfdInfo(channel, wfd, new WifiP2pManager.ActionListener() {
            @Override
            public void onSuccess() {
                healthOk();
            }

            @Override
            public void onFailure(int reason) {
                if (reason != P2pHealth.REASON_ERROR || groupFormed) return;
                lastError = "Wi-Fi Direct lost its link right after accepting a connection";
                Log.w(TAG, lastError + ": the system cannot finish connections on this unit");
                diag.fail(Diag.Stage.GROUP, lastError + " (the system's Wi-Fi part does not match this vendor's driver)");
                cb.onConnectBroken();
                act(health.lostAfterAccept(), "after an accepted connection");
            }
        });
    };

    /** Let the framework show its own dialog for this request (PIN entry or PIN display on our side). */
    void deferToSystem(String deviceAddress, String why) {
        if (mgr == null || channel == null || deviceAddress == null) return;
        try {
            mgr.setConnectionRequestResult(channel, MacAddress.fromString(deviceAddress),
                    WifiP2pManager.CONNECTION_REQUEST_DEFER_TO_SERVICE,
                    stageListener("defer", Diag.Stage.ANSWER, "given to the system PIN dialog (" + why + ")"));
        } catch (Throwable t) {
            diag.fail(Diag.Stage.ANSWER, "defer: " + t);
            Log.w(TAG, "defer: " + t);
        }
    }

    /** Ends the Wi-Fi Direct group (after the session or when the user stops). */
    void disconnect() {
        if (mgr != null && channel != null) mgr.removeGroup(channel, listener("removeGroup"));
    }

    // ------------------------------------------------------------------ setup

    private void openChannel() {
        final WifiP2pManager.Channel[] mine = new WifiP2pManager.Channel[1];
        channel = mine[0] = mgr.initialize(ctx, Looper.getMainLooper(), () -> {
            if (channel != mine[0]) return;                   // Android also tells of the end of a channel that we closed
            Log.w(TAG, "p2p channel lost; reopening");
            diag.waiting(Diag.Stage.P2P, "channel to the Wi-Fi Direct service lost, reopening");
            channel = null;
            approverAttached = false;
            if (running) main.postDelayed(() -> {
                if (running && channel == null) {
                    openChannel();
                    if (p2pEnabled) configure();
                }
            }, 2000);
        });
        if (channel == null) {
            lastError = "initialize failed";
            diag.fail(Diag.Stage.P2P, "WifiP2pManager.initialize returned no channel");
            setState(P2pState.UNSUPPORTED);
            decide(cap.noFramework("WifiP2pManager.initialize returned no channel"));
        }
    }

    // ------------------------------------------------------------------ capability

    private static long now() {
        return SystemClock.elapsedRealtime();
    }

    private void onWifi(boolean on) {
        wifiOn = on;
        decide(cap.wifi(on, now()));
        main.removeCallbacks(capCheck);
        long in = cap.nextCheckIn(now());
        if (in >= 0) main.postDelayed(capCheck, in + 100);
    }

    private final Runnable capCheck = () -> decide(cap.check(now()));

    /** A new verdict goes to the diagnostics, the status and the service (once per change). */
    private void decide(P2pVerdict v) {
        if (v == reported) return;
        reported = v;
        if (v == P2pVerdict.NO) {
            Log.w(TAG, "no Wi-Fi Direct on this unit: " + cap.why());
            diag.fail(Diag.Stage.P2P, "no Wi-Fi Direct on this unit: " + cap.why());
            setState(P2pState.UNSUPPORTED);
        } else if (v == P2pVerdict.YES) {
            Log.i(TAG, "Wi-Fi Direct works: " + cap.why());
            if (state == P2pState.UNSUPPORTED) setState(P2pState.STARTING);
        }
        cb.onCapability(v, cap.why(), cap.definitive());
    }

    private void configure() {
        if (mgr == null || channel == null) return;
        setName();
        wfd = new WifiP2pWfdInfo();
        wfd.setEnabled(true);
        wfd.setDeviceType(WifiP2pWfdInfo.DEVICE_TYPE_PRIMARY_SINK);
        wfd.setSessionAvailable(true);
        wfd.setControlPort(Prefs.CONTROL_PORT);
        wfd.setMaxThroughput(50);       // Mbit/s, as the stock XGIMI sink
        wfd.setContentProtectionSupported(false);
        String ie = String.format(Locale.ROOT, "subelement 0 = %04x%04x%04x (primary sink, available, port %d)",
                wfd.getDeviceInfo(), wfd.getControlPort(), wfd.getMaxThroughput(), wfd.getControlPort());
        mgr.setWfdInfo(channel, wfd, stageListener("setWfdInfo", Diag.Stage.WFD_IE, ie));
        attachApprover();
        becomeVisible();
    }

    private void attachApprover() {
        if (approverAttached || mgr == null || channel == null || !running) return;
        removingApprover = false;
        try {
            mgr.addExternalApprover(channel, MacAddress.BROADCAST_ADDRESS, approver);
        } catch (Throwable t) {
            diag.fail(Diag.Stage.APPROVER, "addExternalApprover: " + t);
            Log.w(TAG, "addExternalApprover: " + t);
        }
    }

    private void setName() {
        mgr.setDeviceName(channel, name, stageListener("setDeviceName " + name, Diag.Stage.NAME, name));
    }

    /** Discovery alternates search and listen, so phones find the projector while it runs (the stock way). */
    private void becomeVisible() {
        if (mgr == null || channel == null || groupFormed || !running || asleep || hold.held(now())) return;
        if (quiet) {
            // ready, and the status line says what keeps phones away
            if (p2pEnabled) setState(P2pState.VISIBLE);
            return;
        }
        mgr.discoverPeers(channel, stageListener("discoverPeers", Diag.Stage.VISIBLE, "discovery"));
    }

    /** One search is planned at a time: every end of a search asks for the next one, and each of them takes the radio away from the Wi-Fi network. */
    private void visibleIn(long ms) {
        main.removeCallbacks(visible);
        main.postDelayed(visible, ms);
    }

    private final Runnable visible = this::becomeVisible;

    /**
     * No discovery for ms (a lease the holder renews), 0 = discover again at once. The stock firmware stops its screen
     * mirroring service while its AirPlay screen is in front for the same reason: the scans of discovery take the
     * one radio off the access point's channel every second, and AirPlay's packets come in bursts.
     */
    void holdDiscovery(long ms) {
        boolean changed = hold.set(now(), ms);
        main.removeCallbacks(holdEnd);
        if (hold.held(now())) {
            main.postDelayed(holdEnd, hold.remaining(now()));
            if (changed) {
                Log.i(TAG, "discovery held for " + ms + " ms (another receiver plays)");
                if (mgr != null && channel != null) mgr.stopPeerDiscovery(channel, null);
            }
        } else if (changed) {
            Log.i(TAG, "discovery hold ended");
            becomeVisible();
        }
    }

    /**
     * An app began or stopped to play sound. The search takes the one radio off the channel of the network, in two pauses of
     * 200 to 330 ms every 1.2 seconds (measured on an RS30 Pro Flagship: the router answers after 35 to 100 ms with the search
     * and after 3 ms without), and a film from the network stutters. So nobody searches while something plays, and phones find
     * the projector again when it is paused.
     *
     * A stream that stutters is silent again and again before it has sounded for {@link #FILM_STARTS_MS} in one piece, so the
     * pieces are added up until a silence of {@link #FILM_ENDS_MS}.
     */
    void sound(boolean plays) {
        if (!running || plays == sounds) return;
        sounds = plays;
        main.removeCallbacks(filmStarts);
        main.removeCallbacks(filmEnds);
        if (plays) {
            since = now();
            if (!film) main.postDelayed(filmStarts, Math.max(0, FILM_STARTS_MS - heard));
        } else {
            heard += now() - since;
            main.postDelayed(filmEnds, FILM_ENDS_MS);
        }
    }

    private final Runnable filmStarts = () -> film(true), filmEnds = () -> film(false);

    private void film(boolean on) {
        film = on;
        if (!on) heard = 0;
        judge();
    }

    /** The network of the projector. Behind a film the search matters only to one over Wi-Fi: with a cable it disturbs nobody. */
    private final ConnectivityManager.NetworkCallback network = new ConnectivityManager.NetworkCallback() {
        @Override
        public void onCapabilitiesChanged(Network n, NetworkCapabilities c) {
            overWifi = c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
            judge();
        }

        @Override
        public void onLost(Network n) {
            overWifi = false;
            judge();
        }
    };

    /** The film or the network has changed: no search any more, or a search again. */
    private void judge() {
        boolean now = film && overWifi;
        if (!running || now == quiet) return;
        quiet = now;
        if (quiet) {
            Log.i(TAG, "no discovery while something plays");
            endSearch();
        } else {
            becomeVisible();
        }
        cb.onStateChanged();
    }

    private void endSearch() {
        if (mgr != null && channel != null && !groupFormed) mgr.stopPeerDiscovery(channel, null);
    }

    /** Something plays over Wi-Fi, and nobody searches. Any thread. */
    boolean quietForFilm() {
        return quiet;
    }

    /**
     * The screen went off, before the projector sleeps, or came on again. Nobody can mirror to a projector that is off,
     * and a search that is under way goes on in the middle of the wake, while the driver still brings the module back.
     * Android waits with the sleep until every receiver of SCREEN_OFF has returned.
     */
    void sleeps(boolean off) {
        main.removeCallbacks(awake);
        if (!off) {
            if (asleep) main.postDelayed(awake, AFTER_WAKE_MS);
            return;
        }
        if (asleep) return;
        asleep = true;
        Log.i(TAG, "no discovery while the screen is off");
        if (mgr != null && channel != null) mgr.stopPeerDiscovery(channel, null);
    }

    private final Runnable awake = () -> {
        asleep = false;
        becomeVisible();
    };

    /** The lease ran out without a renewal (the holder ended or died): visible again. */
    private final Runnable holdEnd = () -> {
        hold.set(now(), 0);
        Log.i(TAG, "discovery hold ran out");
        becomeVisible();
    };

    /**
     * The framework lost its link to the supplicant's P2P interface: close the channel (the last client gone, Android
     * tears the interface down) and open a new one, whose first call sets the interface up again.
     */
    private void restart(String why) {
        if (!running || mgr == null) return;
        Log.w(TAG, "Wi-Fi Direct stopped answering (" + why + "), reopening the channel");
        diag.waiting(Diag.Stage.P2P, "stopped answering (" + why + "), reopening the channel so the system sets it up again");
        main.removeCallbacks(acceptProbe);
        if (channel != null) {
            try {
                channel.close();
            } catch (Throwable t) {
                Log.w(TAG, "channel close: " + t);
            }
        }
        channel = null;
        approverAttached = false;
        setState(P2pState.STARTING);
        main.postDelayed(() -> {
            if (!running || channel != null) return;
            openChannel();
            if (p2pEnabled) configure();
        }, REOPEN_MS);
    }

    private void act(P2pHealth.Action a, String why) {
        cb.onStateChanged();
        if (a == P2pHealth.Action.RESTART) restart(why);
    }

    private void healthOk() {
        P2pHealth.Fault was = health.fault();
        health.ok();
        if (health.fault() != was) cb.onStateChanged();
    }

    private void healthFailed(int reason, String what) {
        P2pHealth.Fault was = health.fault();
        P2pHealth.Action a = health.failed(reason, now());
        if (a == P2pHealth.Action.RESTART) act(a, what + " failed (" + reasonName(reason) + ")");
        else if (health.fault() != was) cb.onStateChanged();
    }

    /** Periodically re-announce: some framework paths stop discovery silently (scan, group removal). */
    private final Runnable reassert = new Runnable() {
        @Override
        public void run() {
            if (!running) return;
            if (p2pEnabled && !groupFormed) {
                attachApprover();
                becomeVisible();
            }
            main.postDelayed(this, REASSERT_MS);
        }
    };

    private final WifiP2pManager.ExternalApproverRequestListener approver = new WifiP2pManager.ExternalApproverRequestListener() {
        @Override
        public void onAttached(MacAddress addr) {
            approverAttached = true;
            Log.i(TAG, "approver attached " + addr);
            diag.ok(Diag.Stage.APPROVER, "attached for " + addr);
        }

        @Override
        public void onDetached(MacAddress addr, int reason) {
            Log.i(TAG, "approver detached " + addr + " reason " + P2pRules.detachName(reason));
            if (!MacAddress.BROADCAST_ADDRESS.equals(addr)) return;
            approverAttached = false;
            if (P2pRules.reattach(reason, running, removingApprover)) {
                // the framework's normal step after every answer: the next request must reach us again
                diag.waiting(Diag.Stage.APPROVER, "detached (" + P2pRules.detachName(reason) + "), attaching again");
                main.postDelayed(P2pController.this::attachApprover, REATTACH_MS);
            } else if (running) {
                diag.fail(Diag.Stage.APPROVER, "detached (" + P2pRules.detachName(reason) + "): the system dialog asks instead");
            }
        }

        @Override
        public void onConnectionRequested(int type, WifiP2pConfig config, WifiP2pDevice device) {
            int wps = config != null && config.wps != null ? config.wps.setup : -1;
            // the framework passes mPeers.get(address): null when the sender was never seen in a scan (listen
            // mode), so build the device from the request's address instead of leaving the request unanswered
            WifiP2pDevice dev = device;
            if (dev == null && config != null && config.deviceAddress != null) {
                dev = new WifiP2pDevice();
                dev.deviceAddress = config.deviceAddress;
            }
            String who = dev == null ? "?" : dev.deviceAddress;     // never its name: this goes into the log and into a problem report
            Log.i(TAG, "connection request type=" + type + " from " + who + " wps=" + wps);
            diag.newAttempt(who + " type=" + typeName(type) + " wps=" + P2pRules.wpsName(wps)
                    + " wfd=" + (dev != null && dev.getWfdInfo() != null ? "port " + dev.getWfdInfo().getControlPort() : "none")
                    + (device == null ? " (sender not in the scan list)" : ""));
            if (dev == null) {
                diag.fail(Diag.Stage.ANSWER, "request without a sender address");
                return;
            }
            if (!P2pRules.ownPrompt(wps)) {
                // a PIN method (Windows may ask for one): the framework's own dialog has the PIN entry
                // (KEYPAD: the sender has the keypad, this side shows the PIN) and the PIN display, and
                // drives the matching supplicant calls. Push button (PBC, what phones use) gets our prompt.
                deferToSystem(dev.deviceAddress, P2pRules.wpsName(wps));
                return;
            }
            cb.onConnectionRequest(dev, config, type);
        }

        @Override
        public void onPinGenerated(MacAddress addr, String pin) {
            Log.i(TAG, "pin for " + addr);
            diag.ok(Diag.Stage.ANSWER, "PIN shown for " + addr);
            cb.onPin(addr != null ? addr.toString() : "", pin);
        }
    };

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            switch (String.valueOf(i.getAction())) {
                case WifiManager.WIFI_STATE_CHANGED_ACTION ->
                        wifiSaid(i.getIntExtra(WifiManager.EXTRA_WIFI_STATE, WifiManager.WIFI_STATE_UNKNOWN) == WifiManager.WIFI_STATE_ENABLED);
                case WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION -> p2pSaid(i.getIntExtra(WifiP2pManager.EXTRA_WIFI_STATE,
                        WifiP2pManager.WIFI_P2P_STATE_DISABLED) == WifiP2pManager.WIFI_P2P_STATE_ENABLED);
                case WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION -> groupSaid(i.getParcelableExtra(WifiP2pManager.EXTRA_WIFI_P2P_INFO, WifiP2pInfo.class),
                        i.getParcelableExtra(WifiP2pManager.EXTRA_WIFI_P2P_GROUP, WifiP2pGroup.class));
                case WifiP2pManager.WIFI_P2P_DISCOVERY_CHANGED_ACTION ->
                        discoverySaid(i.getIntExtra(WifiP2pManager.EXTRA_DISCOVERY_STATE, WifiP2pManager.WIFI_P2P_DISCOVERY_STOPPED));
                default -> { }
            }
        }
    };

    private void wifiSaid(boolean on) {
        if (on != wifiOn) Log.i(TAG, "wifi " + (on ? "on" : "off"));
        if (!on) health.wifiOff();
        onWifi(on);
    }

    private void p2pSaid(boolean on) {
        Log.i(TAG, "p2p " + (on ? "enabled" : "disabled"));
        p2pEnabled = on;
        if (on) {
            diag.ok(Diag.Stage.P2P, "enabled");
            configure();
        } else if (cap.verdict() == P2pVerdict.NO) {
            setState(P2pState.UNSUPPORTED);
        } else if (wifiOn) {
            // Wi-Fi is on: the framework sets the Wi-Fi Direct interface up for our channel (or cannot)
            diag.waiting(Diag.Stage.P2P, "disabled while Wi-Fi is on, waiting for the Wi-Fi Direct interface");
            setState(P2pState.STARTING);
        } else {
            diag.fail(Diag.Stage.P2P, "disabled (Wi-Fi is off)");
            setState(P2pState.WIFI_OFF);
        }
    }

    private void groupSaid(WifiP2pInfo info, WifiP2pGroup group) {
        boolean formed = info != null && info.groupFormed;
        if (formed == groupFormed) return;
        groupFormed = formed;
        if (formed) {
            String g = "go=" + info.isGroupOwner + " goAddr=" + info.groupOwnerAddress
                    + " iface=" + (group != null ? group.getInterface() : null)
                    + " freq=" + (group != null ? group.getFrequency() : 0)
                    + " clients=" + (group != null ? group.getClientList().size() : 0);
            Log.i(TAG, "group formed: " + g);
            diag.ok(Diag.Stage.GROUP, g);
            setState(P2pState.CONNECTED);
            cb.onGroupFormed(info, group);
        } else {
            Log.i(TAG, "group gone");
            cb.onGroupGone();
            setState(P2pState.STARTING);
            visibleIn(1000);
        }
    }

    private void discoverySaid(int state) {
        if (state == WifiP2pManager.WIFI_P2P_DISCOVERY_STOPPED && running && !groupFormed) visibleIn(DISCOVER_RETRY_MS);
        else if (state == WifiP2pManager.WIFI_P2P_DISCOVERY_STARTED) {
            setState(P2pState.VISIBLE);
            // Android searches by itself after a connection that failed, and goes on with a search that Wi-Fi had put off
            if (quiet) endSearch();
        }
    }

    private WifiP2pManager.ActionListener listener(String what) { return stageListener(what, null, null); }

    /** As {@link #listener}, and the result goes to one diagnostics stage. */
    private WifiP2pManager.ActionListener stageListener(String what, Diag.Stage stage, String okDetail) {
        return new WifiP2pManager.ActionListener() {
            @Override
            public void onSuccess() {
                Log.i(TAG, what + " ok");
                if (stage != null) diag.ok(stage, okDetail);
                decide(cap.proven(what + " ok"));
                healthOk();
                if (stage == Diag.Stage.VISIBLE) setState(P2pState.VISIBLE);
            }

            @Override
            public void onFailure(int reason) {
                lastError = what + " failed (" + reasonName(reason) + ")";
                Log.w(TAG, lastError);
                if (stage != null) diag.fail(stage, lastError);
                decide(cap.callFailed(reason, what));
                healthFailed(reason, what);
            }
        };
    }

    static String reasonName(int reason) {
        switch (reason) {
            case WifiP2pManager.ERROR: return "error";
            case WifiP2pManager.P2P_UNSUPPORTED: return "unsupported";
            case WifiP2pManager.BUSY: return "busy";
            case WifiP2pManager.NO_SERVICE_REQUESTS: return "no service requests";
            default: return "reason " + reason;
        }
    }

    private static String typeName(int type) {
        switch (type) {
            case WifiP2pManager.ExternalApproverRequestListener.REQUEST_TYPE_NEGOTIATION: return "negotiation";
            case WifiP2pManager.ExternalApproverRequestListener.REQUEST_TYPE_INVITATION: return "invitation";
            case WifiP2pManager.ExternalApproverRequestListener.REQUEST_TYPE_JOIN: return "join";
            default: return String.valueOf(type);
        }
    }

    private void setState(P2pState s) {
        if (state == s) return;
        state = s;
        cb.onStateChanged();
    }
}
