// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.moduleweb.android;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.util.Log;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import org.lumen.control.utils.LanAddress;
import org.lumen.moduleapi.ModuleLink;
import org.lumen.moduleapi.ModuleService;
import org.lumen.moduleapi.RowNote;
import org.lumen.moduleweb.WebAccess;
import org.lumen.netapi.HttpServer;
import org.lumen.netapi.Pairing;
import org.lumen.netapi.PairingLine;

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
    private PairingLine line;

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
        line = new PairingLine(LanAddress::own, (code, ip) -> text("lumen_web_note", code, ip + ":" + port()), new RowNote(link, row()));
        onEnd(this::end);
        serve();
        work(() -> {
            serve();
            if (sRunning == this) showCode();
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

    private void end() {
        HttpServer s;
        synchronized (this) {
            ended = true;
            sRunning = null;
            s = server;
            server = null;
        }
        if (s != null) s.stop();
        if ("off".equals(link.row(row()))) pairing.reset();      // the row off forgets every client, a Core that does not answer none
        line.end();
    }

    private void showCode() { line.code(pairing.pin()); }

    /** {address, code} of the module's page while it is served, else null (the module's screen shows them). */
    public static String[] page() {
        WebService s = sRunning;
        if (s == null) return null;
        String a = LanAddress.own();
        return new String[] {"http://" + (a.isEmpty() ? "-" : a) + ":" + s.port() + "/", s.pairing.pin()};
    }

    /** A file of assets/web, null when the module has none of that name. */
    private String file(String name) {
        String hit = cache.get(name);
        if (hit != null) return hit;
        try (InputStream in = getAssets().open("web/" + name)) {
            String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            cache.put(name, text);
            return text;
        } catch (IOException e) {
            return null;
        }
    }
}
