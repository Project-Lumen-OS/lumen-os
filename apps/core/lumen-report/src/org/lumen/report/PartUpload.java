// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.report;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A zip sent in parts (POST &lt;report address&gt;/part, README.md "Where the reports go"), each part on a connection
 * of its own, LANES parts on their way at once, LANES_CHOKED on a choked network (there each small part waits mostly
 * for its own TLS handshake, so more of them at once carry more: about 2.5 MB a minute with 4 on a Russian home line). Networks in Russia freeze every connection to a Cloudflare address
 * after about 20 KB: there only parts of PART bytes arrive (the TLS handshake plus one part stays under that), so a
 * dump of about 100 MB is some 8500 parts. Elsewhere and on a direct report address parts of PART_BIG bytes go
 * through. An upload starts with PART_BIG and drops to PART for good at the first part that gets no answer (choked()
 * tells the caller, who keeps it with the upload id). Each part carries the offset, the size and the sha256 of the
 * whole zip; the server keeps the byte ranges it has in any order and answers with how much is complete from the
 * start. A part that failed is sent again (TRIES times, waiting longer each time), and an upload that stopped (no
 * network, the app closed, the projector off) goes on where it stopped: the first request asks the server what it has
 * (X-Lumen-Query, the server keeps an unfinished upload a day). Addresses are tried in order like
 * ReportUploader.uploadAny (each address of the list in turn). Used by Lumen Installer for the stock system
 * info (kind dump). Plain Java.
 */
public final class PartUpload {
    /** a part that passes a choked network: with its TLS handshake under about 20 KB */
    public static final int PART = 12 * 1024;
    /** a part where nothing is choked */
    public static final int PART_BIG = 512 * 1024;
    /** parts on their way at once, each on its own connection */
    static final int LANES = 4;
    /** the same once the network is choked (the report server takes 12 parts at once and 16 connections per sender) */
    static final int LANES_CHOKED = 8;
    /** sends of one part before the address counts as failed */
    static final int TRIES = 6;
    /** one part: this much plus a millisecond per 32 bytes, then its connection is cut */
    static long partDeadlineMs = 20_000;
    private static final Pattern HAVE = Pattern.compile("\"have\"\\s*:\\s*(\\d{1,12})");
    private static final Pattern NO_UPLOAD = Pattern.compile("\"error\"\\s*:\\s*\"no upload\"");

    /** @return false to stop (canceled) */
    public interface Progress {
        boolean onSent(long sent, long total);
    }

    /** Why it did not arrive; retry: a later try may work (network, limits, server), else the server refused it. */
    public static final class Failed extends IOException {
        public final boolean retry;
        /** the switch "No contact with Lumen servers" stopped it: nothing more was sent, the zip may be kept */
        public final boolean noContact;

        Failed(ReportUploader.UploadException e) {
            super(e.getMessage(), e);
            retry = e.failure.retry();
            noContact = e.failure == ReportFailure.NO_CONTACT;
        }
    }

    private final String installId, version, model, kind;
    /** the X-Lumen-Unit header of a dump ("" for none): package-visible for the host test */
    final String unit;
    private final boolean localHttp;
    /** the switch "No contact with Lumen servers", asked in post(), before every request (the state query, each part,
     *  each retry); a switch that cannot be read counts as on */
    private final BooleanSupplier noContact;
    long retryDelayMs = 1500;
    /** the requests on their way */
    private final Set<ReportUploader.Post> posts = Collections.synchronizedSet(new HashSet<>());
    private volatile boolean choked;
    private volatile boolean aborted;

    /**
     * installId: the random report id of the sender (16 to 64 lowercase hex); version and model as the server takes
     * them (cut to its formats); kind: a report kind (dump); unit: only for a dump, the projector's unit (lumen-privacy
     * UnitId: 4 hex digits of scrypt of the serial, never the serial), "" for none. localHttp: tests may use
     * http://127.0.0.1.
     */
    public PartUpload(String installId, String version, String model, String kind, String unit, boolean localHttp) {
        this(installId, version, model, kind, unit, localHttp, () -> false);
    }

    /** the same, with the switch "No contact with Lumen servers": while it is on no request is made (a part on its way is cut) */
    public PartUpload(String installId, String version, String model, String kind, String unit, boolean localHttp,
            BooleanSupplier noContact) {
        this.noContact = noContact;
        this.installId = installId;
        this.version = version;
        this.model = model;
        this.kind = kind;
        this.unit = unit == null || !unit.matches("[0-9a-f]{4}") ? "" : unit;
        this.localHttp = localHttp;
    }

    /** Any thread: stops the running parts at once. */
    public void abort() {
        aborted = true;
        cutAll();
    }

    private void cutAll() {
        synchronized (posts) {
            for (ReportUploader.Post p : posts) p.cut();
        }
    }

