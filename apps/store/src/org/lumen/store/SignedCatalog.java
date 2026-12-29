// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.cert.X509Certificate;
import java.util.Collections;
import java.util.List;

import org.lumen.download.HttpRequest;
import org.lumen.moduleapi.Signers;
import org.lumen.system.WholeFile;

/**
 * Which catalog the Store believes: one with the signature of the Lumen module key and a serial that is not older than the last accepted
 * one. A copy is kept for offline use and checked again when it is read. The Store's worker thread.
 */
final class SignedCatalog {
    private static final int MAX_JSON = 2 * 1024 * 1024, MAX_SIG = 4096;
    private final Context app;
    private final SharedPreferences prefs;
    /** The digest of the module key, null without a certificate: then nothing can be trusted. */
    private String key;
    private List<X509Certificate> certs = Collections.emptyList();

    SignedCatalog(Context app, SharedPreferences prefs) {
        this.app = app;
        this.prefs = prefs;
        try (InputStream in = app.getAssets().open("lumen_store/module.x509.pem")) {
            X509Certificate c = CatalogSig.cert(HttpRequest.read(in, 64 * 1024));
            certs = Collections.singletonList(c);
            key = Signers.sha256Hex(c.getEncoded());
        } catch (Exception e) {
            Log.e(Engine.TAG, "no module certificate: nothing can be trusted", e);
        }
    }

    String key() { return key; }

    List<X509Certificate> certs() { return certs; }

    /** The catalog that the server has now, null: refused. */
    Catalog fetch() throws IOException {
        String url = url();
        byte[] json = StoreNet.fetch(url, MAX_JSON);
        byte[] sig = StoreNet.fetch(url + ".sig", MAX_SIG);
        return accept(json, sig, true);
    }

    /** The newest catalog that the {@code folders} of the sticks have, null: none of them has one that holds. It is kept as one of the server is. */
    Catalog onStick(List<File> folders) {
        Catalog newest = null;
        for (File folder : folders) {
            try (InputStream json = new FileInputStream(new File(folder, Stick.LIST)); InputStream sig = new FileInputStream(new File(folder, Stick.LIST + ".sig"))) {
                Catalog c = accept(HttpRequest.read(json, MAX_JSON), HttpRequest.read(sig, MAX_SIG), true);
                if (c != null) newest = c;                      // none is older than the one that was accepted before it
            } catch (IOException e) {
                Log.w(Engine.TAG, "catalog of the stick: " + e);
            }
        }
        return newest;
    }

    /** The catalog of these bytes when its signature and serial hold (kept as the offline copy if {@code keep}), else null. */
    private Catalog accept(byte[] json, byte[] sig, boolean keep) {
        if (key == null || !CatalogSig.verify(json, sig, certs)) {
            Log.w(Engine.TAG, "catalog signature refused");
            return null;
        }
        Catalog c;
        try {
            c = Catalog.parse(new String(json, StandardCharsets.UTF_8), key);
        } catch (Catalog.Bad e) {
            Log.w(Engine.TAG, "catalog refused: " + e.getMessage());
            return null;
        }
        long last = prefs.getLong("serial", 0);
        if (c.serial < last) {
            Log.w(Engine.TAG, "catalog serial " + c.serial + " older than " + last + ": refused");
            return null;
        }
        Log.i(Engine.TAG, "catalog serial " + c.serial + ", " + c.modules.size() + " entries" + (keep ? "" : " (the kept copy)"));
        if (keep) {
            try {
                WholeFile.write(copy(), ByteBuffer.allocate(4 + sig.length + json.length).putInt(sig.length).put(sig).put(json).array());
                prefs.edit().putLong("serial", c.serial).apply();
            } catch (IOException e) {
                Log.w(Engine.TAG, "catalog copy: " + e);
            }
        }
        return c;
    }

    /** The catalog with its signature in one file: the length of the signature, the signature, the catalog. So a power cut leaves both of the same catalog. */
    private File copy() { return new File(app.getFilesDir(), "catalog.signed"); }

    /** The copy of the last catalog that was accepted, checked again; null without one. */
    Catalog kept() {
        try {
            ByteBuffer b = ByteBuffer.wrap(Files.readAllBytes(copy().toPath()));
            byte[] sig = new byte[b.getInt()];
            byte[] json = new byte[b.get(sig).remaining()];
            b.get(json);
            return accept(json, sig, false);
        } catch (IOException | RuntimeException e) {            // none, or no copy of ours
            return null;
        }
    }

    private String url() {
        try (InputStream in = app.getAssets().open("lumen_store/catalog_url.txt")) {
            return new String(HttpRequest.read(in, 4096), StandardCharsets.UTF_8).trim();
        } catch (IOException e) {
            return "";
        }
    }
}
