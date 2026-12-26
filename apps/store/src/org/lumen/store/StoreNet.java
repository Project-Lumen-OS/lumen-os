// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.function.IntConsumer;

import org.lumen.privacy.NoContact;

/**
 * Every request of the Store goes out here: https only, none while "No contact with Lumen servers" is on, an entitlement only to the
 * address that asks for it. What comes back is trusted by nobody before its check (CatalogSig, Access.check, Catalog.Art).
 */
final class StoreNet {
    /** The app context that the switch "No contact with Lumen servers" is read from (NoContact). */
    private static volatile Context sApp;

    private StoreNet() {}

    static void init(Context app) { sApp = app; }

    /**
     * Downloads at most {@code size} bytes to {@code to}; returns the sha256 of what arrived and tells every new per cent. {@code token}: the unit's
     * entitlement for an entitled build (the endpoint serves it only against a token that holds), else null.
     */
    static String download(String url, File to, long size, String token, IntConsumer percent) throws IOException {
        HttpURLConnection c = open(url, token, MAX_REDIRECTS);
        try (InputStream in = c.getInputStream(); OutputStream out = new FileOutputStream(to)) {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[65536];
            long got = 0;
            int shown = -1;
            for (int n; (n = in.read(buf)) > 0; ) {
                got += n;
                if (got > size) throw new IOException("larger than the catalog says");
                md.update(buf, 0, n);
                out.write(buf, 0, n);
                int pct = (int) (got * 100 / size);
                if (pct != shown) {
                    shown = pct;
                    percent.accept(pct);
                }
            }
            StringBuilder h = new StringBuilder();
            for (byte x : md.digest()) h.append(String.format("%02x", x & 0xff));
            return h.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IOException(e);
        } finally {
            c.disconnect();
        }
    }

    /** What {@code url} answers, at most {@code max} bytes. */
    static byte[] fetch(String url, int max) throws IOException {
        HttpURLConnection c = open(url, null, 0);
        try (InputStream in = c.getInputStream()) {
            return read(in, max);
        } finally {
            c.disconnect();
        }
    }

    /**
     * How many https redirects an APK download follows: an app's file may live on its developer's release page (Lumen
     * Play on GitHub releases answers with a redirect to its file host). The catalog and art never follow one, and the
     * file still has to match the signed catalog's sha256, size, package, version and signer (Access.check).
     */
    static final int MAX_REDIRECTS = 5;

    /**
     * A GET of {@code url} that answered 200, after at most {@code redirects} https redirects; {@code token}: an
     * entitlement sent in its header (Entitlement.HEADER) to {@code url} only, never on to where it redirects.
     */
    private static HttpURLConnection open(String url, String token, int redirects) throws IOException {
        if (!url.startsWith("https://")) throw new IOException("not https: " + url);
        // the catalog, its pictures and every build: none while "No contact with Lumen servers" is on
        Context net = sApp;
        if (net == null || !NoContact.allows(net, url)) throw new IOException("no contact with Lumen servers: " + url);
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        if (token != null) c.setRequestProperty(Entitlement.HEADER, token);
        c.setConnectTimeout(15_000);
        c.setReadTimeout(30_000);
        c.setInstanceFollowRedirects(false);
        int code = c.getResponseCode();
        String to = c.getHeaderField("Location");
        if (redirects > 0 && redirect(code) && to != null) {
            c.disconnect();
            return open(new URL(new URL(url), to).toString(), null, redirects - 1);   // https only (checked above)
        }
        if (code != 200) {
            c.disconnect();
            throw new IOException("HTTP " + code + " " + url);
        }
        return c;
    }

    private static boolean redirect(int code) {
        return code == 301 || code == 302 || code == 303 || code == 307 || code == 308;
    }

    static byte[] read(InputStream in, int max) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        for (int n; (n = in.read(buf)) > 0; ) {
            b.write(buf, 0, n);
            if (b.size() > max) throw new IOException("larger than " + max);
        }
        return b.toByteArray();
    }
}
