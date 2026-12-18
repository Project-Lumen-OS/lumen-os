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
import java.util.LinkedHashMap;
import java.util.Map;

import org.lumen.control.utils.LanAddress;
import org.lumen.moduleapi.CoreProtocol;
import org.lumen.moduleapi.CorePort;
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
    private HttpServer server;
    private Pairing pairing;

    /** The module's port (the one its web tool always had). */
    protected abstract int port();

    /** The id of the module's Web access row (its rows.tsv {@code run} row). */
    protected abstract String row();

    /** The module's /api/ paths, through Lumen Core. */
    protected abstract WebAccess.Api api(ModuleLink link);

    /** The line under the row while the page is served: the code and the address (lumen_web_note). */
    private String note(String code, String address) {
        int id = getResources().getIdentifier("lumen_web_note", "string", getPackageName());
        return id == 0 ? code + ", " + address : getString(id, code, address);
    }

    @Override protected void begin() {
        SharedPreferences p = getSharedPreferences("lumen_web", Context.MODE_PRIVATE);
        pairing = new Pairing(new Pairing.Store() {
            @Override public String get(String key) { return p.getString(key, null); }

            @Override public void put(String key, String value) { p.edit().putString(key, value).apply(); }
        }, new SecureRandom(), SystemClock::elapsedRealtime);
        server = new HttpServer(new WebAccess(pairing, this::file, api(link), this::showCode), port(),
                (what, t) -> Log.w(tag(), what + ": " + t));
        if (!server.start()) {
            Log.w(tag(), "port " + port() + " is taken: no web page");
            server = null;
            return;
        }
        sRunning = this;
        showCode();
    }

    @Override protected void end() {
        sRunning = null;
        HttpServer s = server;
        server = null;
        if (s != null) s.stop();
        if (pairing != null && !rowOn(link, row())) pairing.reset();      // the row off forgets every client
        note(link, row(), null);
    }

    private void showCode() {
        note(link, row(), note(pairing.pin(), address() + ":" + port()));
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

    /** The row is on (a Core that does not answer counts as on: forget nothing on a doubt). */
    static boolean rowOn(CorePort core, String row) {
        Map<String, Object> a = new LinkedHashMap<>();
        a.put(CoreProtocol.KEY_ID, row);
        Map<String, Object> r = core.call(CoreProtocol.CAP_ROWS + CoreProtocol.CAPABILITY_SEPARATOR + "value", a);
        return !CorePort.ok(r) || !"off".equals(r.get(CoreProtocol.KEY_VALUE));
    }

    /** The live line under the row (CoreProtocol.noteKey); null gives the row's own summary back. */
    static void note(CorePort core, String row, String text) {
        Map<String, Object> a = new LinkedHashMap<>();
        a.put(CoreProtocol.KEY_KEY, CoreProtocol.noteKey(row));
        if (text == null) {
            core.call(CoreProtocol.CAP_SETTINGS + CoreProtocol.CAPABILITY_SEPARATOR + "remove", a);
            return;
        }
        a.put(CoreProtocol.KEY_VALUE, text);
        core.call(CoreProtocol.CAP_SETTINGS + CoreProtocol.CAPABILITY_SEPARATOR + "put", a);
    }
}
