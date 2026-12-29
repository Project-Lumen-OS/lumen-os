// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.report;

import static com.google.common.truth.Truth.assertWithMessage;

import java.io.File;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLServerSocket;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The way of a report to the server: the addresses in turn, the deadline, the answer. */
final class UploadTest {
    private static void check(boolean ok, String what) {
        assertWithMessage(what).that(ok).isTrue();
    }

    @TempDir static File tls;

    private static ReportUploader.UploadException http(int status) {
        return new ReportUploader.UploadException(ReportUploader.failureFor(status), status, "HTTP " + status);
    }

    private static final ReportUploader.UploadException FROZEN =
            new ReportUploader.UploadException(ReportFailure.NETWORK, "no answer within 30000 ms");

    /** uploadAny over fake addresses a, b, c: {@code answers} = what each one does (null = gives code LR-OK0000). */
    private static String any(List<String> tried, IOException... answers) {
        List<String> urls = new ArrayList<>();
        for (int i = 0; i < answers.length; i++) urls.add("https://" + (char) ('a' + i) + ".example/r");
        try {
            return ReportUploader.uploadAny(urls, () -> false, u -> {
                tried.add(u);
                IOException e = answers[urls.indexOf(u)];
                if (e != null) throw e;
                return "LR-OK0000";
            });
        } catch (ReportUploader.UploadException e) {
            return e.failure + " " + e.status;
        } catch (IOException e) {
            return e.getClass().getSimpleName();
        }
    }

    @Test void theAddresses() {
        check(ReportUrl.SERVER.equals("https://stats.lumen-os.net/lumen/v1/report"), "default address = our server");
        check(ReportUrl.SERVER.equals(org.lumen.privacy.LumenServers.STATS + "report"), "our server = LumenServers' name");
        check(ReportUrl.DEFAULTS.equals(Arrays.asList(ReportUrl.SERVER)), "our server only, no other address");
        // a catalog's list: only the names under a Lumen domain go on, in their order
        check(ReportUrl.ours(Arrays.asList("https://old.example/lumen/v1/report", "https://stats.lumen-os.net/lumen/v1/report",
                "https://b.lumen-os.net/lumen/v1/report")).equals(Arrays.asList("https://stats.lumen-os.net/lumen/v1/report",
                "https://b.lumen-os.net/lumen/v1/report")), "ours: only Lumen names, in order");
        check(ReportUrl.ours(Arrays.asList("https://old.example/lumen/v1/report")).isEmpty() && ReportUrl.ours(null).isEmpty(),
                "ours: none of ours = empty (the app's default then)");
        check(ReportUrl.DEFAULTS.equals(ReportUrl.choose("", "")) && ReportUrl.DEFAULTS.equals(ReportUrl.choose(null, null)),
                "no property = our server");
        check(ReportUrl.choose("", "off").isEmpty(), "image switch off");
        check(Arrays.asList("https://x.example/r").equals(ReportUrl.choose("https://x.example/r", "off")),
                "debug override wins");
        check(ReportUrl.choose("", "http://x.example/r").isEmpty(), "plain http = off");
        check(ReportUrl.choose("", "https://").isEmpty(), "empty https = off");
        check(Arrays.asList("https://a.example/b").equals(ReportUrl.choose(" ", " https://a.example/b ")), "trimmed");
        check(Arrays.asList("https://a.example/b", "https://c.example/d")
                .equals(ReportUrl.choose("", "https://a.example/b, https://c.example/d https://a.example/b")),
                "several addresses in order, once each");
        check(ReportUrl.choose("", "https://a.example/b http://c.example/d").isEmpty(), "one plain http address = off");
        check(ReportFailure.NETWORK.retry() && ReportFailure.NO_NETWORK.retry() && ReportFailure.SERVER.retry()
                && ReportFailure.RATE_LIMITED.retry(), "failures that pass are retried");
        check(!ReportFailure.REJECTED.retry() && !ReportFailure.COLLECT.retry(), "refusals are not retried");
        check(ReportKind.of("crash") == ReportKind.CRASH && ReportKind.of("x") == null && !ReportKind.MANUAL.automatic()
                && ReportKind.BOOT.automatic(), "kinds");
    }

