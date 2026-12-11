// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.netapi.android;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.util.Log;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import org.lumen.netapi.HttpServer;
import org.lumen.netapi.Pairing;
import org.lumen.netapi.Projector;
import org.lumen.netapi.Router;

/**
 * The network control API on Android: off until the user turns on the menu row
 * "Network control (beta)"; then the HTTP server on port 8070 and the mDNS service _lumen._tcp. Turning it off stops
 * both and forgets every paired client. The server also hands out its own documentation (http://<projector>:8070/docs,
 * the files of assets/lumen_netapi/). Started once from the projector app's process, next to the phone remote.
 * Main thread for {@link #start} and {@link #set}; never throws into the app.
 */
public final class NetApi {
    private static final String TAG = "LumenNetApi";
    static final String PREFS = "lumen_netapi", KEY_ON = "on";
    static final String SERVICE_TYPE = "_lumen._tcp";
    static final String ASSETS = "lumen_netapi/";

    private static Context sApp;
    private static Supplier<Projector> sProjector;
    private static Pairing sPairing;
    private static HttpServer sServer;
    private static NsdManager.RegistrationListener sNsd;

    private NetApi() {}

    /** App start: how to reach the projector (built only when the API runs); starts it when the switch is on. */
    public static synchronized void start(Context c, Supplier<Projector> projector) {
        try {
            sApp = c.getApplicationContext();
            sProjector = projector;
            if (on(sApp)) up();
        } catch (Throwable t) {
            Log.e(TAG, "start", t);
        }
    }

    /** The switch of the menu row. */
    public static boolean on(Context c) {
        return prefs(c).getBoolean(KEY_ON, false);
    }

    /** The menu row: turns the API on or off; false when it could not start (no projector app start yet). */
    public static synchronized boolean set(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_ON, on).commit();
        try {
            if (on) {
                if (sProjector == null) return false;
                up();
            } else {
                down();
                pairing(c).reset();
            }
            return true;
        } catch (Throwable t) {
            Log.e(TAG, "set " + on, t);
            return false;
        }
    }

    /** The pairing code the menu row shows while the API is on. */
    public static synchronized String code(Context c) {
        return pairing(c).pin();
    }

    /** Paired clients now. */
    public static synchronized int clients(Context c) {
        return pairing(c).count();
    }

    private static void up() {
        if (sServer != null) return;
        Projector p = sProjector.get();
        HttpServer s = new HttpServer(new Router(p, pairing(sApp), pages(sApp)), HttpServer.PORT, (what, t) -> Log.w(TAG, what, t));
        sServer = s;
        Map<String, String> info = p.info();
        Thread t = new Thread(() -> {
            if (s.start()) advertise(info);
        }, "netapi-start");
        t.setDaemon(true);
        t.start();
        Log.i(TAG, "network control on, port " + HttpServer.PORT);
    }

    private static void down() {
        HttpServer s = sServer;
        sServer = null;
        if (s != null) s.stop();
        NsdManager.RegistrationListener l = sNsd;
        sNsd = null;
        NsdManager nsd = sApp == null ? null : sApp.getSystemService(NsdManager.class);
        if (l != null && nsd != null) {
            try {
                nsd.unregisterService(l);
            } catch (IllegalArgumentException e) {
                Log.w(TAG, "mdns off: " + e);
            }
        }
        Log.i(TAG, "network control off");
    }

    /** mDNS / DNS-SD: _lumen._tcp on the API port, TXT api, model and name. */
    private static synchronized void advertise(Map<String, String> info) {
        NsdManager nsd = sApp.getSystemService(NsdManager.class);
        if (nsd == null || sServer == null || sNsd != null) return;
        NsdServiceInfo si = new NsdServiceInfo();
        String device = info.get("device");
        si.setServiceName(device == null || device.isEmpty() ? "Lumen projector" : device);
        si.setServiceType(SERVICE_TYPE);
        si.setPort(HttpServer.PORT);
        si.setAttribute("api", Integer.toString(Router.API));
        si.setAttribute("model", info.get("model"));
        si.setAttribute("name", info.get("name"));
        NsdManager.RegistrationListener l = new NsdManager.RegistrationListener() {
            @Override public void onRegistrationFailed(NsdServiceInfo s, int code) { Log.w(TAG, "mdns failed " + code); }

            @Override public void onUnregistrationFailed(NsdServiceInfo s, int code) { Log.w(TAG, "mdns off failed " + code); }

            @Override public void onServiceRegistered(NsdServiceInfo s) { Log.i(TAG, "mdns " + s.getServiceName()); }

            @Override public void onServiceUnregistered(NsdServiceInfo s) { }
        };
        sNsd = l;
        nsd.registerService(si, NsdManager.PROTOCOL_DNS_SD, l);
    }

    /** The documentation files of the app's assets, read once each; null for a file the app does not have. */
    private static Router.Pages pages(Context c) {
        Map<String, String> read = new ConcurrentHashMap<>();
        return name -> read.computeIfAbsent(name, n -> asset(c, ASSETS + n));
    }

    private static String asset(Context c, String path) {
        try (InputStream in = c.getAssets().open(path)) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            for (int n; (n = in.read(buf)) > 0; ) b.write(buf, 0, n);
            return new String(b.toByteArray(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            Log.w(TAG, "asset " + path + ": " + e);
            return null;
        }
    }

    private static Pairing pairing(Context c) {
        if (sPairing == null) {
            SharedPreferences p = prefs(c);
            sPairing = new Pairing(new Pairing.Store() {
                @Override public String get(String key) { return p.getString(key, null); }

                @Override public void put(String key, String value) { p.edit().putString(key, value).commit(); }
            }, new SecureRandom(), System::currentTimeMillis);
        }
        return sPairing;
    }

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
