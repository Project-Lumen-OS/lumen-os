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

import org.lumen.download.ParallelDownload;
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
        HttpURLConnection c = open(url, token, true);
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
        HttpURLConnection c = open(url, null, false);
        try (InputStream in = c.getInputStream()) {
            return read(in, max);
        } finally {
            c.disconnect();
        }
    }

    /**
     * A GET of {@code url} that answered 200, by the one request of every Lumen app (lumen-download). {@code follow}: an app's file may live on its
     * developer's release page, which answers with a redirect to its file host (Lumen Play on GitHub releases). The catalog and the pictures never
     * follow one, and the file still has to match the signed catalog's sha256, size, package, version and signer (Access.check). {@code token}: an
     * entitlement sent in its header (Entitlement.HEADER) to {@code url} only, never on to where it redirects.
     */
    private static HttpURLConnection open(String url, String token, boolean follow) throws IOException {
        ParallelDownload.Opener https = new ParallelDownload.Opener() {
            @Override public HttpURLConnection open(String at) throws IOException {
                HttpURLConnection c = (HttpURLConnection) new URL(at).openConnection();
                c.setConnectTimeout(15_000);
                c.setReadTimeout(30_000);
                return c;
            }

            /** Asked before every connection. None while "No contact with Lumen servers" is on. */
            @Override public boolean allowed(URL u) {
                Context net = sApp;
                return "https".equals(u.getProtocol()) && net != null && NoContact.allows(net, u.toString()) && (follow || u.toString().equals(url));
            }
        };
        HttpURLConnection c = ParallelDownload.request(https, url, x -> { }, x -> { if (token != null) x.setRequestProperty(Entitlement.HEADER, token); }, null);
        int code = c.getResponseCode();
        if (code == 200) return c;
        c.disconnect();
        throw new IOException("HTTP " + code + " " + url);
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
