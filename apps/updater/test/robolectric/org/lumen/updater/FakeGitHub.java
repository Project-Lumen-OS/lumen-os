// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;

/**
 * The releases of the project in small, over HTTPS on this computer. An address of a release answers with the way to a
 * file, a new one for every upload, and the file has an ETag and may be kept by a cache, as on GitHub. Its manifests are
 * signed with the key of {@link #CERTIFICATE}.
 */
final class FakeGitHub implements AutoCloseable {
    private static final char[] PASSWORD = "updater".toCharArray();
    static final X509Certificate CERTIFICATE;
    static final SSLContext TLS;
    private static final PrivateKey KEY;

    static {
        try {
            File store = File.createTempFile("lumen_updater", ".p12");
            if (!store.delete()) throw new IOException("cannot replace " + store);
            Process keytool = new ProcessBuilder(System.getProperty("java.home") + "/bin/keytool", "-genkeypair", "-alias", "ota", "-keyalg", "RSA",
                    "-keysize", "2048", "-dname", "CN=127.0.0.1", "-ext", "SAN=ip:127.0.0.1", "-validity", "2", "-storetype", "PKCS12",
                    "-keystore", store.getPath(), "-storepass", new String(PASSWORD), "-noprompt").redirectErrorStream(true).start();
            String said = new String(keytool.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            if (keytool.waitFor() != 0) throw new IOException("keytool: " + said);
            KeyStore keys = KeyStore.getInstance("PKCS12", "SUN");
            try (FileInputStream in = new FileInputStream(store)) {
                keys.load(in, PASSWORD);
            }
            store.delete();
            CERTIFICATE = (X509Certificate) keys.getCertificate("ota");
            KEY = (PrivateKey) keys.getKey("ota", PASSWORD);
            KeyManagerFactory own = KeyManagerFactory.getInstance("SunX509", "SunJSSE");
            own.init(keys, PASSWORD);
            KeyStore known = KeyStore.getInstance("PKCS12", "SUN");
            known.load(null, null);
            known.setCertificateEntry("ota", CERTIFICATE);
            TrustManagerFactory trust = TrustManagerFactory.getInstance("PKIX", "SunJSSE");
            trust.init(known);
            TLS = SSLContext.getInstance("TLS", "SunJSSE");
            TLS.init(own.getKeyManagers(), trust.getTrustManagers(), null);
            HttpsURLConnection.setDefaultSSLSocketFactory(TLS.getSocketFactory());
        } catch (Exception e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    private final HttpsServer server;
    private final Map<String, byte[]> live = new ConcurrentHashMap<>(), assets = new ConcurrentHashMap<>(), old = new ConcurrentHashMap<>();
    private final Map<String, AtomicInteger> oldAnswers = new ConcurrentHashMap<>();
    private final AtomicInteger uploads = new AtomicInteger();
    /** Every address of a release that was asked for, by its file. */
    final List<String> asked = Collections.synchronizedList(new ArrayList<>());
    /** What a cache on the way could have answered: the reads of a manifest that did not forbid it. */
    final List<String> cacheable = Collections.synchronizedList(new ArrayList<>());
    /** The random part of every read of a manifest. */
    final List<String> fresh = Collections.synchronizedList(new ArrayList<>());
    /** Nobody answers. */
    volatile boolean offline;
    /** Runs before the answer to an address of a release. */
    volatile Runnable onRead = () -> { };

    FakeGitHub() throws IOException {
        server = server(this::answer);
    }

    /** An HTTPS server on this computer, with the certificate that the updater under test trusts. */
    static HttpsServer server(HttpHandler h) throws IOException {
        HttpsServer s = HttpsServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);
        s.setHttpsConfigurator(new HttpsConfigurator(TLS));
        s.createContext("/", ex -> {
            try {
                h.handle(ex);
            } finally {
                ex.close();
            }
        });
        s.setExecutor(Executors.newCachedThreadPool(r -> {
            Thread t = new Thread(r, "fake-github");
            t.setDaemon(true);
            return t;
        }));
        s.start();
        return s;
    }

    static String at(HttpsServer s, String path) { return "https://127.0.0.1:" + s.getAddress().getPort() + path; }

    /** The folder of the release: where its files are asked for. */
    String release() { return at(server, "/download/"); }

    @Override
    public void close() { server.stop(0); }

    private void answer(HttpExchange ex) throws IOException {
        if (offline) return;            // the connection ends without an answer
        String path = ex.getRequestURI().getPath();
        if (path.startsWith("/asset/")) {
            byte[] b = assets.get(path);
            ex.getResponseHeaders().add("ETag", '"' + path + '"');
            ex.getResponseHeaders().add("Cache-Control", "max-age=300");
            ex.sendResponseHeaders(200, b.length);
            ex.getResponseBody().write(b);
            return;
        }
        String file = path.substring(path.lastIndexOf('/') + 1);
        asked.add(file);
        onRead.run();
        if (offline) return;
        if (file.contains(".json")) freshOnly(file, ex);
        byte[] b = live.get(file);
        AtomicInteger left = oldAnswers.get(file);
        if (left != null && left.getAndDecrement() > 0) b = old.get(file);
        if (b == null) {
            ex.sendResponseHeaders(404, -1);
            return;
        }
        String asset = "/asset/" + uploads.incrementAndGet() + "/" + file;
        assets.put(asset, b);
        ex.getResponseHeaders().add("Location", at(server, asset));
        ex.sendResponseHeaders(302, -1);
    }

    private void freshOnly(String file, HttpExchange ex) {
        Headers h = ex.getRequestHeaders();
        String q = ex.getRequestURI().getRawQuery(), cache = h.getFirst("Cache-Control");
        if (q != null && q.matches("lumen_nc=[0-9a-f]+")) fresh.add(q);
        else cacheable.add(file + ": query " + q);
        // the library of this computer says "no-cache" by itself, that of a projector says nothing
        if (cache == null || !cache.contains("no-store") || !"no-cache".equals(h.getFirst("Pragma"))) cacheable.add(file + ": Cache-Control " + cache);
        if (h.containsKey("If-None-Match") || h.containsKey("If-Modified-Since")) cacheable.add(file + ": only if it changed");
    }

    // ------------------------------------------------------------------ what is published
    static byte[] sign(byte[] json) {
        try {
            Signature s = Signature.getInstance("SHA256withRSA");
            s.initSign(KEY);
            s.update(json);
            return s.sign();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    void put(String file, byte[] content) { live.put(file, content); }

    void remove(String file) { live.remove(file); }

    byte[] get(String file) { return live.get(file); }

    /** The name of the package whose payload begins with these bytes. */
    String packageWith(byte[] start) {
        for (Map.Entry<String, byte[]> e : live.entrySet()) {
            if (Arrays.equals(e.getValue(), start)) return e.getKey().replace(Release.metadata(""), "");
        }
        return "?";
    }

    /** A manifest and its signature. */
    void publish(String file, String json) {
        byte[] b = json.getBytes(StandardCharsets.UTF_8);
        put(file, b);
        put(file + ".sig", sign(b));
    }

    /** {@code content} comes for the next {@code times} reads of {@code file}: a cache, or an upload that is not finished. */
    void answerFirst(String file, byte[] content, int times) {
        old.put(file, content);
        oldAnswers.put(file, new AtomicInteger(times));
    }

    /**
     * A release of an edition: {@code file} is its manifest, and it has the whole system and, if {@code from} names a build,
     * the small package for that build.
     */
    Release release(String device, String file, String version, String from) {
        Release r = new Release(this, device, file, version);
        if (from != null) r.small(from);
        return r;
    }

    /** One release before it is published, so that a test can spoil a part of it. */
    static final class Release {
        static final int OFFSET = 100, PAYLOAD = 4000, METADATA = 300;
        private final FakeGitHub at;
        private final String device, file, version;
        private final List<String> packages = new ArrayList<>(), small = new ArrayList<>();
        /** The names of the two packages, and of what update_engine reads first of each. */
        final String full, delta;

        private Release(FakeGitHub at, String device, String file, String version) {
            this.at = at;
            this.device = device;
            this.file = file;
            this.version = version;
            full = "lumen-" + version + "-full.zip";
            delta = "lumen-" + version + "-small.zip";
            packages.add(pack("full", full, ""));
        }

        static String metadata(String zip) { return zip + ".metadata.bin"; }

        private Release small(String from) {
            small.add(pack("delta", delta, ",\"from_build_id\":\"" + from + "\""));
            return this;
        }

        private String pack(String type, String name, String more) {
            byte[] zip = new byte[OFFSET + PAYLOAD + 50];
            new Random(name.hashCode()).nextBytes(zip);
            at.put(name, zip);
            byte[] meta = Arrays.copyOfRange(zip, OFFSET, OFFSET + METADATA);
            at.put(metadata(name), meta);
            return "{\"type\":\"" + type + "\",\"url\":\"" + at.release() + name + "\",\"size\":" + zip.length + ",\"sha256\":\"" + sha(zip)
                    + "\",\"payload_offset\":" + OFFSET + ",\"payload_size\":" + PAYLOAD + ",\"metadata_url\":\"" + at.release() + metadata(name)
                    + "\",\"metadata_sha256\":\"" + sha(meta) + "\",\"payload_properties\":[\"FILE_HASH=x\",\"METADATA_SIZE=" + METADATA + "\"]" + more + "}";
        }

        String json() {
            return "{\"schema\":1,\"device\":\"" + device + "\",\"channel\":\"" + file.substring("update-".length(), file.length() - ".json".length())
                    + "\",\"version\":\"" + version + "\",\"version_code\":" + VersionScheme.O1.code(version) + ",\"build_id\":\"lumen-" + version
                    + "\",\"changelog\":{\"en\":\"- Faster start\\n- New menu\"},\"packages\":[" + String.join(",", packages)
                    + "],\"incremental\":[" + String.join(",", small) + "]}";
        }

        Release publish() {
            at.publish(file, json());
            return this;
        }
    }

    static String sha(byte[] b) { return Trust.hex(Trust.sha256().digest(b)); }
}
