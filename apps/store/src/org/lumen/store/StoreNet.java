// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

import android.content.Context;
import android.util.Log;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.function.Consumer;
import java.util.function.IntPredicate;

import org.lumen.download.HttpRequest;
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
     * Downloads the file of {@code size} bytes at {@code url} to {@code to}, with the one download of every Lumen app (lumen-download). What an interruption has left there of
     * the same file ({@code sha256}) goes on. {@code goesOn} hears the per cent twice a second, also while the server says nothing, and answers false to stop:
     * HttpRequest.Stopped. {@code token}: the unit's entitlement for an entitled build (the endpoint serves it only against a token that holds), else null.
     */
    static void download(String url, File to, long size, String sha256, String token, IntPredicate goesOn) throws IOException {
        new ParallelDownload(https(url, token, true), r -> new Thread(r, "store-download"), ParallelDownload.Tuning.DEFAULT, m -> Log.i(Engine.TAG, m))
                .run(url, to, size, sha256, (bytes, total, speed) -> goesOn.test((int) (bytes * 100 / total)));
    }

    /** What {@code url} answers, at most {@code max} bytes. */
    static byte[] fetch(String url, int max) throws IOException {
        HttpURLConnection c = open(url, x -> { }, 200);
        try (InputStream in = c.getInputStream()) {
            return HttpRequest.read(in, max);
        } finally {
            c.disconnect();
        }
    }

    /** When the file at {@code url} came to the server, in its own words, 0 when it does not say. One byte is asked for and not read: the server refuses HEAD. */
    static long date(String url) throws IOException {
        HttpURLConnection c = open(url, x -> x.setRequestProperty("Range", "bytes=0-0"), 206);
        try {
            return c.getLastModified();
        } finally {
            c.disconnect();
        }
    }

    /** A GET of {@code url} that answered {@code good}, by the one request of every Lumen app (lumen-download). */
    private static HttpURLConnection open(String url, Consumer<HttpURLConnection> setup, int good) throws IOException {
        HttpURLConnection c = HttpRequest.request(https(url, null, false), url, setup, null);
        int code = c.getResponseCode();
        if (code == good) return c;
        c.disconnect();
        throw new IOException("HTTP " + code + " " + url);
    }

    /**
     * How the Store connects for {@code url}. {@code follow}: an app's file may live on its developer's release page, which answers with a redirect to its file host (Lumen Play on
     * GitHub releases). The catalog, the pictures and the question for a date never follow one, and the file still has to match the signed catalog's sha256, size, package, version and signer
     * (Access.check). {@code token}: an entitlement sent in its header (Entitlement.HEADER) to {@code url} only, never on to where it redirects.
     */
    private static HttpRequest.Opener https(String url, String token, boolean follow) {
        return new HttpRequest.Opener() {
            @Override public HttpURLConnection open(String at) throws IOException {
                HttpURLConnection c = (HttpURLConnection) new URL(at).openConnection();
                c.setConnectTimeout(15_000);
                c.setReadTimeout(30_000);
                if (token != null && at.equals(url)) c.setRequestProperty(Entitlement.HEADER, token);
                return c;
            }

            /** Asked before every connection. None while "No contact with Lumen servers" is on. */
            @Override public boolean allowed(URL u) {
                Context net = sApp;
                return "https".equals(u.getProtocol()) && net != null && NoContact.allows(net, u.toString()) && (follow || u.toString().equals(url));
            }
        };
    }
}
