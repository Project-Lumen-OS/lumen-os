// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.report;

import static com.google.common.truth.Truth.assertWithMessage;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;

/** A big report in parts: over a network that chokes, with failures, resumed, canceled, and with the switch No contact. */
final class PartUploadTest {
    /** Another upload each time: 32 hexadecimal digits, as ReportUploader takes them from the file. */
    private static String newUploadId() { return UUID.randomUUID().toString().replace("-", ""); }

    private static void check(boolean ok, String what) {
        assertWithMessage(what).that(ok).isTrue();
    }

    /** A local part server that answers as the real one (README.md): parts in any order (the byte ranges it has),
     *  202 with the complete start, 201 with the code at the end and again for a later part, the state query (404 for
     *  an upload it does not have). choke: a part over 20000 bytes gets no answer, as a Russian network does with a
     *  Cloudflare address; fail: the calls answered 503 once or dropped without an answer. */
    private static final class PartServer {
        final java.util.Map<String, byte[]> data = new java.util.concurrent.ConcurrentHashMap<>();
        final java.util.Map<String, java.util.TreeMap<Long, Long>> ranges = new java.util.concurrent.ConcurrentHashMap<>();
        final java.util.List<String> seen = java.util.Collections.synchronizedList(new java.util.ArrayList<>());
        final java.util.Set<Integer> fail503 = new java.util.HashSet<>(), drop = new java.util.HashSet<>();
        final java.util.concurrent.atomic.AtomicInteger calls = new java.util.concurrent.atomic.AtomicInteger();
        volatile boolean choke;
        /** parts on their way at once (each waits slowMs here, so lanes overlap) */
        final java.util.concurrent.atomic.AtomicInteger inFlight = new java.util.concurrent.atomic.AtomicInteger(),
                maxInFlight = new java.util.concurrent.atomic.AtomicInteger();
        volatile int slowMs;
        final com.sun.net.httpserver.HttpServer srv;

        PartServer() throws IOException {
            srv = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
            srv.setExecutor(java.util.concurrent.Executors.newFixedThreadPool(8));
            srv.createContext("/lumen/v1/report/part", ex -> {
                int n = calls.incrementAndGet();
                com.sun.net.httpserver.Headers h = ex.getRequestHeaders();
                String up = h.getFirst("X-Lumen-Upload");
                long off = Long.parseLong(h.getFirst("X-Lumen-Offset")), total = Long.parseLong(h.getFirst("X-Lumen-Total"));
                byte[] body = ex.getRequestBody().readAllBytes();
                maxInFlight.accumulateAndGet(inFlight.incrementAndGet(), Math::max);
                if (slowMs > 0) try { Thread.sleep(slowMs); } catch (InterruptedException ie) { Thread.currentThread().interrupt(); }
                inFlight.decrementAndGet();
                boolean query = "1".equals(h.getFirst("X-Lumen-Query"));
                seen.add((query ? "q" : off + ":" + body.length) + ":" + h.getFirst("X-Lumen-Kind") + ":" + h.getFirst("X-Lumen-Unit")
                        + ":" + h.getFirst("Connection") + ":" + h.getFirst("X-Lumen-Model"));
                int code;
                String ans;
                synchronized (this) {
                    if ((choke && body.length > 20000) || drop.remove(n)) { ex.close(); return; }
                    java.util.TreeMap<Long, Long> r = ranges.get(up);
                    if (fail503.remove(n)) { code = 503; ans = "{}"; }
                    else if (r != null && r.isEmpty()) { code = 200; ans = "{\"code\":\"LR-PART01\"}"; }
                    else if (query && r == null) { code = 404; ans = "{\"error\":\"no upload\"}"; }
                    else {
                        if (r == null) { r = new java.util.TreeMap<>(); ranges.put(up, r); data.put(up, new byte[(int) total]); }
                        if (!query) {
                            System.arraycopy(body, 0, data.get(up), (int) off, body.length);
                            long a = off, b = off + body.length;
                            java.util.Map.Entry<Long, Long> lo = r.floorEntry(a);
                            if (lo != null && lo.getValue() >= a) { a = lo.getKey(); b = Math.max(b, lo.getValue()); r.remove(lo.getKey()); }
                            for (java.util.Map.Entry<Long, Long> e; (e = r.ceilingEntry(a)) != null && e.getKey() <= b; ) { b = Math.max(b, e.getValue()); r.remove(e.getKey()); }
                            r.put(a, b);
                        }
                        long have = r.containsKey(0L) ? r.get(0L) : 0;
                        if (have == total) { r.clear(); code = 201; ans = "{\"code\":\"LR-PART01\"}"; }
                        else { code = 202; ans = "{\"have\":" + have + "}"; }
                    }
                }
                byte[] b = ans.getBytes(java.nio.charset.StandardCharsets.UTF_8);
                ex.sendResponseHeaders(code, b.length);
                ex.getResponseBody().write(b);
                ex.close();
            });
            srv.start();
        }

