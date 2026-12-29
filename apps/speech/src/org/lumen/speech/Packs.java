// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.speech;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.function.IntPredicate;

import org.lumen.download.HttpRequest;
import org.lumen.download.ParallelDownload;

/**
 * The packs of the languages on the disk of the app. A pack counts only when every file of it has the SHA-256 that {@link Pack} says: then a
 * mark is written, last, with the names of what it is for. A download that was cut goes on where it stopped. Plain Java.
 */
final class Packs {
    /** What went wrong, in words for the user's card. */
    static final class Trouble extends IOException {
        enum Kind { NETWORK, ROOM, WRONG_FILE, STOPPED }

        final Kind kind;

        Trouble(Kind kind, String why, Throwable cause) {
            super(why, cause);
            this.kind = kind;
        }
    }

    private static final String MARK = "ready";
    /** So much stays free beside a pack: Android needs it to work. */
    static final long SPARE = 200L << 20;

    private final File root;
    private final HttpRequest.Opener net;

    /** {@code net}: how the app connects, and to whom it may. */
    Packs(File root, HttpRequest.Opener net) {
        this.root = root;
        this.net = net;
    }

    File directory(Pack pack) { return new File(root, pack.id()); }

    /** All of it is there, as it was checked. */
    boolean ready(Pack pack) {
        File dir = directory(pack);
        try {
            if (!new String(Files.readAllBytes(new File(dir, MARK).toPath()), StandardCharsets.UTF_8).equals(pack.fingerprint())) return false;
        } catch (IOException e) {
            return false;
        }
        for (Pack.Part p : pack.parts()) if (new File(dir, p.name()).length() != p.size()) return false;
        return true;
    }

    /** Brings what is missing; {@code goesOn} hears the per cent and answers false to stop. Not on the main thread. */
    void bring(Pack pack, IntPredicate goesOn) throws Trouble {
        File dir = directory(pack);
        if (!dir.isDirectory() && !dir.mkdirs()) throw new Trouble(Trouble.Kind.ROOM, "no directory " + dir, null);
        if (dir.getUsableSpace() < needed(pack)) throw new Trouble(Trouble.Kind.ROOM, "too little room", null);
        long before = 0;
        for (Pack.Part p : pack.parts()) {
            final long done = before;
            fetch(pack, p, new File(dir, p.name()), bytes -> goesOn.test((int) ((done + bytes) * 100 / pack.size())));
            before += p.size();
        }
        try {
            mark(dir, pack.fingerprint());
        } catch (IOException e) {
            throw new Trouble(Trouble.Kind.ROOM, "the mark", e);
        }
    }

    /** The free room without which nothing is begun. */
    long needed(Pack pack) {
        long bytes = pack.size() + SPARE;
        for (Pack.Part p : pack.parts()) bytes -= ParallelDownload.have(new File(directory(pack), p.name()), p.size());
        return bytes;
    }

    private interface Bytes {
        boolean goesOn(long bytes);
    }

    private void fetch(Pack pack, Pack.Part p, File to, Bytes told) throws Trouble {
        if (!right(p, to)) {
            Trouble last = null;
            for (String address : pack.addresses(p)) {
                try {
                    fetch(address, p, to, told);
                    last = null;
                    break;
                } catch (Trouble e) {
                    if (e.kind == Trouble.Kind.STOPPED) throw e;
                    last = e;                                          // the next place may have it
                }
            }
            if (last != null) throw last;
        }
        if (!told.goesOn(p.size())) throw new Trouble(Trouble.Kind.STOPPED, "stopped", null);
    }

    private static boolean right(Pack.Part p, File f) {
        try {
            return f.length() == p.size() && sha256(f).equals(p.sha256());
        } catch (IOException e) {
            return false;
        }
    }

    private void fetch(String address, Pack.Part p, File to, Bytes told) throws Trouble {
        if (to.length() == p.size()) ParallelDownload.discard(to);
        boolean[] stopped = {false};
        try {
            new ParallelDownload(net, r -> new Thread(r, "speech-download"), ParallelDownload.Tuning.DEFAULT, m -> { })
                    .run(address, to, p.size(), p.sha256(), (bytes, total, speed) -> !(stopped[0] = !told.goesOn(bytes)));
        } catch (IOException e) {
            throw new Trouble(stopped[0] ? Trouble.Kind.STOPPED : Trouble.Kind.NETWORK, p.name() + ": " + e.getMessage(), e);
        }
        if (right(p, to)) return;
        ParallelDownload.discard(to);
        throw new Trouble(Trouble.Kind.WRONG_FILE, p.name() + " is not the file that it has to be", null);
    }

    /** The mark is on the disk under its own name only when it is whole. */
    private static void mark(File dir, String text) throws IOException {
        File part = new File(dir, MARK + ".part");
        try (FileOutputStream out = new FileOutputStream(part)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
            out.getFD().sync();
        }
        if (!part.renameTo(new File(dir, MARK))) throw new IOException("no mark in " + dir);
    }

    void delete(Pack pack) {
        File dir = directory(pack);
        new File(dir, MARK).delete();                                  // first: half a pack is none
        File[] all = dir.listFiles();
        if (all != null) for (File f : all) f.delete();
        dir.delete();
    }

    static String sha256(File f) throws IOException {
        try (InputStream in = new FileInputStream(f)) {
            MessageDigest d = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[1 << 16];
            for (int n; (n = in.read(buffer)) > 0; ) d.update(buffer, 0, n);
            return HexFormat.of().formatHex(d.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
    }
}