    @Test void theNextAddress() throws Exception {
        List<String> t = new ArrayList<>();
        check("LR-OK0000".equals(any(t, FROZEN, null)) && t.size() == 2, "frozen address: the next one sends it");
        t.clear();
        check("LR-OK0000".equals(any(t, null, FROZEN)) && t.size() == 1, "first address sends: no second try");
        t.clear();
        check("NETWORK 0".equals(any(t, FROZEN, FROZEN)) && t.size() == 2, "all frozen = network (stays queued)");
        for (int s : new int[] {404, 405, 301, 503}) {
            t.clear();
            check("LR-OK0000".equals(any(t, http(s), null)) && t.size() == 2, s + " on one address: the next one");
        }
        t.clear();
        check("SERVER 200".equals(any(t, new ReportUploader.UploadException(ReportFailure.SERVER, 200, "no code"), FROZEN))
                && t.size() == 2, "200 without a code (not our server): the next one, then the first try-again wins");
        for (int s : new int[] {400, 411, 413, 415}) {
            t.clear();
            check(("REJECTED " + s).equals(any(t, http(s), null)) && t.size() == 1, s + " judges the report: no next");
        }
        t.clear();
        check("RATE_LIMITED 429".equals(any(t, http(429), null)) && t.size() == 1, "429: same limits everywhere");
        t.clear();
        check("NETWORK 0".equals(any(t, http(404), FROZEN)), "404 then frozen: kept for a later try, never dropped");
        t.clear();
        check("NETWORK 0".equals(any(t, FROZEN, http(404))) && t.size() == 2, "frozen then 404: the frozen one wins");
        t.clear();
        check("REJECTED 404".equals(any(t, http(404), http(404))), "404 everywhere: refused");
        t.clear();
        check("CanceledException".equals(any(t, new CanceledException(), null)) && t.size() == 1, "cancel stops at once");
        check("REJECTED 0".equals(any(t)), "no address");
        check(ReportUploader.deadlineMs(0) == 30_000L && ReportUploader.deadlineMs(1_000_000) == 92_500L,
                "deadline: 30 s + 16 KB a second");
        check(ReportUploader.tryNext(FROZEN) && !ReportUploader.tryNext(http(413)), "tryNext");
    }

    /** A frozen network: cut at the deadline, not after minutes. */
    @Test void aConnectionThatNeverAnswers() throws Exception {
        File dir = Files.createTempDirectory("reportup").toFile();
        try (ServerSocket ss = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            List<Socket> held = Collections.synchronizedList(new ArrayList<>());
            Thread acc = new Thread(() -> {
                try {
                    while (true) held.add(ss.accept());          // accepts, never reads or answers
                } catch (IOException ignored) {
                }
            });
            acc.setDaemon(true);
            acc.start();
            File z = file(dir, "r.zip", 200_000);
            long t0 = System.nanoTime();
            String got;
            try {
                got = new ReportUploader(() -> false).upload("https://127.0.0.1:" + ss.getLocalPort() + "/lumen/v1/report", z,
                        "0123456789abcdef01234567", "1.0", "g0111", ReportKind.CRASH, (s, n) -> true, 1500);
            } catch (ReportUploader.UploadException e) {
                got = e.failure + ": " + e.getMessage();
            }
            long ms = (System.nanoTime() - t0) / 1_000_000;
            check(got.startsWith("NETWORK: no answer within 1500 ms") && ms >= 1400 && ms < 60_000,
                    "frozen connection cut at the deadline (" + ms + " ms: " + got + ")");
            for (Socket s : new ArrayList<>(held)) s.close();
        } finally {
            deleteTree(dir);
        }
    }

