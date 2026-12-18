// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.report;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.KeyStore;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLServerSocket;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManagerFactory;

/**
 * "No contact with Lumen servers" in every request and every address of a report upload, against a local TLS receiver
 * whose answers turn the switch on: (1) a single upload whose first address answers 503 and turns the switch on sends
 * nothing to the second address; (2) the zip in parts (a report with the kept starts) under a switch that goes on at the
 * first answer sends no part; (3) a connection that ends before an answer is not resent by the JDK behind the caller's
 * back (OneConnection), control: the plain connection is. Key store: run.sh (-Dlumen.report.tls).
 */
public final class NoContactNetTest {
    private static int passed, failed;
    private static final String ID = "0123456789abcdef01234567";

    private static void check(boolean ok, String what) {
        if (ok) {
            passed++;
        } else {
            failed++;
            System.out.println("FAIL " + what);
        }
    }

    public static void main(String[] a) throws Exception {
        String ks = System.getProperty("lumen.report.tls");
        char[] pw = "lumen-test".toCharArray();
        KeyStore k = KeyStore.getInstance("PKCS12");
        try (InputStream in = new FileInputStream(ks)) {
            k.load(in, pw);
        }
        KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(k, pw);
        TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        tmf.init(k);
        SSLContext ctx = SSLContext.getInstance("TLS");
        ctx.init(kmf.getKeyManagers(), tmf.getTrustManagers(), null);
        SSLSocketFactory old = HttpsURLConnection.getDefaultSSLSocketFactory();
        HttpsURLConnection.setDefaultSSLSocketFactory(ctx.getSocketFactory());
        File dir = Files.createTempDirectory("reportnc").toFile();
        try {
            addresses(ctx, dir);
            parts(ctx, dir);
            hiddenResend(ctx);
        } catch (Throwable t) {
            t.printStackTrace(System.out);
            failed++;
        } finally {
            HttpsURLConnection.setDefaultSSLSocketFactory(old);
        }
        System.out.println("no-contact net passed=" + passed + " failed=" + failed);
        System.exit(failed == 0 ? 0 : 1);
    }

    private static HttpsServer server(SSLContext ctx, HttpHandler h) throws IOException {
        HttpsServer s = HttpsServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        s.setHttpsConfigurator(new HttpsConfigurator(ctx));
        s.createContext("/", ex -> {
            try {
                h.handle(ex);
            } finally {
                ex.close();
            }
        });
        s.setExecutor(Executors.newFixedThreadPool(8, r -> {
            Thread t = new Thread(r, "fake-report");
            t.setDaemon(true);
            return t;
        }));
        s.start();
        return s;
    }

    private static void reply(HttpExchange ex, int status, String body) throws IOException {
        byte[] b = body.getBytes(StandardCharsets.UTF_8);
        ex.sendResponseHeaders(status, b.length);
        ex.getResponseBody().write(b);
    }

    private static String url(HttpsServer s) {
        return "https://localhost:" + s.getAddress().getPort() + "/lumen/v1/report";
    }

    private static File zip(File dir, String name, int bytes) throws IOException {
        File f = new File(dir, name);
        byte[] b = new byte[bytes];
        new Random(bytes).nextBytes(b);
        Files.write(f.toPath(), b);
        return f;
    }

    /** the single upload: the switch is asked before every address, not once per queue */
    private static void addresses(SSLContext ctx, File dir) throws Exception {
        AtomicBoolean on = new AtomicBoolean();
        AtomicBoolean flipAtFirst = new AtomicBoolean();
        AtomicInteger first = new AtomicInteger(), second = new AtomicInteger();
        HttpsServer sa = server(ctx, ex -> {
            first.incrementAndGet();
            ex.getRequestBody().readAllBytes();
            if (flipAtFirst.get()) on.set(true);          // the user turns the switch on while the first address answers
            reply(ex, 503, "{}");
        });
        HttpsServer sb = server(ctx, ex -> {
            second.incrementAndGet();
            ex.getRequestBody().readAllBytes();
            reply(ex, 200, "{\"code\":\"LR-UZ4GX2\"}");
        });
        try {
            List<String> urls = Arrays.asList(url(sa), url(sb));
            File z = zip(dir, "small.zip", 4096);
            ReportUploader.Attempt send = u -> new ReportUploader(on::get).upload(u, z, ID, "1.0", "g0111", ReportKind.CRASH, (s, t) -> true);
            // control: the switch stays off, the 503 of the first address sends the report to the second
            String code = ReportUploader.uploadAny(urls, on::get, send);
            check("LR-UZ4GX2".equals(code) && first.get() == 1 && second.get() == 1, "single: control, the second address takes it: " + code + " " + first + "/" + second);
            // the switch goes on during the first address: no POST goes to the second
            first.set(0);
            second.set(0);
            flipAtFirst.set(true);
            try {
                ReportUploader.uploadAny(urls, on::get, send);
                check(false, "single: the switch went on after the first address, the report still went on");
            } catch (ReportUploader.UploadException e) {
                check(e.failure == ReportFailure.NO_CONTACT && !e.failure.retry(), "single: NO_CONTACT: " + e);
            }
            check(first.get() == 1 && second.get() == 0, "single: after a 503 and the switch on the second address got " + second + " requests (first " + first + ")");
            // the switch on before the first request: not one request
            first.set(0);
            flipAtFirst.set(false);
            try {
                new ReportUploader(on::get).upload(url(sa), z, ID, "1.0", "g0111", ReportKind.CRASH, (s, t) -> true);
                check(false, "single: the switch is on, the upload still ran");
            } catch (ReportUploader.UploadException e) {
                check(e.failure == ReportFailure.NO_CONTACT, "single: switch on before the request: " + e);
            }
            check(first.get() == 0, "single: switch on before the request, the server got " + first);
        } finally {
            sa.stop(0);
            sb.stop(0);
        }
    }

