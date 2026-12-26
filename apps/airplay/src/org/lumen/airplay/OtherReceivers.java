/*
 * The receivers that stand beside AirPlay on the casting page, asked again and again while it is open: screen mirroring
 * (org.lumen.miracast, read and switched through its control provider) and DLNA (Lumen Play is the renderer). A receiver that does not
 * answer is asked again only when the last question has come back.
 *
 * Copyright (C) 2026 Lumen OS
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package org.lumen.airplay;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.net.wifi.WifiManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Log;

import org.lumen.airplay.cast.CardState;
import org.lumen.airplay.cast.CastRules;
import org.lumen.airplay.cast.DlnaProbe;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

/** Main thread, the questions are asked on a thread of its own. */
final class OtherReceivers {
    private static final String TAG = CastActivity.TAG;
    /** The Miracast sink's control provider (apps/miracast StateProvider), signature permission CONTROL. */
    static final String MIRACAST = "org.lumen.miracast";
    private static final Uri MIRACAST_URI = Uri.parse("content://" + MIRACAST);
    /** Lumen Play, the DLNA renderer of every model (com.xgimiru.player). */
    static final String PLAYER = "com.xgimiru.player";
    /** The renderer answers its description at once on the unit itself; a silent port reads as off after this. */
    private static final int PROBE_MS = 700;
    /** The receivers change state on their own (a phone connects): they are read again this often. */
    private static final long REREAD_MS = 3_000;

    /** What the sink of screen mirroring reported. */
    static final class Sink {
        boolean present, answered, enabled, ask, mirroring;
        String code, name, detail, quality;

        List<Object> all() { return Arrays.asList(present, answered, enabled, ask, mirroring, code, name, detail, quality); }
    }

    /** What Lumen Play's renderer showed. */
    static final class Player {
        boolean installed, enabled, network, answered;
        String name;

        List<Object> all() { return Arrays.asList(installed, enabled, network, answered, name); }
    }

    private final Context c;
    private final Handler main;
    private final Runnable told;
    private final HandlerThread thread = new HandlerThread("cast-state");
    private final Handler worker;
    private final Runnable read = this::read;
    private boolean open;
    /** This opening of the page already turned Wi-Fi on for screen mirroring. */
    private volatile boolean wifiAsked;

    /** The last answers. */
    Sink sink = new Sink();
    Player player = new Player();

    /** {@code told}: there are new answers. */
    OtherReceivers(Context c, Handler main, Runnable told) {
        this.c = c;
        this.main = main;
        this.told = told;
        thread.start();
        worker = new Handler(thread.getLooper());
    }

    void open() {
        open = true;
        wifiAsked = false;
        read();
    }

    void close() {
        open = false;
        main.removeCallbacks(read);
    }

    void end() { thread.quitSafely(); }

    CardState miracast() { return miracast(sink); }

    private static CardState miracast(Sink k) { return CastRules.miracast(k.present, k.answered, k.enabled, k.code, k.mirroring); }

    CardState dlna() { return CastRules.dlna(player.installed, player.enabled, player.network, player.answered); }

    private void read() {
        main.removeCallbacks(read);
        worker.post(() -> {
            Sink k = query("state", null);
            Player p = readPlayer();
            mirroringWifi(k);
            main.post(() -> {
                if (!open) return;
                sink = k;
                player = p;
                told.run();
                main.removeCallbacks(read);
                main.postDelayed(read, REREAD_MS);
            });
        });
    }

    void set(String method, boolean on) { set(method, on ? "1" : "0"); }

    void set(String method, String arg) {
        worker.post(() -> {
            Sink k = query(method, arg);
            main.post(() -> {
                sink = k;
                told.run();
            });
        });
    }

    /** Lumen Play (worker thread only): the app's state, the network and its renderer's answer on this unit. */
    private Player readPlayer() {
        Player p = new Player();
        try {
            ApplicationInfo ai = c.getPackageManager().getApplicationInfo(PLAYER, PackageManager.MATCH_DISABLED_COMPONENTS);
            p.installed = true;
            p.enabled = ai.enabled;
        } catch (PackageManager.NameNotFoundException e) {
            return p;
        }
        ConnectivityManager cm = c.getSystemService(ConnectivityManager.class);
        NetworkCapabilities nc = cm == null ? null : cm.getNetworkCapabilities(cm.getActiveNetwork());
        p.network = nc != null && (nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                || nc.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET));
        if (!p.enabled) return p;
        String answer = describe();
        p.answered = DlnaProbe.renderer(answer);
        p.name = DlnaProbe.name(answer);
        return p;
    }

    /** The renderer's device description from this unit (worker thread only); null when nothing answers. */
    private static String describe() {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress("127.0.0.1", DlnaProbe.PORT), PROBE_MS);
            s.setSoTimeout(PROBE_MS);
            s.getOutputStream().write(DlnaProbe.REQUEST.getBytes(StandardCharsets.US_ASCII));
            InputStream in = s.getInputStream();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[2048];
            for (int n; out.size() < 16384 && (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
            return out.toString(StandardCharsets.UTF_8.name());
        } catch (IOException e) {
            return null;
        }
    }

    /**
     * Screen mirroring needs the Wi-Fi radio (Wi-Fi Direct) even on a cable: the open page turns Wi-Fi on once per
     * opening while the receiver is switched on (CastRules.wifiForMirroring; worker thread only).
     */
    @SuppressWarnings("deprecation")   // setWifiEnabled: allowed for a system app with CHANGE_WIFI_STATE
    private void mirroringWifi(Sink k) {
        try {
            WifiManager wm = c.getSystemService(WifiManager.class);
            if (wm == null) return;
            CardState card = miracast(k);
            if (!CastRules.wifiForMirroring(card, wm.isWifiEnabled(), wifiAsked)) return;
            wifiAsked = true;
            boolean ok = wm.setWifiEnabled(true);
            Log.i(TAG, "screen mirroring needs Wi-Fi (" + card + "): turned on" + (ok ? "" : ", refused"));
        } catch (RuntimeException e) {
            Log.w(TAG, "screen mirroring Wi-Fi: " + e);
        }
    }

    /** A call to the sink's control provider (worker thread only); a sink that is not there reads as absent. */
    private Sink query(String method, String arg) {
        Sink k = new Sink();
        try {
            ProviderInfo pi = c.getPackageManager().resolveContentProvider(MIRACAST, 0);
            k.present = pi != null && MIRACAST.equals(pi.packageName) && pi.applicationInfo != null
                    && (pi.applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
            if (!k.present) return k;
            Bundle r = c.getContentResolver().call(MIRACAST_URI, method, arg, null);
            if (r == null) return k;
            k.answered = true;
            k.enabled = r.getBoolean("enabled");
            k.ask = r.getBoolean("ask");
            k.mirroring = r.getBoolean("mirroring");
            k.code = r.getString("code");
            k.name = r.getString("name");
            k.detail = r.getString("detail");
            k.quality = r.getString("quality");
        } catch (RuntimeException e) {
            Log.w(TAG, "screen mirroring " + method + ": " + e);
        }
        return k;
    }
}