    /** true once this upload found a choked network and went on with parts of PART bytes */
    public boolean choked() {
        return choked;
    }

    /**
     * Worker thread: sends the zip to the first address that takes it and returns the report code. startChoked: an
     * earlier run of this upload already found a choked network (parts of PART bytes from the start).
     */
    public String send(List<String> reportUrls, File zip, String uploadId, boolean startChoked, Progress p) throws IOException {
        String sha = sha256(zip);
        choked = startChoked;
        try {
            return ReportUploader.uploadAny(reportUrls, noContact, u -> new Run(u + "/part", zip, sha, uploadId, p).go());
        } catch (ReportUploader.UploadException e) {
            throw new Failed(e);
        }
    }

    /** the same with a fresh upload: parts of PART_BIG first */
    public String send(List<String> reportUrls, File zip, String uploadId, Progress p) throws IOException {
        return send(reportUrls, zip, uploadId, false, p);
    }

    /** A piece of the zip on its way or still to go. */
    private static final class Part {
        final long offset, length;
        int tries;

        Part(long offset, long length, int tries) {
            this.offset = offset;
            this.length = length;
            this.tries = tries;
        }
    }

    /** One address: the query, then LANES threads that take the next part until the server gives the code. */
    private final class Run {
        final String url, sha, uploadId;
        final File zip;
        final Progress progress;
        final long total;
        final ArrayDeque<Part> again = new ArrayDeque<>();
        final List<Thread> lanes = Collections.synchronizedList(new ArrayList<>());
        long cursor, base, acked;
        int busy;
        String code;
        IOException fatal;

        Run(String url, File zip, String sha, String uploadId, Progress progress) {
            this.url = url;
            this.zip = zip;
            this.sha = sha;
            this.uploadId = uploadId;
            this.progress = progress;
            this.total = zip.length();
        }

        String go() throws IOException {
            boolean ok = url.startsWith("https://") || (localHttp && url.startsWith("http://127.0.0.1:"));
            if (!ok) throw new ReportUploader.UploadException(ReportFailure.REJECTED, "no https url");
            if (total <= 0) throw new ReportUploader.UploadException(ReportFailure.REJECTED, "empty zip");
            Answer q = post(url, null, 0, total, sha, uploadId);
            if (q.code != null) return q.code;
            base = cursor = Math.max(0, Math.min(q.have, total));
            grow();
            for (int i = 0; i < lanes.size(); i++) {   // a lane may add lanes when it finds the network choked
                Thread t = lanes.get(i);
                try {
                    t.join();
                } catch (InterruptedException e) {
                    abort();
                    Thread.currentThread().interrupt();
                    throw new ReportUploader.UploadException(ReportFailure.NETWORK, "interrupted");
                }
            }
            if (fatal != null) throw fatal;
            if (code != null) return code;
            throw new ReportUploader.UploadException(ReportFailure.SERVER, "no code at the end");
        }

        /** starts lanes up to LANES, or LANES_CHOKED once the network is choked */
        private void grow() {
            synchronized (lanes) {
                for (int i = lanes.size(); i < (choked ? LANES_CHOKED : LANES); i++) {
                    Thread t = new Thread(this::lane, "lumen-part-" + i);
                    t.setDaemon(true);
                    lanes.add(t);
                    t.start();
                }
            }
        }

        /** the next part to send, null when there is none now and none will come */
        private synchronized Part take() throws InterruptedException {
            while (true) {
                if (code != null || fatal != null) return null;
                if (aborted) {
                    fatal = new CanceledException();
                    notifyAll();
                    return null;
                }
                Part w = again.poll();
                if (w == null && cursor < total) {
                    long n = Math.min(choked ? PART : PART_BIG, total - cursor);
                    w = new Part(cursor, n, 0);
                    cursor += n;
                }
                if (w != null) {
                    busy++;
                    return w;
                }
                if (busy == 0) return askAgain() ? take() : null;
                wait(1000);
            }
        }

        /** every part was sent and none gave the code (its answer was lost): the server says what it still needs */
        private boolean askAgain() {
            try {
                Answer a = post(url, null, 0, total, sha, uploadId);
                if (a.code != null) { code = a.code; return false; }
                if (a.have >= total) throw new ReportUploader.UploadException(ReportFailure.SERVER, a.status, "complete but no code");
                cursor = base = Math.max(0, a.have);
                acked = 0;
                return true;
            } catch (IOException e) {
                fatal = e;
                return false;
            }
        }

        private void lane() {
            try {
                for (Part w; (w = take()) != null; ) send(w);
            } catch (InterruptedException e) {
                synchronized (this) { if (fatal == null) fatal = new ReportUploader.UploadException(ReportFailure.NETWORK, "interrupted"); notifyAll(); }
            }
        }