    /**
     * The frozen network as it really happens: TLS is up, then the body stops moving half way (the server never
     * reads). The JDK's SSL close waits for the stuck writer, so only the hard socket cut ends it.
     */
    @Test void aBodyThatStopsHalfWay() throws Exception {
        SSLContext ctx = OwnTls.context(tls);
        File dir = Files.createTempDirectory("reportfrozen").toFile();
        SSLSocketFactory old = HttpsURLConnection.getDefaultSSLSocketFactory();
        try (SSLServerSocket ss = (SSLServerSocket) ctx.getServerSocketFactory().createServerSocket()) {
            ss.setReceiveBufferSize(4096);
            ss.bind(new java.net.InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 1);
            List<Socket> held = Collections.synchronizedList(new ArrayList<>());
            Thread acc = new Thread(() -> {
                try {
                    SSLSocket s = (SSLSocket) ss.accept();
                    held.add(s);
                    s.startHandshake();                          // TLS up, then the body is never read
                } catch (IOException ignored) {
                }
            });
            acc.setDaemon(true);
            acc.start();
            HttpsURLConnection.setDefaultSSLSocketFactory(ctx.getSocketFactory());
            File z = file(dir, "big.zip", 8 << 20);
            long[] sent = {0};
            String[] got = {"still running"};
            Thread up = new Thread(() -> {
                try {
                    got[0] = new ReportUploader(() -> false).upload("https://localhost:" + ss.getLocalPort() + "/lumen/v1/report",
                            z, "0123456789abcdef01234567", "1.0", "g0111", ReportKind.CRASH, (s, n) -> {
                                sent[0] = s;
                                return true;
                            }, 1500);
                } catch (ReportUploader.UploadException e) {
                    got[0] = e.failure + ": " + e.getMessage();
                } catch (IOException e) {
                    got[0] = e.toString();
                }
            });
            up.setDaemon(true);
            long t0 = System.nanoTime();
            up.start();
            up.join(60_000);
            long ms = (System.nanoTime() - t0) / 1_000_000;
            check(!up.isAlive() && got[0].startsWith("NETWORK: no answer within 1500 ms") && sent[0] > 0
                    && sent[0] < (8 << 20) && ms < 60_000,
                    "body frozen half way: cut at the deadline (" + ms + " ms, " + sent[0] + " bytes: " + got[0] + ")");
            for (Socket s : new ArrayList<>(held)) s.close();
        } finally {
            HttpsURLConnection.setDefaultSSLSocketFactory(old);
            deleteTree(dir);
        }
    }

    /** The headers of a request without those that every HTTP client sets, by the names as the server of the test writes them. */
    static Map<String, String> said(com.sun.net.httpserver.Headers all) {
        Map<String, String> own = new TreeMap<>();
        all.forEach((name, values) -> {
            if (!List.of("Host", "Connection", "Content-length", "Cache-control", "Pragma").contains(name)) own.put(name, String.join(",", values));
        });
        return own;
    }