        String url() { return "http://127.0.0.1:" + srv.getAddress().getPort() + "/lumen/v1/report"; }
    }

    /** What the server knows a part by. Its own tests have these headers as a sample: a new or another one goes to the server first. */
    @Test void theHeadersOfAPart() throws Exception {
        java.io.File zip = java.io.File.createTempFile("lumen_part", ".zip");
        java.nio.file.Files.write(zip.toPath(), new byte[] {'P', 'K', 3, 4});
        java.util.List<java.util.Map<String, String>> seen = java.util.Collections.synchronizedList(new java.util.ArrayList<>());
        com.sun.net.httpserver.HttpServer srv = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        srv.createContext("/report/part", ex -> {
            seen.add(UploadTest.said(ex.getRequestHeaders()));
            boolean query = ex.getRequestHeaders().containsKey("X-Lumen-Query");
            ex.getRequestBody().readAllBytes();
            byte[] answer = (query ? "{\"error\":\"no upload\"}" : "{\"code\":\"LR-PART01\"}").getBytes(java.nio.charset.StandardCharsets.UTF_8);
            ex.sendResponseHeaders(query ? 404 : 201, answer.length);
            ex.getResponseBody().write(answer);
            ex.close();
        });
        srv.start();
        try {
            String code = new PartUpload("0123456789abcdef01234567", "1.0.10-beta9", "g0111", "dump", "c0de", true).send(
                    java.util.Arrays.asList("http://127.0.0.1:" + srv.getAddress().getPort() + "/report"), zip, "9".repeat(32), (s, t) -> true);
            check(code.equals("LR-PART01"), "the code of the server: " + code);
        } finally {
            srv.stop(0);
            zip.delete();
        }
        java.util.Map<String, String> part = new java.util.TreeMap<>(java.util.Map.of("Content-type", "application/octet-stream", "Accept", "application/json",
                "User-agent", "Lumen-OS-Report/2", "X-lumen-report", "1", "X-lumen-install", "0123456789abcdef01234567", "X-lumen-version", "1.0.10-beta9",
                "X-lumen-model", "g0111", "X-lumen-kind", "dump", "X-lumen-unit", "c0de"));
        part.putAll(java.util.Map.of("X-lumen-upload", "9".repeat(32), "X-lumen-offset", "0", "X-lumen-total", "4", "X-lumen-sha256", PK));
        java.util.Map<String, String> query = new java.util.TreeMap<>(part);
        query.put("X-lumen-query", "1");
        assertWithMessage("the question what the server has, and the part").that(seen).containsExactly(query, part).inOrder();
    }

    /** SHA-256 of the four bytes that a zip begins with. */
    private static final String PK = "8dcc7e601606217f3b754766511182a916b17e9a26a94c9d887104eba92e9bb2";