        private void send(Part w) throws InterruptedException {
            Answer a = null;
            ReportUploader.UploadException err = null;
            try {
                byte[] part = new byte[(int) w.length];
                try (RandomAccessFile f = new RandomAccessFile(zip, "r")) {
                    f.seek(w.offset);
                    f.readFully(part);
                }
                a = post(url, part, w.offset, total, sha, uploadId);
            } catch (ReportUploader.UploadException e) {
                err = e;
            } catch (IOException e) {
                err = new ReportUploader.UploadException(ReportFailure.REJECTED, "zip: " + e.getMessage());
            }
            long wait = 0;
            synchronized (this) {
                busy--;
                // over already: a slower part of a finished or failed upload, its answer does not matter
                if (code == null && fatal == null) {
                    if (a != null) arrived(w, a);
                    else wait = failed(w, err);
                }
                notifyAll();
            }
            if (wait > 0) Thread.sleep(wait);
        }

        private void arrived(Part w, Answer a) {
            if (a.code != null) {
                code = a.code;
                cutAll();   // the other parts on their way are not needed any more
            } else if (a.status == 409) {
                // the server keeps too many separate pieces: everything from what it has complete again
                again.clear();
                cursor = base = Math.max(0, Math.min(a.have, total));
                acked = 0;
            } else {
                acked += w.length;
                long sent = Math.min(total, Math.max(base + acked, a.have));
                if (!progress.onSent(sent, total)) fatal = new CanceledException();
            }
        }

        /** The part did not arrive; the pause before this lane goes on. */
        private long failed(Part w, ReportUploader.UploadException e) {
            boolean large = w.length > PART;
            if (e.failure != ReportFailure.NETWORK && e.failure != ReportFailure.SERVER) {
                fatal = e;
            } else if (large && !choked) {
                // no answer to a large part: a network that freezes a connection after a few KB, small parts from now on
                choked = true;
                split(w);
                grow();
            } else if (++w.tries >= TRIES) {
                fatal = e;
            } else {
                if (large) split(w);   // already choked: the rest of a large part goes in small ones
                else again.addFirst(w);
                return Math.min(30_000L, retryDelayMs * w.tries);
            }
            return 0;
        }

        private void split(Part w) {
            long end = w.offset + w.length;
            for (long o = w.offset; o < end; o += PART) again.add(new Part(o, Math.min(PART, end - o), w.tries));
        }
    }

    static final class Answer {
        int status;
        long have = -1;
        String code;
    }

    /**
     * One part (null: the state query) on a new connection, cut after its deadline: the one place every request of an upload goes
     * through, the state query, each part, each retry, the last query.
     */
    Answer post(String url, byte[] part, long off, long total, String sha, String uploadId) throws IOException {
        ReportUploader.allowed(noContact);
        int len = part == null ? 0 : part.length;
        ReportUploader.Post p = new ReportUploader.Post(url, "application/octet-stream", installId, version, model, kind);
        if (!unit.isEmpty()) p.header("X-Lumen-Unit", unit);
        p.header("X-Lumen-Upload", uploadId);
        p.header("X-Lumen-Offset", String.valueOf(off));
        p.header("X-Lumen-Total", String.valueOf(total));
        p.header("X-Lumen-Sha256", sha);
        if (part == null) p.header("X-Lumen-Query", "1");
        posts.add(p);
        ReportUploader.Answer said;
        try {
            said = p.send(len, out -> { if (part != null) out.write(part); }, partDeadlineMs + len / 32);
        } finally {
            posts.remove(p);
        }
        Answer a = new Answer();
        a.status = said.status;
        if (a.status == 200 || a.status == 201) {
            a.code = ReportUploader.code(said);
        } else if (a.status == 202 || a.status == 409) {
            Matcher m = HAVE.matcher(said.body);
            if (!m.find()) throw new ReportUploader.UploadException(ReportFailure.SERVER, a.status, "no have in answer");
            a.have = Long.parseLong(m.group(1));
            if (a.have > total) throw new ReportUploader.UploadException(ReportFailure.SERVER, a.status, "odd answer");
        } else if (a.status == 404 && part == null && NO_UPLOAD.matcher(said.body).find()) {
            a.have = 0;   // the server has no such upload yet (or dropped it): from the start
        } else {
            throw new ReportUploader.UploadException(ReportUploader.failureFor(a.status), a.status, "HTTP " + a.status);
        }
        return a;
    }

    /** the sha256 of a file, lowercase hex */
    public static String sha256(File f) throws IOException {
        try (InputStream in = new FileInputStream(f)) {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] b = new byte[64 * 1024];
            int n;
            while ((n = in.read(b)) > 0) md.update(b, 0, n);
            StringBuilder s = new StringBuilder();
            for (byte x : md.digest()) s.append(String.format("%02x", x & 0xff));
            return s.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
    }
}
