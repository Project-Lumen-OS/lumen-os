// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.report;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.Socket;
import java.net.SocketException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLSocketFactory;

import org.lumen.privacy.OneConnection;

/**
 * One HTTPS POST of the report zip to the report server (ReportUrl). Sends only the zip and its headers: the format
 * version, the random install id of the reports (not the serial, not the statistics id), the Lumen OS version, the
 * model codename, why the report was made, and while the statistics are on the unit of the projector (UnitId, never the serial). No redirects are followed (a redirect could leave https). The server
 * answers {"code":"LR-1A2B3C", ...}. One upload is cut after deadlineMs: a connection that freezes half way (networks
 * in Russia do that to every Cloudflare address after about 20 KB) then fails in seconds, and uploadAny tries the
 * next address. Plain Java.
 */
final class ReportUploader {
    static final class UploadException extends IOException {
        final ReportFailure failure;
        /** The HTTP status of the answer, 0 when there was none. */
        final int status;

        UploadException(ReportFailure f, String msg) {
            this(f, 0, msg);
        }

        UploadException(ReportFailure f, int status, String msg) {
            super(msg);
            failure = f;
            this.status = status;
        }
    }

    interface Progress {
        /** @return false to stop (canceled) */
        boolean onSent(long sent, long total);
    }

    /** One upload to one address (uploadAny). */
    interface Attempt {
        String to(String url) throws IOException;
    }

    private static final Pattern CODE = Pattern.compile("\"code\"\\s*:\\s*\"(LR-[0-9A-Z]{4,8})\"");

    /** the switch "No contact with Lumen servers" (true = on), asked before every address and every request of this upload;
     *  never a constant: a caller that passes () -> false sends after the switch went on */
    private final BooleanSupplier noContact;
    private volatile Post post;
    private volatile PartUpload parts;
    private volatile boolean aborted;

    /** The unit of the projector, "" for none. */
    private final String unit;

    ReportUploader(BooleanSupplier noContact) {
        this(noContact, "");
    }

    /** {@code unit}: with which projector the server counts the reports of this upload, "" for none. */
    ReportUploader(BooleanSupplier noContact, String unit) {
        this.noContact = noContact;
        this.unit = unit;
    }

    /** Before every address and every request: nothing goes out while the switch is on; a switch that cannot be read counts as on. */
    static void allowed(BooleanSupplier noContact) throws UploadException {
        boolean on;
        try {
            on = noContact.getAsBoolean();
        } catch (RuntimeException e) {
            on = true;
        }
        if (on) throw new UploadException(ReportFailure.NO_CONTACT, "no contact with Lumen servers");
    }

    /** Any thread: ends a running upload (the worker then sees an IOException), and what comes after it on this object. */
    void abort() {
        aborted = true;
        PartUpload pu = parts;
        if (pu != null) pu.abort();
        Post p = post;
        if (p != null) p.cut();
    }

    /** What the server says: its status and the start of the body. */
    static final class Answer {
        final int status;
        final String body;

        Answer(int status, String body) {
            this.status = status;
            this.body = body;
        }
    }

    /** What a request sends. */
    interface Body {
        void to(OutputStream out) throws IOException;
    }

    /** One POST to a report address, on a connection of its own that ends with its deadline or with {@link #cut}. */
    static final class Post {
        private static final int BODY_MAX = 4096;
        private final HttpURLConnection c;
        private final CutSockets sockets = new CutSockets(new OneConnection(HttpsURLConnection.getDefaultSSLSocketFactory()));
        private volatile boolean late;

        /** {@code type}: what is sent; the others: the sender as the server takes it. */
        Post(String url, String type, String installId, String version, String model, String kind) throws UploadException {
            try {
                c = (HttpURLConnection) URI.create(url).toURL().openConnection();
            } catch (IOException | IllegalArgumentException e) {
                throw new UploadException(ReportFailure.REJECTED, "bad url: " + e);
            }
            if (c instanceof HttpsURLConnection) ((HttpsURLConnection) c).setSSLSocketFactory(sockets);
            header("Connection", "close");
            header("Content-Type", type);
            header("Accept", "application/json");
            header("User-Agent", "Lumen-OS-Report/2");
            header("X-Lumen-Report", "1");
            header("X-Lumen-Install", installId);
            header("X-Lumen-Version", headerVersion(version));
            header("X-Lumen-Model", headerModel(model));
            header("X-Lumen-Kind", kind);
        }

        void header(String name, String value) { c.setRequestProperty(name, value); }

        /** The unit (UnitId: 4 hex digits). Anything else is no unit, and the server would refuse the report for it. */
        void unit(String unit) { if (unit != null && unit.matches("[0-9a-f]{4}")) header("X-Lumen-Unit", unit); }

        /**
         * Any thread. The sockets go first: a write that hangs on a frozen network ignores a polite close (the JDK's SSL
         * close waits for the writer's lock).
         */
        void cut() {
            sockets.cut();
            c.disconnect();
        }