    @Test void everyWay() throws Exception {
        java.io.File zip = java.io.File.createTempFile("lumen_parts", ".zip");
        byte[] data = new byte[PartUpload.PART_BIG * 2 + PartUpload.PART * 5 + 777];
        new java.util.Random(5).nextBytes(data);
        java.nio.file.Files.write(zip.toPath(), data);
        long oldDeadline = PartUpload.partDeadlineMs;
        PartUpload.partDeadlineMs = 2000;
        PartServer ps = new PartServer();
        try {
            // a report with the kept starts (over SINGLE_MAX) goes in parts, kind manual, upload id from the zip
            java.io.File rep = java.io.File.createTempFile("lumen_bigreport", ".zip");
            byte[] rd = new byte[(int) ReportUploader.SINGLE_MAX + 4096];
            new java.util.Random(9).nextBytes(rd);
            java.nio.file.Files.write(rep.toPath(), rd);
            check(ReportUploader.big(rep) && !ReportUploader.big(zip), "parts: a zip over SINGLE_MAX is big, a small one not");
            String rid = ReportUploader.uploadId(rep);
            check(rid.matches("[0-9a-f]{32}") && rid.equals(ReportUploader.uploadId(rep)), "parts: the upload id comes from the zip (a retry resumes)");
            String rc = new ReportUploader(() -> false).parts(java.util.Arrays.asList(ps.url()), rep, "0123456789abcdef01234567", "1.1.0",
                    "g0082", ReportKind.MANUAL, (s, t) -> true, true);
            check("LR-PART01".equals(rc) && java.util.Arrays.equals(ps.data.get(rid), rd), "parts: a big manual report arrives whole: " + rc);
            boolean manualKind = false;
            for (String s : new java.util.ArrayList<>(ps.seen)) if (!s.startsWith("q") && s.split(":")[2].equals("manual")) manualKind = true;
            check(manualKind, "parts: the part requests carry kind manual");
            rep.delete();
            ps.seen.clear();
            // a choked network: the first large part gets no answer, the rest goes in small parts, several at once
            ps.choke = true;
            ps.slowMs = 30;
            ps.fail503.add(3);
            ps.drop.add(6);
            PartUpload u = new PartUpload("0123456789abcdef01234567", "6.17.12 (beta)", "g0111", "dump", "3751", true);
            u.retryDelayMs = 1;
            long[] last = {0};
            String up = newUploadId();
            String code = u.send(java.util.Arrays.asList(ps.url()), zip, up, false, (s, t) -> { synchronized (last) { last[0] = Math.max(last[0], s); } return true; });
            check("LR-PART01".equals(code), "parts: the code of the last answer: " + code);
            check(java.util.Arrays.equals(ps.data.get(up), data), "parts: the server got the whole zip");
            check(u.choked(), "parts: the choke was found and remembered");
            boolean small = true, heads = true;
            int big = 0;
            for (String s : new java.util.ArrayList<>(ps.seen)) {
                String[] f = s.split(":");
                if (!f[0].equals("q")) {
                    int n = Integer.parseInt(f[1]);
                    if (n > PartUpload.PART) big++;
                    heads &= f[2].equals("dump") && f[3].equals("3751") && f[4].equals("close") && f[5].equals("g0111");
                }
            }
            check(big >= 1 && big <= PartUpload.LANES && heads, "parts: at most one large try per lane, then small parts; kind, unit, model and Connection: close on every part: " + big);
            check(last[0] >= data.length - PartUpload.PART * (PartUpload.LANES_CHOKED + 1), "parts: progress near the end: " + last[0]);
            check(ps.maxInFlight.get() > PartUpload.LANES && ps.maxInFlight.get() <= PartUpload.LANES_CHOKED,
                    "parts: more lanes once the choke was found: " + ps.maxInFlight.get());
            // the next run of a choked upload starts small, and nothing large is tried again
            ps.seen.clear();
            String up2 = newUploadId();
            PartUpload u2 = new PartUpload("0123456789abcdef01234567", "1", "g0111", "dump", "", true);
            ps.maxInFlight.set(0);
            check("LR-PART01".equals(u2.send(java.util.Arrays.asList(ps.url()), zip, up2, true, (s, t) -> true)), "parts: started small");
            check(ps.maxInFlight.get() > PartUpload.LANES && ps.maxInFlight.get() <= PartUpload.LANES_CHOKED,
                    "parts: a choked upload starts with LANES_CHOKED lanes: " + ps.maxInFlight.get());
            for (String s : new java.util.ArrayList<>(ps.seen)) small &= s.startsWith("q") || Integer.parseInt(s.split(":")[1]) <= PartUpload.PART;
            check(small, "parts: a choked upload never tries a large part again");
            // no choke: large parts, few calls, at most LANES at once
            ps.choke = false;
            ps.maxInFlight.set(0);
            ps.seen.clear();
            String up3 = newUploadId();
            PartUpload u3 = new PartUpload("0123456789abcdef01234567", "1", "g0111", "dump", "", true);
            check("LR-PART01".equals(u3.send(java.util.Arrays.asList(ps.url()), zip, up3, (s, t) -> true)) && !u3.choked()
                    && ps.seen.size() <= 1 + 3 + PartUpload.LANES && ps.maxInFlight.get() <= PartUpload.LANES,
                    "parts: large parts where nothing is choked: " + ps.seen.size() + " " + ps.maxInFlight.get());
            ps.slowMs = 0;
            // resume: the server already has the first part of an upload, the next run sends only the rest
            String up4 = newUploadId();
            PartUpload first = new PartUpload("0123456789abcdef01234567", "1", "g0111", "dump", "", true);
            check(first.post(ps.url() + "/part", java.util.Arrays.copyOf(data, PartUpload.PART_BIG), 0, data.length,
                    PartUpload.sha256(zip), up4).have == PartUpload.PART_BIG, "parts: one part stored");
            ps.seen.clear();
            check("LR-PART01".equals(new PartUpload("0123456789abcdef01234567", "1", "g0111", "dump", "", true)
                    .send(java.util.Arrays.asList(ps.url()), zip, up4, (s, t) -> true)), "parts: resumed");
            boolean rest = ps.seen.get(0).startsWith("q");
            for (String s : ps.seen.subList(1, ps.seen.size())) rest &= Long.parseLong(s.split(":")[0]) >= PartUpload.PART_BIG;
            check(rest && java.util.Arrays.equals(ps.data.get(up4), data), "parts: the query first, then only what the server lacks: " + ps.seen);
            // a finished upload: the query answers with its code, nothing is sent again
            ps.seen.clear();
            check("LR-PART01".equals(new PartUpload("0123456789abcdef01234567", "1", "g0111", "dump", "", true)
                    .send(java.util.Arrays.asList(ps.url()), zip, up4, (s, t) -> true)) && ps.seen.size() == 1, "parts: finished already: " + ps.seen);
            // canceled from the progress: stops, an IOException. One part more than there are lanes, so the progress is asked before the last one is
            // on its way. With fewer all are, and the answer to the last can come first: then the upload is complete, and there is nothing to cancel
            java.io.File longer = java.io.File.createTempFile("lumen_longer", ".zip");
            try {
                java.nio.file.Files.write(longer.toPath(), new byte[PartUpload.PART_BIG * (PartUpload.LANES + 1)]);
                new PartUpload("0123456789abcdef01234567", "1", "g0111", "dump", "", true)
                        .send(java.util.Arrays.asList(ps.url()), longer, newUploadId(), (s, t) -> false);
                check(false, "parts: cancel stops");
            } catch (CanceledException e) {
                check(true, "parts: cancel stops");
            } finally {
                longer.delete();
            }
            // "No contact with Lumen servers" turned on during an upload: post() asks the switch, the one place every request goes
            // through (the state query, each part, each retry), so the server gets exactly the requests made before the switch
            for (int allow = 0; allow <= 3; allow++) {
                ps.seen.clear();
                java.util.concurrent.atomic.AtomicInteger asked = new java.util.concurrent.atomic.AtomicInteger();
                int n = allow;
                PartUpload g = new PartUpload("0123456789abcdef01234567", "1", "g0111", "dump", "", true, () -> asked.incrementAndGet() > n + 1);   // the first ask is uploadAny's check before the address
                try {
                    g.send(java.util.Arrays.asList(ps.url()), zip, newUploadId(), (s, t) -> true);
                    check(false, "parts: the switch went on after " + allow + " requests, the upload goes on");
                } catch (PartUpload.Failed e) {
                    check(e.noContact && !e.retry, "parts: the switch after " + allow + " requests: noContact, not a failure to retry: " + e);
                }
                check(ps.seen.size() == allow, "parts: the switch went on after " + allow + " requests, the server got " + ps.seen.size() + ": " + ps.seen);
            }
            ps.seen.clear();
            try {
                new PartUpload("0123456789abcdef01234567", "1", "g0111", "dump", "", true, () -> { throw new IllegalStateException("unreadable"); })
                        .send(java.util.Arrays.asList(ps.url()), zip, newUploadId(), (s, t) -> true);
                check(false, "parts: a switch that cannot be read counts as on");
            } catch (PartUpload.Failed e) {
                check(e.noContact && ps.seen.isEmpty(), "parts: a switch that cannot be read counts as on: " + ps.seen);
            }
            // only the unit (4 hex digits) ever goes in the header: a serial passed by mistake is dropped
            for (String notUnit : new String[] {"CZW1234567MK", "bad serial!", "37512", "ZZZZ", null}) {
                check(new PartUpload("0123456789abcdef01234567", "1", "g0111", "dump", notUnit, true).unit.isEmpty(),
                        "parts: no X-Lumen-Unit for " + notUnit);
            }
            check(new PartUpload("0123456789abcdef01234567", "1", "g0111", "dump", "c0de", true).unit.equals("c0de"), "parts: the unit");
            PartUpload bad = new PartUpload("0123456789abcdef01234567", "1", "G0111!", "dump", "bad serial!", false);
            try {
                bad.send(java.util.Arrays.asList(ps.url()), zip, newUploadId(), (s, t) -> true);
                check(false, "parts: plain http refused without localHttp");
            } catch (PartUpload.Failed e) {
                check(!e.retry, "parts: plain http refused without localHttp, not retried");
            }
            check(PropFilter.denied("ro.serialno") && PropFilter.denied("ro.boot.wifimac") && PropFilter.denied("android_id")
                    && !PropFilter.denied("ro.build.fingerprint") && !PropFilter.denied("ro.vendor.xgimi.product.name"),
                    "PropFilter.denied: serial, address, ids out, build keys in");
            check(!ReportKind.DUMP.automatic() && ReportKind.of("dump") == ReportKind.DUMP, "kind dump: not automatic");
            check(ReportUrl.choose("", "https://direct.example:8446/lumen/v1/report https://second.example/lumen/v1/report")
                    .equals(java.util.Arrays.asList("https://direct.example:8446/lumen/v1/report", "https://second.example/lumen/v1/report")),
                    "addresses: in the order given");
        } finally {
            PartUpload.partDeadlineMs = oldDeadline;
            ps.srv.stop(0);
            zip.delete();
        }
    }
}
