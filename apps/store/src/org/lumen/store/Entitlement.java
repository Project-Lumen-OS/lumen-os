// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

import java.io.BufferedInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.cert.X509Certificate;
import java.util.Base64;
import java.util.Collection;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * An entitlement: the Lumen module key's word that one unit may have one catalog entry of {@code access: entitled}
 * (Catalog.Terms) until a time. The Store keeps the tokens a unit holds and hides, refuses to install and never
 * updates an entitled entry without a token that holds here ({@link #gate}); the download endpoint of entitled builds
 * checks the same token with this same class before it serves the APK. Plain Java.
 *
 * <p>A token is {@code base64url(payload) "." base64url(signature)}: the signature is RSA PKCS#1 v1.5 over SHA-256 of
 * the payload bytes by the Lumen module key (the catalog's scheme, CatalogSig), the payload five lines in this order:
 * <pre>
 *   lumen-entitlement 1
 *   item    the catalog id of the entry
 *   unit    the unit's UnitId (lower-case hex: the privacy-safe value of the serial, never the serial)
 *   model   the unit's Lumen codename
 *   expires UTC seconds; the token holds before that second
 * </pre>
 * The first line keeps the two signed kinds apart: no catalog is such text and no token is a catalog.
 */
public final class Entitlement {
    /** The first payload line: the kind and its version. */
    public static final String MAGIC = "lumen-entitlement 1";
    /** The request header the Store sends a token in, and the download endpoint reads it from. */
    public static final String HEADER = "X-Lumen-Entitlement";
    /** The longest token read (an RSA 4096 signature is 512 bytes, the payload stays under 200). */
    public static final int MAX_TOKEN = 2048;
    /** A unit as UnitId writes it: lower-case hex, 16 to 256 bits. */
    static final String UNIT = "[0-9a-f]{4,64}";
    static final String ITEM = "[a-z][a-z0-9-]{1,39}", MODEL = "[a-z][a-z0-9]{1,15}";

    public final String item, unit, model;
    /** UTC seconds: the token holds before this second. */
    public final long expires;

    private Entitlement(String item, String unit, String model, long expires) {
        this.item = item;
        this.unit = unit;
        this.model = model;
        this.expires = expires;
    }

    /** A token that is not one: what is wrong. */
    public static final class Bad extends Exception {
        private static final long serialVersionUID = 1L;

        Bad(String why) {
            super(why);
        }
    }

    /** The payload the module key signs for {@code item} on {@code unit} of {@code model} until {@code expires}. */
    public static String payload(String item, String unit, String model, long expires) throws Bad {
        if (item == null || !item.matches(ITEM)) throw new Bad("item " + item);
        if (unit == null || !unit.matches(UNIT)) throw new Bad("unit " + unit);
        if (model == null || !model.matches(MODEL)) throw new Bad("model " + model);
        if (expires < 1) throw new Bad("expires " + expires);
        return MAGIC + "\nitem " + item + "\nunit " + unit + "\nmodel " + model + "\nexpires " + expires;
    }

    /** The token of a payload and its signature. */
    public static String token(String payload, byte[] signature) {
        Base64.Encoder b = Base64.getUrlEncoder().withoutPadding();
        return b.encodeToString(payload.getBytes(StandardCharsets.UTF_8)) + "." + b.encodeToString(signature);
    }

    /**
     * The entitlement a token carries, when its signature is by the key of one of {@code certs} (the module key the
     * image carries) and its payload is exactly the five lines above; else {@link Bad}. It may still not hold here:
     * {@link #holds}.
     */
    public static Entitlement read(String token, Collection<X509Certificate> certs) throws Bad {
        if (token == null) throw new Bad("no token");
        String t = token.trim();
        if (t.length() > MAX_TOKEN) throw new Bad("longer than " + MAX_TOKEN);
        int dot = t.indexOf('.');
        if (dot < 0 || dot != t.lastIndexOf('.')) throw new Bad("not payload.signature");
        byte[] payload, sig;
        try {
            payload = Base64.getUrlDecoder().decode(t.substring(0, dot));
            sig = Base64.getUrlDecoder().decode(t.substring(dot + 1));
        } catch (IllegalArgumentException e) {
            throw new Bad("not base64url");
        }
        if (!CatalogSig.verify(payload, sig, certs)) throw new Bad("signature");
        String[] lines = new String(payload, StandardCharsets.UTF_8).split("\n", -1);
        if (lines.length != 5 || !MAGIC.equals(lines[0])) throw new Bad("not an entitlement");
        String item = field(lines[1], "item", ITEM), unit = field(lines[2], "unit", UNIT), model = field(lines[3], "model", MODEL);
        long expires = Long.parseLong(field(lines[4], "expires", "[1-9][0-9]{0,11}"));
        return new Entitlement(item, unit, model, expires);
    }

    private static String field(String line, String key, String re) throws Bad {
        String head = key + " ";
        if (!line.startsWith(head) || !line.substring(head.length()).matches(re)) throw new Bad(key);
        return line.substring(head.length());
    }

    /**
     * True when this entitlement lets {@code unit} (its UnitId, "" when the unit does not know it) of {@code model} have
     * catalog entry {@code item} at {@code nowSeconds}: the same entry, unit and model, and not expired. A unit that
     * does not know its UnitId holds nothing.
     */
    public boolean holds(String item, String unit, String model, long nowSeconds) {
        return this.item.equals(item) && this.unit.equals(lower(unit)) && this.model.equals(lower(model)) && nowSeconds < expires;
    }

    private static String lower(String s) { return s == null ? "" : s.trim().toLowerCase(Locale.ROOT); }

    /**
     * Of {@code tokens} (those the unit keeps), the one that holds for {@code item} here and now and runs longest; null
     * when none does (a forged, foreign, expired or broken token counts as none).
     */
    public static String best(Iterable<String> tokens, String item, String unit, String model, long nowSeconds,
            Collection<X509Certificate> certs) {
        if (tokens == null) return null;
        String best = null;
        long until = 0;
        for (String t : tokens) {
            try {
                Entitlement e = read(t, certs);
                if (e.holds(item, unit, model, nowSeconds) && e.expires > until) {
                    best = t.trim();
                    until = e.expires;
                }
            } catch (Bad ignored) {
                // not one that holds
            }
        }
        return best;
    }

    /**
     * Entry {@code m} as this unit sees it: a free entry, or an entitled one the unit holds ({@code held}: {@link #best}
     * found a token), as the catalog has it; an entitled one it does not hold without any build, so the Store neither
     * shows, installs nor updates it (Catalog.Module.withoutBuilds; a copy already installed stays and may be removed).
     */
    public static Catalog.Module gate(Catalog.Module m, boolean held) {
        return m.access == Catalog.Terms.ENTITLED && !held ? m.withoutBuilds() : m;
    }

    /**
     * Why a downloaded APK of entry {@code m} may not be installed under its terms, null when it may: an entitled entry
     * never carries a kernel part ({@link #kernelPart}: every kernel module Lumen ships is GPL-2.0 and public).
     */
    public static String apkProblem(Catalog.Module m, InputStream apk) throws IOException {
        if (m.access != Catalog.Terms.ENTITLED) return null;
        String part = kernelPart(apk);
        return part == null ? null : "kernel part " + part;
    }

    /** How deep zips inside the APK are opened (an APK, a zip in its assets, one more inside). */
    static final int NESTED = 3;

    /**
     * The first kernel part an APK (a zip) carries, null when none: an entry named like a kernel module ({@code .ko},
     * also packed: {@code .ko.xz}), or any file that is an ELF relocatable object (what a kernel module is, whatever its
     * name; libraries and programs are shared objects or executables), looked for in zips inside it too ("a.zip!/b.ko").
     */
    public static String kernelPart(InputStream apk) throws IOException {
        return scan(new ZipInputStream(apk), "", 0);
    }

    private static String scan(ZipInputStream z, String prefix, int depth) throws IOException {
        for (ZipEntry e; (e = z.getNextEntry()) != null; ) {
            if (e.isDirectory()) continue;
            String name = prefix + e.getName();
            if (koName(e.getName())) return name;
            BufferedInputStream in = new BufferedInputStream(new Kept(z));
            in.mark(32);
            byte[] head = new byte[20];
            int n = in.readNBytes(head, 0, head.length);
            in.reset();
            if (relocatable(head, n)) return name;
            if (depth + 1 < NESTED && head[0] == 'P' && head[1] == 'K' && head[2] == 3 && head[3] == 4) {
                String inner = scan(new ZipInputStream(in), name + "!/", depth + 1);
                if (inner != null) return inner;
            }
        }
        return null;
    }

    /** A file name of a kernel module: NAME.ko, or packed NAME.ko.xz / .gz / .zst ... */
    static boolean koName(String path) {
        String base = path.substring(path.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
        return base.matches(".+\\.ko(\\.[a-z0-9]{1,4})?");
    }

    /** ELF of type ET_REL (1) in either byte order: a relocatable object, the form of a kernel module. */
    static boolean relocatable(byte[] h, int n) {
        if (n < 18 || h[0] != 0x7f || h[1] != 'E' || h[2] != 'L' || h[3] != 'F') return false;
        int type = h[5] == 2 ? ((h[16] & 0xff) << 8) | (h[17] & 0xff) : (h[16] & 0xff) | ((h[17] & 0xff) << 8);
        return type == 1;
    }

    /** The entry stream of a zip, which a nested reader must not close (the next entry still comes from it). */
    private static final class Kept extends FilterInputStream {
        Kept(InputStream in) { super(in); }

        @Override public void close() { }
    }
}