        /** Sends {@code length} bytes of {@code body}; no answer at all is a failure of the network. */
        Answer send(long length, Body body, long deadlineMs) throws IOException {
            Thread guard = new Thread(() -> {
                try {
                    Thread.sleep(deadlineMs);
                } catch (InterruptedException e) {
                    return;
                }
                late = true;
                cut();
            }, "lumen-report-deadline");
            guard.setDaemon(true);
            guard.start();
            try {
                c.setInstanceFollowRedirects(false);
                c.setConnectTimeout(15_000);
                c.setReadTimeout((int) Math.min(deadlineMs + 5_000, 60_000));      // the deadline speaks first
                c.setUseCaches(false);
                c.setDoOutput(true);
                c.setRequestMethod("POST");
                c.setFixedLengthStreamingMode(length);
                try (OutputStream out = c.getOutputStream()) {
                    body.to(out);
                }
                int status = c.getResponseCode();
                return new Answer(status, read(status));
            } catch (UploadException | CanceledException e) {
                throw e;
            } catch (IOException e) {
                throw new UploadException(ReportFailure.NETWORK, late ? "no answer within " + deadlineMs + " ms"
                        : e.getClass().getSimpleName() + ": " + e.getMessage());
            } finally {
                guard.interrupt();
                c.disconnect();
            }
        }

        private String read(int status) {
            try (InputStream in = status >= 400 ? c.getErrorStream() : c.getInputStream()) {
                if (in == null) return "";
                byte[] b = new byte[BODY_MAX];
                int n, len = 0;
                while (len < b.length && (n = in.read(b, len, b.length - len)) > 0) len += n;
                return new String(b, 0, len, StandardCharsets.UTF_8);
            } catch (IOException e) {
                return "";
            }
        }
    }

    /** The default TLS sockets, remembered per upload so abort() can close them hard (linger 0) from any thread. */
    static final class CutSockets extends SSLSocketFactory {
        private final SSLSocketFactory d;
        private final List<Socket> made = new ArrayList<>();
        private boolean closed;

        CutSockets(SSLSocketFactory d) {
            this.d = d;
        }

        private Socket keep(Socket s) throws IOException {
            synchronized (this) {
                if (!closed) {
                    made.add(s);
                    return s;
                }
            }
            s.close();
            throw new SocketException("upload aborted");
        }

        void cut() {
            List<Socket> all;
            synchronized (this) {
                closed = true;
                all = new ArrayList<>(made);
            }
            for (Socket s : all) {
                try {
                    s.setSoLinger(true, 0);
                } catch (IOException | RuntimeException e) {
                    // closed already, or closed politely just below
                }
                try {
                    s.close();
                } catch (IOException | RuntimeException e) {
                    // closed already
                }
            }
        }

        @Override public Socket createSocket(Socket s, String host, int port, boolean autoClose) throws IOException {
            keep(s);
            return keep(d.createSocket(s, host, port, autoClose));
        }
        @Override public Socket createSocket() throws IOException { return keep(d.createSocket()); }
        @Override public Socket createSocket(String h, int p) throws IOException { return keep(d.createSocket(h, p)); }
        @Override public Socket createSocket(String h, int p, InetAddress la, int lp) throws IOException {
            return keep(d.createSocket(h, p, la, lp));
        }
        @Override public Socket createSocket(InetAddress h, int p) throws IOException { return keep(d.createSocket(h, p)); }
        @Override public Socket createSocket(InetAddress h, int p, InetAddress la, int lp) throws IOException {
            return keep(d.createSocket(h, p, la, lp));
        }
        @Override public String[] getDefaultCipherSuites() { return d.getDefaultCipherSuites(); }
        @Override public String[] getSupportedCipherSuites() { return d.getSupportedCipherSuites(); }
    }

    /**
     * Tries the addresses in order and returns the first report code. The next address gets its turn when this one
     * may be the only problem (tryNext); a judgement of the report itself ends it at once; the switch "No contact with
     * Lumen servers" going on ends it before the next address. When every address failed,
     * the first failure that a later try may fix wins (the report stays queued), else the last one.
     */
    static String uploadAny(List<String> urls, BooleanSupplier noContact, Attempt a) throws IOException {
        UploadException keep = null, last = null;
        for (String u : urls) {
            // the switch is asked before every address, not once per queue: it may have gone on during the last answer
            allowed(noContact);
            try {
                return a.to(u);
            } catch (UploadException e) {
                if (!tryNext(e)) throw e;
                last = e;
                if (keep == null && e.failure.retry()) keep = e;
            }
        }
        if (keep != null) throw keep;
        if (last != null) throw last;
        throw new UploadException(ReportFailure.REJECTED, "no address");
    }

    /**
     * True when another address may do better: no answer (network, a frozen connection), a server failure, or an
     * answer that is not our report server's (3xx, 404, 405, 200 without a code). 400, 411, 413 and 415 judge the
     * report and 429 the sender: the same on every address.
     */
    static boolean tryNext(UploadException e) {
        int s = e.status;
        return e.failure == ReportFailure.NETWORK || e.failure == ReportFailure.SERVER || s == 404 || s == 405
                || (s >= 300 && s < 400);
    }

