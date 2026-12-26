// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.moduleweb.android;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import org.lumen.control.utils.LanAddress;
import org.lumen.moduleapi.ModuleLink;
import org.lumen.moduleapi.ModuleService;
import org.lumen.moduleweb.WebAccess;
import org.lumen.netapi.HttpServer;
import org.lumen.netapi.Pairing;

/**
 * A Store module's web page on the LAN while its Web access row is on (the row's {@code run}: Lumen Core binds this
 * service while the row is on and the projector is awake). Serves the module's assets/web and its /api/ through
 * WebAccess on {@link #port}, keeps the line under the row at the pairing code and the address, and forgets every paired
 * client when the row is turned off (a sleep keeps them, as the network API does). Nothing listens while the row is off.
 */
public abstract class WebService extends ModuleService {
    /** The page's files are small and never change while the module runs: read once. */
    private final Map<String, String> cache = Collections.synchronizedMap(new HashMap<>());
    private static volatile WebService sRunning;
    /** So often it looks whether the port is free now and the address still the same: after a wake the network comes later than this service. */
    private static final long LOOK_MS = 3_000;
    /** Both under the monitor of this object. */
    private HttpServer server;
    private boolean ended;
    private Pairing pairing;
    /** The address that stands under the row. */
    private volatile String told = "";

    /** The module's port (the one its web tool always had). */
    protected abstract int port();

    /** The id of the module's Web access row (its rows.tsv {@code run} row). */
    protected abstract String row();

    /** The module's /api/ paths, through Lumen Core. */
    protected abstract WebAccess.Api api(ModuleLink link);

    @Override protected void begin() {
        SharedPreferences p = getSharedPreferences("lumen_web", Context.MODE_PRIVATE);
        pairing = new Pairing(new Pairing.Store() {
            @Override public String get(String key) { return p.getString(key, null); }

            @Override public void put(String key, String value) { p.edit().putString(key, value).apply(); }
        }, new SecureRandom(), SystemClock::elapsedRealtime);
        serve();
        work(() -> {
            serve();
            if (sRunning == this && !address().equals(told)) showCode();
            return LOOK_MS;
        });
    }

    private synchronized void serve() {
        if (ended || server != null) return;
        HttpServer s = new HttpServer(new WebAccess(pairing, this::file, api(link), this::showCode), port(), (what, t) -> Log.w(tag(), what + ": " + t));
        if (!s.start()) {
            Log.w(tag(), "port " + port() + " is taken: no web page yet");
            return;
        }
        server = s;
        sRunning = this;
        showCode();
    }

    @Override protected void end() {
        HttpServer s;
        synchronized (this) {
            ended = true;
            sRunning = null;
            s = server;
            server = null;
        }
        if (s != null) s.stop();
        if (pairing != null && "off".equals(link.row(row()))) pairing.reset();      // the row off forgets every client, a Core that does not answer none
        link.note(row(), null);
    }

    private void showCode() {
        String address = told = address();
        link.note(row(), text("lumen_web_note", pairing.pin(), address + ":" + port()));
    }

    /** {address, code} of the module's page while it is served, else null (the module's screen shows them). */
    public static String[] page() {
        WebService s = sRunning;
        if (s == null || s.pairing == null) return null;
        String a = address();
        return new String[] {"http://" + (a.isEmpty() ? "-" : a) + ":" + s.port() + "/", s.pairing.pin()};
    }

    /** The projector's LAN IPv4 address, "" without one. */
    public static String address() {
        try {
            for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!n.isUp() || n.isLoopback()) continue;
                for (InetAddress a : Collections.list(n.getInetAddresses())) {
                    if (a instanceof Inet4Address && LanAddress.isLan(a) && !a.isLoopbackAddress()) return a.getHostAddress();
                }
            }
        } catch (Exception e) {
            // no network
        }
        return "";
    }

    /** A file of assets/web, null when the module has none of that name. */
    private String file(String name) {
        String hit = cache.get(name);
        if (hit != null) return hit;
        try (InputStream in = getAssets().open("web/" + name)) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
            String text = new String(b.toByteArray(), StandardCharsets.UTF_8);
            cache.put(name, text);
            return text;
        } catch (IOException e) {
            return null;
        }
    }
}
