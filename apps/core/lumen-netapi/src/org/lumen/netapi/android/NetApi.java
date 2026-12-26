// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.netapi.android;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.os.SystemClock;
import android.util.Log;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Collections;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import org.lumen.netapi.HttpServer;
import org.lumen.netapi.Pairing;
import org.lumen.control.Projector;
import org.lumen.netapi.Router;

/**
 * The network control API on Android in its own app (netapi of lumen-modules, updated by
 * the Store): the HTTP server on port 8070 and the mDNS service _lumen._tcp run while the app's menu
 * row "Network control (beta)" is on and the projector is awake (Lumen Core binds the app's service exactly then:
 * {@link #start} when bound, {@link #stop} when unbound). Turning the row off forgets every paired client; a sleep keeps
 * them. The server also hands out its own documentation (http://<projector>:8070/docs, the files of
 * assets/lumen_netapi/). The projector is reached through Lumen Core (org.lumen.netapi.CoreProjector). Never throws
 * into the app.
 */
public final class NetApi {
    private static final String TAG = "LumenNetApi";
    static final String PREFS = Projector.OLD_PREFS;
    static final String SERVICE_TYPE = "_lumen._tcp";
    static final String ASSETS = "lumen_netapi/";

    private static Context sApp;
    private static Pairing sPairing;
    private static HttpServer sServer;
    private static NsdManager.RegistrationListener sNsd;
    /** Hears the pairing code at the start and whenever it changes (the app's live line under its row). */
    private static volatile Consumer<String> sCode;

    private NetApi() {}

    /**
     * The row is on and the projector awake: the server and mDNS up, the projector reached through {@code projector};
     * {@code code} hears the pairing code now and after every change.
     */
    public static synchronized void start(Context c, Projector projector, Consumer<String> code) {
        try {
            sApp = c.getApplicationContext();
            sCode = code;
            up(projector);
            code.accept(pairing(sApp).pin());
        } catch (Throwable t) {
            Log.e(TAG, "start", t);
        }
    }

    /** The row went off ({@code forget}: every paired client goes, a new code) or the projector sleeps (kept). */
    public static synchronized void stop(Context c, boolean forget) {
        try {
            sApp = c.getApplicationContext();
            sCode = null;
            down();
            if (forget) pairing(sApp).reset();
        } catch (Throwable t) {
            Log.e(TAG, "stop", t);
        }
    }

    /** The projector's address on the home network (the first private IPv4 of an interface that is up), or "". */
    public static String address() {
        try {
            for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!n.isUp() || n.isLoopback()) continue;
                for (InetAddress a : Collections.list(n.getInetAddresses())) {
                    if (a instanceof Inet4Address && a.isSiteLocalAddress()) return a.getHostAddress();
                }
            }
        } catch (SocketException | RuntimeException e) {
            Log.w(TAG, "address: " + e);
        }
        return "";
    }

    /**
     * The pairing the projector app kept before the API was an app of its own (Lumen Core's hand-over, lumen-core
     * NetApiHandover): its code and paired clients as that app stored them; a null part stays as it is.
     */
    public static synchronized void adopt(Context c, String pin, String clients) {
        SharedPreferences.Editor e = prefs(c).edit();
        if (pin != null) e.putString(Projector.OLD_PIN, pin);
        if (clients != null) e.putString(Projector.OLD_CLIENTS, clients);
        e.commit();
        Log.i(TAG, "pairing taken over from the projector app");
    }

    private static void up(Projector p) {
        if (sServer != null) return;
        HttpServer s = new HttpServer(new Router(p, pairing(sApp), pages(sApp)), HttpServer.PORT, (what, t) -> Log.w(TAG, what, t));
        sServer = s;
        Thread t = new Thread(() -> {
            if (s.start()) advertise(p.info(), pairing(sApp).id());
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
        if (s != null) Log.i(TAG, "network control off");
    }

    /**
     * mDNS / DNS-SD: _lumen._tcp on the API port, TXT api, id (Pairing.id: random, never from the hardware), model and
     * name. Only while the server runs (the row on, the projector awake): nothing is advertised otherwise.
     */
    private static synchronized void advertise(Map<String, String> info, String id) {
        NsdManager nsd = sApp.getSystemService(NsdManager.class);
        if (nsd == null || sServer == null || sNsd != null) return;
        NsdServiceInfo si = new NsdServiceInfo();
        String device = info.get("device");
        si.setServiceName(device == null || device.isEmpty() ? "Lumen projector" : device);
        si.setServiceType(SERVICE_TYPE);
        si.setPort(HttpServer.PORT);
        si.setAttribute("api", Integer.toString(Router.API));
        si.setAttribute("id", id);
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

                @Override public void put(String key, String value) {
                    p.edit().putString(key, value).commit();
                    Consumer<String> code = sCode;
                    if (code != null && Projector.OLD_PIN.equals(key)) code.accept(value);   // a new code: the line too
                }
            }, new SecureRandom(), SystemClock::elapsedRealtime);
        }
        return sPairing;
    }

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
