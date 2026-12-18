// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.hdmi;

import android.os.Looper;
import android.os.SystemClock;
import android.os.SystemProperties;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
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
 * Nothing survives a reboot. Blocking (one request at a time, up to {@link #TIMEOUT_MS}): call it off the main thread
 * and never while holding a lock the main thread or a HAL thread takes (Lumen Core's HdmiAudioCap asks outside its
 * monitor); on the main thread every request is refused at once. An image without the bridge (no lumen_edid.rc) is
 * not asked at all, and a bridge init did not start (init.svc.lumen_edid empty, the bridge's log silent) is given up
 * after {@link #START_MS}. The bridge's own log (/dev/lumen_edid/log.txt) goes into the problem report.
 */
public final class EdidBridge {
    static final String PROP_REQ = "sys.lumen.edid.req", PROP_DONE = "sys.lumen.edid.done";
    /** init's state of the bridge service: running or stopped once it ran in this boot; empty = never started. */
    static final String PROP_SVC = "init.svc.lumen_edid";
    static final String RC = "/system/etc/init/lumen_edid.rc";
    static final String DIR = "/dev/lumen_edid", STOCK = DIR + "/stock", NEW = DIR + "/new", LOG = DIR + "/log.txt";
    static final String OK = "ok", WAS = "was";
    /** The longest answer: the checks and binds of 32 copies. */
    static final long TIMEOUT_MS = 8_000L;
    /** By then init has started the bridge (its state is set) or the bridge's log names the request. */
    static final long START_MS = 1_000L;
    static final long POLL_MS = 40L;
    static final int MAX_BYTES = 512, MAX_LOG_BYTES = 64 * 1024;
    static final String TAG = "LumenEdidBridge";
    /** The file system root: "" on the unit, a temp folder in the host test. */
    static String sRoot = "";
    private static int sSeq;
    private static boolean sToldAbsent;

    private EdidBridge() {}

    /** Every stock EDID file of this unit's HDMI inputs (name -> bytes); empty when the bridge has none. */
    public static synchronized Map<String, byte[]> stock() throws Exception {
        Map<String, byte[]> out = new TreeMap<>();
        if (ask("stock") == null) return out;
        File[] fs = file(STOCK).listFiles();
        if (fs == null) return out;
        for (File f : fs) {
            if (!f.isFile() || f.length() > MAX_BYTES) continue;
            out.put(f.getName(), Files.readAllBytes(f.toPath()));
        }
        return out;
    }

    /** Writes the copies to the bridge's inbox and has them bound over the vendor files; true when all are bound. */
    public static synchronized boolean bind(Map<String, byte[]> files) throws Exception {
        if (!usable("bind")) return false;
        File dir = file(NEW);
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

    /** The image has the bridge (its init file). */
    public static boolean present() {
        return file(RC).isFile();
    }

    // ---- the Dolby Vision target files (the bridge's dv* verbs, Lumen Core dv_black): ONE RAM layer over the vendor's
    // DV user files, made by the first dvOpen and never taken away before a restart (lumen_edid.sh says why)

    static final String DV = DIR + "/dv", DV_STOCK = DV + "/stock", DV_TOP = DV + "/top", DV_NEW = DV + "/new";
    static final int DV_MAX_BYTES = 8192;

    /** The unit's Dolby Vision user files as the vendor partition holds them (name to bytes); empty when none. */
    public static synchronized Map<String, byte[]> dvStock() throws Exception {
        return ask("dvstock") == null ? new TreeMap<>() : read(DV_STOCK);
    }

    /** The layer up and writable (made the first time); the number of files under it, -1 when refused or failed. */
    public static synchronized int dvOpen() {
        return count(ask("dvopen"));
    }

    /** What every layered file holds now (name to bytes); empty when there is no layer. */
    public static synchronized Map<String, byte[]> dvTop() throws Exception {
        return ask("dvsnap") == null ? new TreeMap<>() : read(DV_TOP);
    }

    /** These bytes into the layer, then the layer read-only; true when the bridge took every file. */
    public static synchronized boolean dvSeal(Map<String, byte[]> files) throws Exception {
        if (!usable("dvseal")) return false;
        File dir = file(DV_NEW);
        File[] old = dir.listFiles();
        if (old != null) for (File f : old) f.delete();
        for (Map.Entry<String, byte[]> e : new LinkedHashMap<>(files).entrySet()) {
            try (FileOutputStream o = new FileOutputStream(new File(dir, e.getKey()))) {
                o.write(e.getValue());
                o.getFD().sync();
            }
        }
        return ask("dvseal") != null;
    }

    /** The layer now: "N ro|rw" files under it ("0": none); null when the bridge has no dv verbs or did not answer. */
    public static synchronized String dvState() {
        String r = ask("dvstate");
        return r == null ? null : r.substring(OK.length()).trim();
    }

    private static Map<String, byte[]> read(String path) throws Exception {
        Map<String, byte[]> out = new TreeMap<>();
        File[] fs = file(path).listFiles();
        if (fs == null) return out;
        for (File f : fs) {
            if (!f.isFile() || f.length() > DV_MAX_BYTES) continue;
            out.put(f.getName(), Files.readAllBytes(f.toPath()));
        }
        return out;
    }

    /** "ok 3" -> 3; -1 for no answer, a refusal or a failure. */
    private static int count(String status) {
        if (status == null) return -1;
        String[] w = status.split(" ");
        try {
            return w.length > 1 ? Integer.parseInt(w[1]) : 0;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** One request; the answer after the token ("ok ..."), null when refused, failed, not asked or no answer in time. */
    static String ask(String verb) {
        if (!usable(verb)) return null;
        String token = verb + "-" + Long.toString(SystemClock.uptimeMillis(), 36) + (++sSeq);
        SystemProperties.set(PROP_REQ, token);
        long start = SystemClock.uptimeMillis();
        boolean started = false;
        String done;
        while (!(done = SystemProperties.get(PROP_DONE, "")).startsWith(token + " ")) {
            long waited = SystemClock.uptimeMillis() - start;
            if (!started && waited >= START_MS) {
                started = started(token);
                if (!started) {
                    Log.w(TAG, verb + ": the bridge did not start (" + PROP_SVC + " empty, no line in its log)");
                    return null;
                }
            }
            if (waited >= TIMEOUT_MS) {
                Log.w(TAG, verb + ": no answer (" + PROP_SVC + " " + SystemProperties.get(PROP_SVC, "") + ")");
                return null;
            }
            SystemClock.sleep(POLL_MS);
        }
        String status = done.substring(token.length() + 1).trim();
        Log.i(TAG, verb + ": " + status);
        return status.equals(OK) || status.startsWith(OK + " ") ? status : null;
    }

    /** False (and a log line) on the main thread and in an image without the bridge: nothing is asked. */
    private static boolean usable(String verb) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            Log.e(TAG, verb + ": refused on the main thread (the bridge takes seconds)");
            return false;
        }
        if (present()) return true;
        if (!sToldAbsent) {
            sToldAbsent = true;
            Log.i(TAG, "no EDID bridge in this image (" + RC + ")");
        }
        return false;
    }

    /** init started the bridge in this boot, or the bridge's own log names this request (its first line). */
    private static boolean started(String token) {
        if (!SystemProperties.get(PROP_SVC, "").isEmpty()) return true;
        File log = file(LOG);
        if (!log.isFile() || log.length() > MAX_LOG_BYTES) return false;
        try {
            return new String(Files.readAllBytes(log.toPath()), StandardCharsets.UTF_8).contains(" " + token + ": ");
        } catch (Exception e) {
            return false;
        }
    }

    private static File file(String path) {
        return new File(sRoot + path);
    }
}
