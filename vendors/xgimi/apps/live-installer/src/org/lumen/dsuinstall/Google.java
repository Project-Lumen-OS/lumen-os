// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * "Google services: yes or no" of the install from a trial (request 2026-11-11).
 *
 * Lumen OS publishes ONE system image per projector, without Google (rules 2.17: no Google edition is built or
 * published). Google services are an add-on in their own logical partition lumen_gapps_addon_&lt;slot&gt;, made from the
 * user's own download of MindTheGapps (the official URL in the image's allow-list), checked at every start by the
 * image's lumen_gapps_addon.sh against /system/etc/lumen/gapps_allow.txt. So the choice never selects another system image:
 *
 *   - ADDON (ro.lumen.gms=0, the image has gapps_allow.txt + lumen_gapps_addon.sh and a zip= block): yes = the same verified
 *     trial image PLUS a fresh lumen_gapps_addon_t (erofs, {@link Erofs}) built from the downloaded zip, each file checked
 *     against the allow-list; no = the image alone. The default is what the trial runs with: yes when its own
 *     add-on is mounted (sys.lumen.gapps_addon=ok), else no.
 *   - BUILT_IN (ro.lumen.gms=1, a lab image with Google inside): only yes is possible (no other image is offered).
 *   - NONE (no add-on support in this image): only no.
 *
 * Updates: both choices follow the image's own no-Google channel (update-&lt;device&gt;-nogms.json). An update writes
 * only system (a partial payload), and every partition it does not list, lumen_gapps_addon included, goes along to the
 * updated slot, so the Google add-on stays after every update and nothing else must remember the choice. A
 * BUILT_IN image follows its own channel. {@link #channel} is that rule; the plan id carries the choice, so a
 * changed choice after the check is a stale plan (nothing written).
 *
 * Pure Java (host tests); the app reads the same allow-list to download the zip.
 */
public final class Google {
    /** set by the app before "check": on | off ("" = the default) */
    public static final String PROP = "sys.lumen.dsu.google";
    /** published by check for the app: the kind, the default and the choice the plan holds */
    public static final String KIND_PROP = "sys.lumen.dsu.google_kind", DEFAULT_PROP = "sys.lumen.dsu.google_default",
            PLAN_PROP = "sys.lumen.dsu.google_plan";
    public static final String ALLOW = "/system/etc/lumen/gapps_allow.txt";
    public static final String BOOT_SCRIPT = "/system/etc/lumen/lumen_gapps_addon.sh";
    public static final String PART = "lumen_gapps_addon";
    /** the app's own files folder: the app downloads the zip there, the root side only reads and checks it */
    public static final String APP_FILES = "/data/user/0/org.lumen.dsuinstall/files";
    /** the app's saved choice (one word, on | off) in its files folder */
    public static final String CHOICE_FILE = "google_choice";

    public static final class Entry {
        public final String sha256, path;
        public final long size;

        Entry(String sha256, long size, String path) { this.sha256 = sha256; this.size = size; this.path = path; }
    }

    /** One zip= block of the allow-list. */
    public static final class Zip {
        public String sha256, name, url, gmsversion;
        public long size, part;
        public final List<Entry> files = new ArrayList<>();
    }

    public static final class Offer {
        public GoogleKind kind = GoogleKind.NONE;
        public boolean defaultOn;
        public Zip zip;
        public String why = "";

        public boolean canChoose() { return kind == GoogleKind.ADDON; }
    }

    public static final class Decision {
        public final boolean on;
        /** non-null: this choice cannot be installed (check fails, nothing written) */
        public final String refusal;

        Decision(boolean on, String refusal) { this.on = on; this.refusal = refusal; }

        public String word() { return on ? "on" : "off"; }
    }

    private Google() {}

    static boolean sha(String s) { return s != null && s.matches("[0-9a-f]{64}"); }

    /** The zip= blocks of gapps_allow.txt (the format is in AddOnList.kt of the project release, and lumen_gapps_addon.sh reads it). */
    public static List<Zip> parseAllow(String text) throws IOException {
        List<Zip> out = new ArrayList<>();
        Zip cur = null;
        for (String raw : text.split("\n")) {
            String l = raw.trim();
            if (l.isEmpty() || l.startsWith("#")) continue;
            String[] f = l.split("\\s+");
            if (f[0].startsWith("zip=")) {
                cur = new Zip();
                cur.sha256 = f[0].substring(4);
                if (!sha(cur.sha256) || f.length < 2) throw new IOException("bad zip= line in the Google allow-list");
                cur.name = f[1];
                for (int i = 2; i < f.length; i++) {
                    String kv = f[i];
                    int k = kv.indexOf('=');
                    if (k < 0) continue;
                    String key = kv.substring(0, k), v = kv.substring(k + 1);
                    try {
                        if (key.equals("size")) cur.size = Long.parseLong(v);
                        else if (key.equals("part")) cur.part = Long.parseLong(v);
                    } catch (NumberFormatException e) {
                        throw new IOException("bad " + key + "= in the Google allow-list");
                    }
                    if (key.equals("url")) cur.url = v;
                    if (key.equals("gmsversion")) cur.gmsversion = v;
                }
                if (!cur.name.matches("[A-Za-z0-9._-]+\\.zip")) throw new IOException("bad zip name in the Google allow-list");
                out.add(cur);
                continue;
            }
            if (cur == null) throw new IOException("a file line before any zip= line in the Google allow-list");
            if (f.length != 3 || !sha(f[0])) throw new IOException("bad file line in the Google allow-list: " + l);
            long sz;
            try { sz = Long.parseLong(f[1]); } catch (NumberFormatException e) { throw new IOException("bad size in the Google allow-list: " + l); }
            String p = f[2];
            if (!Erofs.safePath(p) || !(p.startsWith("product/") || p.startsWith("system_ext/priv-app/")
                    || p.startsWith("system_ext/etc/permissions/") || p.startsWith("system/app/") || p.startsWith("system/etc/permissions/")))
                throw new IOException("path outside the add-on trees in the Google allow-list: " + p);
            cur.files.add(new Entry(f[0], sz, p));
        }
        return out;
    }

    /**
     * What this trial can install. gms = ro.lumen.gms, gapps = sys.lumen.gapps_addon (the trial's own add-on state), allow =
     * the image's gapps_allow.txt (null: none), script = the image has lumen_gapps_addon.sh.
     */
    public static Offer offer(String gms, String gapps, String allow, boolean script) {
        Offer o = new Offer();
        if ("1".equals(gms)) {
            o.kind = GoogleKind.BUILT_IN;
            o.defaultOn = true;
            o.why = "this Lumen OS image has Google services inside";
            return o;
        }
        if (!"0".equals(gms)) { o.why = "the image does not say whether it has Google services (ro.lumen.gms=" + gms + ")"; return o; }
        if (allow == null || !script) { o.why = "this Lumen OS image cannot add Google services"; return o; }
        List<Zip> zs;
        try {
            zs = parseAllow(allow);
        } catch (IOException e) {
            o.why = e.getMessage();
            return o;
        }
        for (Zip z : zs) {
            if (z.url == null || !z.url.startsWith("https://") || z.size <= 0 || z.files.isEmpty()) continue;
            o.zip = z;
            break;
        }
        if (o.zip == null) { o.why = "the image's Google allow-list names no package to download"; return o; }
        o.kind = GoogleKind.ADDON;
        o.defaultOn = "ok".equals(gapps);
        return o;
    }

    public static Offer offer(Device d) {
        String allow = null;
        try {
            if (d.exists(ALLOW)) allow = new String(d.readFile(ALLOW), StandardCharsets.UTF_8);
        } catch (IOException e) {
            allow = null;
        }
        return offer(d.prop("ro.lumen.gms"), d.prop("sys.lumen.gapps_addon"), allow, d.exists(BOOT_SCRIPT));
    }

    /** requested = "on" | "off" | "" (default). Never silently turns a "yes" into a "no" or back. */
    public static Decision decide(Offer o, String requested) {
        String r = requested == null ? "" : requested.trim().toLowerCase(Locale.ROOT);
        boolean on;
        if (r.isEmpty()) on = o.defaultOn;
        else if (r.equals("on")) on = true;
        else if (r.equals("off")) on = false;
        else return new Decision(false, "unknown Google services choice '" + requested + "'");
        if (on && o.kind == GoogleKind.NONE) return new Decision(true, "Google services were chosen, but " + o.why);
        if (!on && o.kind == GoogleKind.BUILT_IN) return new Decision(false, "Google services cannot be left out: " + o.why);
        return new Decision(on, null);
    }

    /**
     * The update channel (manifest URL) the installed system follows for this choice, or null when there is none:
     * ADDON (both choices) and NONE follow the image's own no-Google channel; the add-on goes along with every
     * update (partial payloads keep lumen_gapps_addon). BUILT_IN follows its own channel, with Google only.
     */
    public static String channel(String imageManifestUrl, Offer o, boolean on) {
        String u = imageManifestUrl == null ? "" : imageManifestUrl.trim();
        if (!u.startsWith("https://")) return null;
        if (o.kind == GoogleKind.BUILT_IN) return on ? u : null;
        if (on && o.kind != GoogleKind.ADDON) return null;
        String f = u.substring(u.lastIndexOf('/') + 1);
        int q = f.indexOf('?');
        if (q >= 0) f = f.substring(0, q);
        // the add-on lives next to a no-Google system only (lumen_gapps_addon.sh acts only with ro.lumen.gms=0)
        return f.startsWith("update-") && (f.endsWith("-nogms.json") || f.endsWith("-test.json")) ? u : null;
    }

    /** Where the app keeps the downloaded zip (the root side reads it there). */
    public static String zipPath(Zip z) { return APP_FILES + "/google/" + z.name; }

    /** null = the file is exactly the allow-listed zip; else why not (missing, size, sha256). */
    public static String checkZip(File f, Zip z) {
        if (f == null || !f.isFile()) return "the Google services package is not downloaded yet";
        if (f.length() != z.size) return "the Google services package has " + f.length() + " bytes, expected " + z.size + " (download it again)";
        try (InputStream in = new FileInputStream(f)) {
            MessageDigest md = Bin.sha256();
            byte[] buf = new byte[1 << 16];
            for (int k; (k = in.read(buf)) > 0; ) md.update(buf, 0, k);
            String h = Bin.hex(md.digest());
            if (!h.equals(z.sha256)) return "the Google services package is not the allow-listed one (sha256 " + h.substring(0, 16) + "...)";
        } catch (IOException e) {
            return "cannot read the Google services package: " + e.getMessage();
        }
        return null;
    }

    /** The MANIFEST of the partition, whose lines lumen_gapps_addon.sh compares. */
    public static byte[] manifest(Zip z) {
        StringBuilder b = new StringBuilder();
        b.append("# Lumen OS: Google services add-on (install from a trial). lumen_gapps_addon.sh checks it at every start\n");
        b.append("# against /system/etc/lumen/gapps_allow.txt: do not edit.\n");
        b.append("zip=").append(z.sha256).append(' ').append(z.name).append('\n');
        for (Entry e : z.files) b.append(e.sha256).append(' ').append(e.size).append(' ').append(e.path).append('\n');
        return b.toString().getBytes(StandardCharsets.UTF_8);
    }

    /** The erofs items of the add-on: MANIFEST + every allow-listed file (zip member "system/" + path). */
    public static List<Erofs.Item> items(Zip z) {
        List<Erofs.Item> it = new ArrayList<>();
        it.add(Erofs.Item.fixed("MANIFEST", manifest(z)));
        for (Entry e : z.files) it.add(Erofs.Item.fromZip(e.path, e.size, e.sha256, "system/" + e.path));
        return Collections.unmodifiableList(it);
    }

    // ------------------------------------------------------------------------------------------- the app's choice
    /** The saved choice in the app's files folder: Boolean.TRUE / FALSE, null = never chosen (use the default). */
    public static Boolean load(File dir) {
        try {
            String s = new String(Files.readAllBytes(new File(dir, CHOICE_FILE).toPath()), StandardCharsets.US_ASCII).trim();
            if (s.equals("on")) return Boolean.TRUE;
            if (s.equals("off")) return Boolean.FALSE;
        } catch (IOException e) {
            // never chosen, or not readable: the default
        }
        return null;
    }

    public static void save(File dir, boolean on) throws IOException {
        File t = new File(dir, CHOICE_FILE + ".tmp"), f = new File(dir, CHOICE_FILE);
        Files.write(t.toPath(), ((on ? "on" : "off") + "\n").getBytes(StandardCharsets.US_ASCII));
        if (!t.renameTo(f)) throw new IOException("cannot save the choice");
    }

    /** What the screen shows: the saved choice when this trial allows it, else the default of the offer. */
    public static boolean shown(Offer o, Boolean saved) {
        if (o.kind == GoogleKind.BUILT_IN) return true;
        if (o.kind == GoogleKind.NONE) return false;
        return saved != null ? saved : o.defaultOn;
    }
}
