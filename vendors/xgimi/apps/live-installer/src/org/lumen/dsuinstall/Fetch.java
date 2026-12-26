// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import org.lumen.download.HttpError;
import org.lumen.download.HttpRequest;
import org.lumen.download.ParallelDownload;
import org.lumen.privacy.LumenServers;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.ToLongFunction;

/**
 * The app's download of the Google services package (the MindTheGapps zip named by the image's own allow-list,
 * from its official URL), into the app's files folder: google/&lt;name&gt;. It goes over the shared download of every
 * Lumen app (apps/core/lumen-download): 4 to 8 range connections at once, because providers shape GitHub per
 * connection, every range kept after a cut, a cancel or a restart (&lt;name&gt;.part and its .state), the signed CDN
 * link renewed when it expires, a slow last range taken over by an idle connection. A connection that sends nothing
 * for {@link Net#readMs} is dropped and its range goes on over a new one; a round without any data for the tuning's
 * stall time starts again with a fresh link after a pause, until {@link Net#rounds} rounds in a row brought nothing.
 * A server file of another size than the allow-list's is refused before any byte is kept. The whole file is checked
 * against the sha256, and only then gets the marker &lt;name&gt;.sha256. A file that fails the check is deleted. The
 * root side checks the file again before it uses it (Google.checkZip), so this is for the user (a clear message
 * early), not the safety line. Pure Java (host tests with a local server).
 */
public final class Fetch {
    public interface Progress {
        void at(long done, long total);

        boolean cancelled();
    }

    /** results of {@link #get} besides null (= ready) */
    public static final String CANCELLED = "cancelled", BAD = "bad", NET = "net", SPACE = "space";
    /** why a download to a Lumen server did not start (the switch "No contact with Lumen servers") */
    static final String NO_CONTACT = "no contact with Lumen servers";

    /** the free bytes beside a file (the tests say how many there are) */
    static volatile ToLongFunction<File> free = File::getUsableSpace;

    /**
     * What the user's yes needs in the /data of the trial: the rest of the download and the add-on that the check then makes of it, with something
     * left over for the check itself. Asked before the first byte, not when the disk is full.
     */
    static long needs(Google.Zip z, long have) {
        long n = z.size - have + (128L << 20);
        for (Google.Entry f : z.files) n += f.size;
        return n;
    }

    /** How the download meets the network (the tests take a faster one). */
    static final class Net {
        final ParallelDownload.Tuning tuning;
        final int connectMs, readMs, rounds;
        final long pauseMs;

        Net(ParallelDownload.Tuning tuning, int connectMs, int readMs, int rounds, long pauseMs) {
            this.tuning = tuning;
            this.connectMs = connectMs;
            this.readMs = readMs;
            this.rounds = rounds;
            this.pauseMs = pauseMs;
        }

        /** 4 to 8 connections, ranges of 2 MB at least, no data at all for 30 s ends a round; a connection silent for
         *  20 s is dropped; 5 rounds in a row without a new byte = failed, pauses of 4, 8, 16, 32 s between them. */
        static final Net DEFAULT = new Net(new ParallelDownload.Tuning(4, 8, 2L << 20, 4000, 2000, 30000), 20000, 20000, 5, 2000);
    }

    /** where the download's own lines go (logcat on the projector) */
    static Consumer<String> log = s -> System.out.println("LumenDsuInstall google: " + s);

    private Fetch() {}

    static File folder(File filesDir) { return new File(filesDir, "google"); }

    /** The zip is already there and checked (exact size and the marker with its sha256). */
    public static boolean ready(Google.Zip z, File filesDir) {
        File d = folder(filesDir), f = new File(d, z.name), m = new File(d, z.name + ".sha256");
        if (!f.isFile() || f.length() != z.size || !m.isFile()) return false;
        try {
            return new String(Files.readAllBytes(m.toPath()), StandardCharsets.US_ASCII).trim().equals(z.sha256);
        } catch (IOException e) {
            return false;
        }
    }

    static boolean allowedUrl(String u) {
        if (u == null) return false;
        if (u.startsWith("https://")) return true;
        return "1".equals(System.getProperty("lumen.test.http")) && u.startsWith("http://127.0.0.1:");
    }

    /** "No contact with Lumen servers" (lumen-privacy NoContact, set by the screen that starts a download): no request
     *  to a Lumen server (LumenServers) while it is on; the engine itself never reads Android settings. */
    static volatile BooleanSupplier noContact = () -> false;

    static boolean cut(String u) { return !LumenServers.allowed(u, noContact.getAsBoolean()); }

    /**
     * Download (or finish) the zip. null = ready; NET + ": why", SPACE + what is missing ({@link CheckText#room}), BAD (deleted, start again), CANCELLED (kept). One at a time: they write
     * the same file, so one that begins waits for the end of one that was cancelled.
     */
    public static synchronized String get(Google.Zip z, File filesDir, Progress p) { return get(z, filesDir, p, Net.DEFAULT); }