    /** the zip in parts through ReportUploader.parts (what ReportSender and ReportJob call): the real switch reaches every request */
    private static void parts(SSLContext ctx, File dir) throws Exception {
        AtomicBoolean on = new AtomicBoolean();
        AtomicInteger hits = new AtomicInteger();
        HttpsServer s = server(ctx, ex -> {
            hits.incrementAndGet();
            boolean query = "1".equals(ex.getRequestHeaders().getFirst("X-Lumen-Query"));
            ex.getRequestBody().readAllBytes();
            if (query) {
                on.set(true);                                  // the switch goes on right after the state query
                reply(ex, 404, "{\"error\":\"no upload\"}");
            } else {
                reply(ex, 202, "{\"have\":0}");
            }
        });
        try {
            File z = zip(dir, "big.zip", (int) ReportUploader.SINGLE_MAX + 4096);
            check(ReportUploader.big(z), "parts: the test zip goes in parts");
            try {
                new ReportUploader(on::get).parts(Arrays.asList(url(s)), z, ID, "1.0", "g0111", ReportKind.MANUAL, (a, b) -> true);
                check(false, "parts: the switch went on after the state query, the upload still went on");
            } catch (ReportUploader.UploadException e) {
                check(e.failure == ReportFailure.NO_CONTACT, "parts: NO_CONTACT: " + e);
            }
            check(hits.get() == 1, "parts: the server got " + hits + " requests, only the state query before the switch");
        } finally {
            s.stop(0);
        }
    }

    /** a connection that ends before an answer: the JDK resends a GET by itself (control), OneConnection does not */
    private static void hiddenResend(SSLContext ctx) throws Exception {
        try (SSLServerSocket ss = (SSLServerSocket) ctx.getServerSocketFactory().createServerSocket(0, 50, InetAddress.getLoopbackAddress())) {
            AtomicInteger accepted = new AtomicInteger();
            Thread t = new Thread(() -> {
                try {
                    while (true) {
                        SSLSocket c = (SSLSocket) ss.accept();
                        accepted.incrementAndGet();
                        try {
                            InputStream in = c.getInputStream();
                            StringBuilder sb = new StringBuilder();
                            for (int b; (b = in.read()) >= 0; ) {          // the request, then the connection ends with no answer
                                sb.append((char) b);
                                if (sb.toString().endsWith("\r\n\r\n")) break;
                            }
                        } catch (IOException ignored) {
                        }
                        c.close();
                    }
                } catch (IOException ignored) {
                }
            }, "closing-receiver");
            t.setDaemon(true);
            t.start();
            URL u = new URL("https://localhost:" + ss.getLocalPort() + "/x");
            HttpsURLConnection plain = (HttpsURLConnection) u.openConnection();
            try {
                plain.getResponseCode();
            } catch (IOException expected) {
            }
            check(accepted.get() == 2, "resend: control, the plain JDK connection is resent behind the caller's back: " + accepted);
            accepted.set(0);
            HttpsURLConnection one = (HttpsURLConnection) u.openConnection();
            org.lumen.privacy.OneConnection.apply(one);
            try {
                one.getResponseCode();
                check(false, "resend: the closed connection gave an answer");
            } catch (IOException expected) {
                check(true, "resend: the caller sees the failure");
            }
            check(accepted.get() == 1, "resend: one request, one connection: " + accepted);
        }
    }
}