    /** What the server knows a report by. Its own tests have these headers as a sample: a new or another one goes to the server first. */
    @Test void theHeadersOfAReport(@TempDir File keys) throws Exception {
        SSLContext ctx = OwnTls.context(keys);
        File dir = Files.createTempDirectory("reporthead").toFile();
        List<Map<String, String>> seen = Collections.synchronizedList(new ArrayList<>());
        com.sun.net.httpserver.HttpsServer srv = com.sun.net.httpserver.HttpsServer.create(new java.net.InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        srv.setHttpsConfigurator(new com.sun.net.httpserver.HttpsConfigurator(ctx));
        srv.createContext("/lumen/v1/report", ex -> {
            seen.add(said(ex.getRequestHeaders()));
            ex.getRequestBody().readAllBytes();
            byte[] answer = "{\"code\":\"LR-HEAD01\"}".getBytes(java.nio.charset.StandardCharsets.UTF_8);
            ex.sendResponseHeaders(201, answer.length);
            ex.getResponseBody().write(answer);
            ex.close();
        });
        srv.start();
        SSLSocketFactory old = HttpsURLConnection.getDefaultSSLSocketFactory();
        try {
            HttpsURLConnection.setDefaultSSLSocketFactory(ctx.getSocketFactory());
            String code = new ReportUploader(() -> false).upload("https://localhost:" + srv.getAddress().getPort() + "/lumen/v1/report", file(dir, "r.zip", 4),
                    "0123456789abcdef01234567", "1.0.10-beta9", "g0111", ReportKind.CRASH, (s, n) -> true, 60_000);
            check("LR-HEAD01".equals(code), "the code of the server: " + code);
            // while the statistics are on the projector is known by its unit. A serial that comes there by mistake stays here
            for (String unit : new String[] {"c0de", "CZW1234567MK"}) {
                new ReportUploader(() -> false, unit).send(List.of("https://localhost:" + srv.getAddress().getPort() + "/lumen/v1/report"), file(dir, "r.zip", 4),
                        "0123456789abcdef01234567", "1.0.10-beta9", "g0111", ReportKind.CRASH, (s, n) -> true);
            }
        } finally {
            HttpsURLConnection.setDefaultSSLSocketFactory(old);
            srv.stop(0);
            deleteTree(dir);
        }
        Map<String, String> plain = Map.of("Content-type", "application/zip", "Accept", "application/json",
                "User-agent", "Lumen-OS-Report/2", "X-lumen-report", "1", "X-lumen-install", "0123456789abcdef01234567", "X-lumen-version", "1.0.10-beta9",
                "X-lumen-model", "g0111", "X-lumen-kind", "crash"), withUnit = new TreeMap<>(plain);
        withUnit.put("X-lumen-unit", "c0de");
        assertWithMessage("the headers of a report").that(seen).containsExactly(plain, withUnit, plain).inOrder();
    }

    @Test void theAnswerAndTheHeaders() {
        check("LR-7K2Q".equals(ReportUploader.parseCode("{\"code\":\"LR-7K2Q\",\"expires\":\"2026-11-07T00:00:00Z\"}")), "code parsed");
        check("LR-UPRDT4".equals(ReportUploader.parseCode("{ \"code\" : \"LR-UPRDT4\" }")), "6-char code parsed");
        check(ReportUploader.parseCode("{\"error\":\"rate_limited\"}") == null, "no code in an error");
        check(ReportUploader.parseCode("{\"code\":\"<script>\"}") == null, "odd code refused");
        check(ReportUploader.parseCode(null) == null, "null body");
        check(ReportUploader.failureFor(429) == ReportFailure.RATE_LIMITED, "429 = rate limited");
        check(ReportUploader.failureFor(503) == ReportFailure.SERVER, "503 = server");
        check(ReportUploader.failureFor(413) == ReportFailure.REJECTED, "413 = rejected");
        check("1.0.1".equals(ReportUploader.headerVersion("1.0.1")), "version kept");
        check("unknown".equals(ReportUploader.headerVersion(" ")), "empty version");
        check("1.0.1_beta_".equals(ReportUploader.headerVersion("1.0.1 beta)")), "version sanitized");
        check(ReportUploader.headerVersion("x".repeat(40)).length() == 32, "version capped at 32");
        check("g0111".equals(ReportUploader.headerModel("g0111")), "model kept");
        check("unknown".equals(ReportUploader.headerModel("G0111")) && "unknown".equals(ReportUploader.headerModel(""))
                && "unknown".equals(ReportUploader.headerModel("a;b")) && "unknown".equals(ReportUploader.headerModel(null)),
                "odd model = unknown");
    }

    private static File file(File dir, String name, int bytes) throws Exception {
        File f = new File(dir, name);
        Files.write(f.toPath(), new byte[bytes]);
        return f;
    }

    private static void deleteTree(File f) {
        File[] fs = f.listFiles();
        if (fs != null) for (File x : fs) deleteTree(x);
        f.delete();
    }
}