    static String get(Google.Zip z, File filesDir, Progress p, Net net) {
        if (ready(z, filesDir)) return null;
        if (!allowedUrl(z.url)) return NET + ": not an https address";
        if (cut(z.url)) return NET + ": " + NO_CONTACT;
        File d = folder(filesDir);
        if (!d.isDirectory() && !d.mkdirs()) return NET + ": cannot create " + d;
        File f = new File(d, z.name), m = new File(d, z.name + ".sha256"), part = ParallelDownload.part(f);
        m.delete();
        if (f.length() != z.size) f.delete();          // under its own name only a whole file (it is checked below)
        // the .part of the older one-connection download (no ranges file): its bytes go on as one missing range
        if (part.isFile() && !ParallelDownload.state(f).isFile() && !(part.length() < z.size && part.renameTo(f))) part.delete();
        long need = needs(z, ParallelDownload.have(f, z.size)), there = free.applyAsLong(d);
        if (there < need) return SPACE + CheckText.needs(need, there);
        ParallelDownload dl = new ParallelDownload(opener(net), r -> {
            Thread t = new Thread(r, "google-download");
            t.setDaemon(true);
            return t;
        }, net.tuning, log);
        String last = "";
        for (int idle = 0; ; ) {
            long before = ParallelDownload.have(f, z.size);
            try {
                dl.run(z.url, f, z.size, z.sha256, (done, total, speed) -> {
                    if (p != null) p.at(done, total);
                    return p == null || !p.cancelled();
                });
                break;
            } catch (HttpRequest.Stopped e) {
                return CANCELLED;
            } catch (HttpRequest.Refused e) {                 // an address the switch or the scheme refuses: no round again
                return NET + ": " + e.getMessage();
            } catch (HttpError e) {
                if (e.code / 100 == 4 && e.code != 408 && e.code != 429) return NET + ": " + e.getMessage();  // gone, refused
                last = e.getMessage();
            } catch (IOException e) {
                if (String.valueOf(e.getMessage()).startsWith("server has ")) {     // another file than the allow-list's
                    ParallelDownload.discard(f);
                    return BAD;
                }
                last = String.valueOf(e.getMessage());
            }
            idle = ParallelDownload.have(f, z.size) > before ? 0 : idle + 1;
            if (idle >= net.rounds) return NET + ": " + last;
            log.accept("download: again in a moment (" + last + ")");
            if (!pause(net.pauseMs << Math.min(idle, 4), p)) return CANCELLED;
        }
        if (f.length() != z.size) return NET + ": the download ended early";
        try {
            MessageDigest md = Bin.sha256();
            try (InputStream in = Files.newInputStream(f.toPath())) {
                byte[] buf = new byte[1 << 16];
                for (int k; (k = in.read(buf)) > 0; ) md.update(buf, 0, k);
            }
            if (!Bin.hex(md.digest()).equals(z.sha256)) { ParallelDownload.discard(f); return BAD; }
            try (FileOutputStream o = new FileOutputStream(m)) { o.write((z.sha256 + "\n").getBytes(StandardCharsets.US_ASCII)); }
            f.setReadable(true, false);
            return null;
        } catch (IOException e) {
            return NET + ": " + e.getMessage();
        }
    }

    /** false = cancelled during the pause */
    private static boolean pause(long ms, Progress p) {
        for (long end = System.nanoTime() / 1_000_000L + ms; System.nanoTime() / 1_000_000L < end; ) {
            if (p != null && p.cancelled()) return false;
            try {
                Thread.sleep(100);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return p == null || !p.cancelled();
    }

    /**
     * HTTPS only (plain http to 127.0.0.1 in the tests); a silent connection ends after readMs. Redirects are never
     * left to the JDK: HttpRequest.request follows them by hand and asks {@link HttpRequest.Opener#allowed} (the scheme and
     * the switch "No contact with Lumen servers") before EVERY connection, the first address and each hop.
     */
    static HttpRequest.Opener opener(Net net) {
        return new HttpRequest.Opener() {
            @Override public HttpURLConnection open(String url) throws IOException {
                if (!allowedUrl(url)) throw new IOException("not an https address");
                if (cut(url)) throw new IOException(NO_CONTACT);
                HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
                c.setInstanceFollowRedirects(false);
                c.setConnectTimeout(net.connectMs);
                c.setReadTimeout(net.readMs);
                c.setUseCaches(false);
                c.setRequestProperty("User-Agent", "LumenDsuInstall");
                c.setRequestProperty("Accept-Encoding", "identity");
                return c;
            }

            @Override public boolean allowed(URL u) { return allowedUrl(u.toString()) && !cut(u.toString()); }
        };
    }
}