    /** The largest zip sent in one request; the server takes 5 MiB in one. */
    static final long SINGLE_MAX = 5_000_000L;

    /**
     * Worker thread: the zip to the first address that takes it, a big one in parts. {@link #abort} ends it, also between two
     * addresses. Returns the report code.
     */
    String send(List<String> urls, File zip, String installId, String version, String model, ReportKind kind, Progress p)
            throws IOException {
        if (big(zip)) return parts(urls, zip, installId, version, model, kind, p);
        return uploadAny(urls, noContact, u -> upload(u, zip, installId, version, model, kind, p));
    }

    /** True for a zip that goes in parts (a report with the kept starts of the persistent log). */
    static boolean big(File zip) {
        return zip.length() > SINGLE_MAX;
    }

    /** The upload id of a zip: the start of its sha256, so every later try of the same zip resumes the same upload. */
    static String uploadId(File zip) throws IOException {
        return PartUpload.sha256(zip).substring(0, 32);
    }

    /**
     * Worker thread: a big zip in parts (PartUpload) to the first address that takes it; it goes on where an earlier
     * try of the same zip stopped (the server keeps an unfinished upload a day). Returns the report code; failures as
     * UploadException like upload().
     */
    String parts(List<String> urls, File zip, String installId, String version, String model, ReportKind kind,
                 Progress p) throws IOException {
        return parts(urls, zip, installId, version, model, kind, p, false);
    }

    /** localHttp: host tests may use http://127.0.0.1 */
    String parts(List<String> urls, File zip, String installId, String version, String model, ReportKind kind,
                 Progress p, boolean localHttp) throws IOException {
        PartUpload pu = new PartUpload(installId, version, model, kind.wire, unit, localHttp, noContact);
        parts = pu;
        try {
            if (aborted) throw new CanceledException();
            return pu.send(urls, zip, uploadId(zip), p::onSent);
        } catch (PartUpload.Failed e) {
            if (e.getCause() instanceof UploadException) throw (UploadException) e.getCause();
            throw new UploadException(e.retry ? ReportFailure.NETWORK : ReportFailure.REJECTED, e.getMessage());
        } finally {
            parts = null;
        }
    }

    /** The longest one upload may take: 30 seconds plus 16 KB a second of the zip. */
    static long deadlineMs(long bytes) {
        return 30_000L + bytes / 16;
    }

    /** Worker thread. Returns the report code. */
    String upload(String url, File zip, String installId, String version, String model, ReportKind kind, Progress p)
            throws IOException {
        return upload(url, zip, installId, version, model, kind, p, deadlineMs(zip.length()));
    }

    String upload(String url, File zip, String installId, String version, String model, ReportKind kind, Progress p,
            long deadlineMs) throws IOException {
        if (url == null || !url.startsWith("https://")) throw new UploadException(ReportFailure.REJECTED, "no https url");
        allowed(noContact);
        Post one = new Post(url, "application/zip", installId, version, model, kind.wire);
        one.unit(unit);
        post = one;
        Answer a;
        try {
            if (aborted) throw new CanceledException();
            long total = zip.length();
            a = one.send(total, out -> {
                try (InputStream in = new FileInputStream(zip)) {
                    byte[] b = new byte[16 * 1024];
                    long sent = 0;
                    int n;
                    while ((n = in.read(b)) > 0) {
                        out.write(b, 0, n);
                        sent += n;
                        if (!p.onSent(sent, total)) throw new CanceledException();
                    }
                }
            }, deadlineMs);
        } finally {
            post = null;
        }
        if (a.status != 200 && a.status != 201) throw new UploadException(failureFor(a.status), a.status, "HTTP " + a.status);
        return code(a);
    }

    /** The report code of an answer that took the report. */
    static String code(Answer a) throws UploadException {
        String code = parseCode(a.body);
        if (code == null) throw new UploadException(ReportFailure.SERVER, a.status, "no code in answer");
        return code;
    }

    static ReportFailure failureFor(int status) {
        if (status == 429) return ReportFailure.RATE_LIMITED;
        if (status >= 500) return ReportFailure.SERVER;
        return ReportFailure.REJECTED;                         // 400, 404, 405, 411, 413, 415, 3xx
    }

    /**
     * The version header within what the server accepts ([0-9A-Za-z._+-]{1,32}): an
     * odd ro.lumen.version must not turn every report into a 400.
     */
    static String headerVersion(String v) {
        if (v == null || v.trim().isEmpty()) return "unknown";
        String s = v.trim().replaceAll("[^0-9A-Za-z._+-]", "_");
        return s.length() > 32 ? s.substring(0, 32) : s;
    }

    /** The model codename within what the server accepts ([a-z0-9_]{1,32}), else "unknown". */
    static String headerModel(String m) {
        return m != null && m.matches("[a-z0-9_]{1,32}") ? m : "unknown";
    }

    /** The report code of the server's JSON answer, or null. */
    static String parseCode(String body) {
        if (body == null) return null;
        Matcher m = CODE.matcher(body);
        return m.find() ? m.group(1) : null;
    }
}
