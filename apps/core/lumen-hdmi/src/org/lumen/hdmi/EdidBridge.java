// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.hdmi;

import android.os.SystemClock;
import android.os.SystemProperties;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;

/**
 * The projector app's side of the image's EDID bridge (lumen_edid.rc + lumen_edid.sh of the vendor layer, a root
 * oneshot): the vendor HAL reads every HDMI input's EDID from its own config partition (one file per EDID version and
 * input, <name>_<port>.bin) each time it writes that input's EDID index (stock analysis, live
 * log), and only root can put a RAM copy over such a file. The app (system uid) asks with sys.lumen.edid.req = "VERB-token" and reads sys.lumen.edid.done = "VERB-token
 * STATUS [was]":
 * <ul>
 *   <li>stock: the bridge copies the unit's stock files to /dev/lumen_edid/stock (once, never while a bind is up);
 *   <li>bind: the files the app wrote to /dev/lumen_edid/new go over the vendor files (each checked by the bridge: a
 *       stock name, the stock size, at most five bytes changed and none in the base block), read-only, from a tmpfs;
 *   <li>unbind: every bind away, the tmpfs gone ("was" when there was one).
 * </ul>
 * Nothing survives a reboot. Blocking: call it off the main thread (Core's provider thread or a worker).
 */
public final class EdidBridge {
    static final String PROP_REQ = "sys.lumen.edid.req", PROP_DONE = "sys.lumen.edid.done";
    static final String DIR = "/dev/lumen_edid", STOCK = DIR + "/stock", NEW = DIR + "/new";
    static final String OK = "ok", WAS = "was";
    static final long TIMEOUT_MS = 8_000L, POLL_MS = 40L;
    static final int MAX_BYTES = 512;
    static final String TAG = "LumenEdidBridge";
    private static int sSeq;

    private EdidBridge() {}

    /** Every stock EDID file of this unit's HDMI inputs (name -> bytes); empty when the bridge has none. */
    public static synchronized Map<String, byte[]> stock() throws Exception {
        Map<String, byte[]> out = new TreeMap<>();
        if (ask("stock") == null) return out;
        File[] fs = new File(STOCK).listFiles();
        if (fs == null) return out;
        for (File f : fs) {
            if (!f.isFile() || f.length() > MAX_BYTES) continue;
            out.put(f.getName(), Files.readAllBytes(f.toPath()));
        }
        return out;
    }

    /** Writes the copies to the bridge's inbox and has them bound over the vendor files; true when all are bound. */
    public static synchronized boolean bind(Map<String, byte[]> files) throws Exception {
        File dir = new File(NEW);
        File[] old = dir.listFiles();
        if (old != null) for (File f : old) f.delete();
        for (Map.Entry<String, byte[]> e : new LinkedHashMap<>(files).entrySet()) {
            File f = new File(dir, e.getKey());
            try (FileOutputStream o = new FileOutputStream(f)) {
                o.write(e.getValue());
                o.getFD().sync();
            }
        }
        return ask("bind") != null;
    }

    /** Every bind away; true when there was one (an earlier run left it). */
    public static synchronized boolean unbind() throws Exception {
        String r = ask("unbind");
        return r != null && r.endsWith(" " + WAS);
    }

    /** One request; the answer after the token ("ok ..."), null when refused, failed or no answer in time. */
    private static String ask(String verb) throws Exception {
        String token = verb + "-" + Long.toString(SystemClock.uptimeMillis(), 36) + (++sSeq);
        SystemProperties.set(PROP_REQ, token);
        long end = SystemClock.uptimeMillis() + TIMEOUT_MS;
        String done;
        while (!(done = SystemProperties.get(PROP_DONE, "")).startsWith(token + " ")) {
            if (SystemClock.uptimeMillis() >= end) {
                Log.w(TAG, verb + ": no answer");
                return null;
            }
            SystemClock.sleep(POLL_MS);
        }
        String status = done.substring(token.length() + 1).trim();
        Log.i(TAG, verb + ": " + status);
        return status.equals(OK) || status.startsWith(OK + " ") ? status : null;
    }
}
