// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import org.lumen.areas.Bin;
import org.lumen.areas.Board;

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
 *   - LATER (ro.lumen.gapps.place=data beside the same list, a projector with one half): no question here, for the installation empties the
 *     data. The installed system adds and removes them itself: {@link GoogleActivity}, {@link GoogleFile}.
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
    /** where the add-on of this image lies: {@link #IN_DATA}, or "" for the partition */
    public static final String PLACE_PROP = "ro.lumen.gapps.place", IN_DATA = "data";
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
        public String sha256, name, url;
        public long size;
        public final List<Entry> files = new ArrayList<>();
        /** what stays free on the data beside the files, for the check of an installation or for the rest of an installed system */
        long left = 128L << 20;

        /** what has to be free on the data once the package is there. The download asks for it before its first byte, and whoever takes the files out asks again */
        long room() {
            long n = left;
            for (Entry f : files) n += f.size;
            return n;
        }
    }

    public static final class Offer {
        public final GoogleKind kind;
        public final boolean defaultOn;
        /** the package to download, only of an add-on */
        public final Zip zip;
        /** why there is no choice, "" when there is one */
        public final String why;

        Offer(GoogleKind kind, boolean defaultOn, Zip zip, String why) { this.kind = kind; this.defaultOn = defaultOn; this.zip = zip; this.why = why; }

        static Offer none(String why) { return new Offer(GoogleKind.NONE, false, null, why); }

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
        for (String l : Blobs.lines(text)) {
            String[] f = l.split("\\s+");
            if (f[0].startsWith("zip=")) out.add(zip(f));
            else if (out.isEmpty()) throw new IOException("a file line before any zip= line in the Google allow-list");
            else out.get(out.size() - 1).files.add(entry(f, l));
        }
        return out;
    }

    private static Zip zip(String[] f) throws IOException {
        Zip z = new Zip();
        z.sha256 = f[0].substring("zip=".length());
        if (!sha(z.sha256) || f.length < 2) throw new IOException("bad zip= line in the Google allow-list");
        z.name = f[1];
        for (String option : Arrays.asList(f).subList(2, f.length)) {
            if (option.startsWith("size=")) z.size = number(option.substring(5), "bad size= in the Google allow-list");
            else if (option.startsWith("url=")) z.url = option.substring(4);
        }
        if (!z.name.matches("[A-Za-z0-9._-]+\\.zip")) throw new IOException("bad zip name in the Google allow-list");
        return z;
    }

    private static Entry entry(String[] f, String l) throws IOException {
        if (f.length != 3 || !sha(f[0])) throw new IOException("bad file line in the Google allow-list: " + l);
        long size = number(f[1], "bad size in the Google allow-list: " + l);
        if (!Erofs.safePath(f[2]) || TREES.stream().noneMatch(f[2]::startsWith)) throw new IOException("path outside the add-on trees in the Google allow-list: " + f[2]);
        return new Entry(f[0], size, f[2]);
    }

    private static final List<String> TREES = List.of("product/", "system_ext/priv-app/", "system_ext/etc/permissions/", "system/app/", "system/etc/permissions/");

    private static long number(String s, String otherwise) throws IOException {
        try {
            return Long.parseLong(s);
        } catch (NumberFormatException e) {
            throw new IOException(otherwise);
        }
    }

    /**
     * What this trial can install. gms = ro.lumen.gms, gapps = sys.lumen.gapps_addon (the trial's own add-on state), allow =
     * the image's gapps_allow.txt (null: none), script = the image has lumen_gapps_addon.sh, place = {@link #PLACE_PROP}.
     */
    public static Offer offer(String gms, String gapps, String allow, boolean script, String place) {
        if ("1".equals(gms)) return new Offer(GoogleKind.BUILT_IN, true, null, "this Lumen OS image has Google services inside");
        if (!"0".equals(gms)) return Offer.none("the image does not say whether it has Google services (ro.lumen.gms=" + gms + ")");
        if (allow == null || !script) return Offer.none("this Lumen OS image cannot add Google services");
        try {
            boolean later = IN_DATA.equals(place);
            for (Zip z : parseAllow(allow)) {
                if (z.url == null || !z.url.startsWith("https://") || z.size <= 0 || z.files.isEmpty()) continue;
                if (later) z.left = GoogleFile.MARGIN;
                return new Offer(later ? GoogleKind.LATER : GoogleKind.ADDON, !later && "ok".equals(gapps), z, "");
            }
        } catch (IOException e) {
            return Offer.none(e.getMessage());
        }
        return Offer.none("the image's Google allow-list names no package to download");
    }

    public static Offer offer(Board d) {
        String allow = null;
        try {
            if (d.exists(ALLOW)) allow = new String(d.readFile(ALLOW), StandardCharsets.UTF_8);
        } catch (IOException e) {
            allow = null;
        }
        return offer(d.prop("ro.lumen.gms"), d.prop("sys.lumen.gapps_addon"), allow, d.exists(BOOT_SCRIPT), d.prop(PLACE_PROP));
    }

    /** requested = "on" | "off" | "" (default). Never silently turns a "yes" into a "no" or back. */
    public static Decision decide(Offer o, String requested) {
        String r = requested == null ? "" : requested.trim().toLowerCase(Locale.ROOT);
        if (!List.of("", "on", "off").contains(r)) return new Decision(false, "unknown Google services choice '" + requested + "'");
        boolean on = r.isEmpty() ? o.defaultOn : r.equals("on");
        if (on && o.kind == GoogleKind.NONE) return new Decision(true, "Google services were chosen, but " + o.why);
        if (on && o.kind == GoogleKind.LATER) return new Decision(true, "Google services were chosen, and this image adds them only once it is installed");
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
        try {
            String h = Bin.sha256Of(f);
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
        if (o.kind == GoogleKind.NONE || o.kind == GoogleKind.LATER) return false;
        return saved != null ? saved : o.defaultOn;
    }
}
