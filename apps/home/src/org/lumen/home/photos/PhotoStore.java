// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.photos;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The screensaver photos saved on this projector: one folder in Home's own storage (files/photos for the Photos
 * screensaver, files/gallery for the Gallery), the copies and their {@link PhotoIndex}. Nothing else reads it and nothing leaves it; {@link #clear} removes every copy. A copy is
 * written to a .part file first and renamed when complete, so a cut power never leaves half a photo in the slideshow.
 * At most {@code max} photos, each at most {@code maxBytes}. Thread safe. Plain Java (host test PhotosTest).
 */
final class PhotoStore {
    /** The photos a projector keeps: enough for a long slideshow, small on the disk (about 0.5 MB each). */
    static final int MAX = 200;
    /** One saved copy at most (a 2K JPEG is far below). */
    static final long MAX_BYTES = 12L << 20;

    private final File dir;
    private final int max;
    private final long maxBytes;
    private List<PhotoIndex.Entry> entries;

    PhotoStore(File dir) {
        this(dir, MAX, MAX_BYTES);
    }

    PhotoStore(File dir, int max, long maxBytes) {
        this.dir = dir;
        this.max = max;
        this.maxBytes = maxBytes;
        File[] parts = dir.listFiles((d, n) -> n.endsWith(".part"));
        if (parts != null) for (File p : parts) p.delete();      // left by a run that was cut off
    }

    /** The list to change. One that cannot be read now does not begin anew: the next write would take all photos of the user away. */
    private List<PhotoIndex.Entry> known() throws IOException {
        if (entries == null) {
            File f = new File(dir, PhotoIndex.FILE);
            entries = PhotoIndex.parse(f.exists() ? new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8) : null);
        }
        return entries;
    }

    /** The list to look at. */
    private List<PhotoIndex.Entry> entries() {
        try {
            return known();
        } catch (IOException e) {
            return Collections.emptyList();                   // read again at the next look
        }
    }

    /** The saved photos whose copy is there. */
    synchronized List<PhotoIndex.Entry> list() {
        List<PhotoIndex.Entry> out = new ArrayList<>();
        for (PhotoIndex.Entry e : entries()) if (file(e).isFile()) out.add(e);
        return out;
    }

    synchronized int count() {
        return list().size();
    }

    synchronized boolean room() {
        return count() < max;
    }

    synchronized int roomLeft() {
        return Math.max(0, max - count());
    }

    synchronized boolean has(String source, String id) {
        for (PhotoIndex.Entry e : entries()) if (e.source.equals(source) && e.id.equals(id) && file(e).isFile()) return true;
        return false;
    }

    File file(PhotoIndex.Entry e) {
        return new File(dir, e.file);
    }

    /**
     * Saves one photo read from {@code in} (closed here). Returns null when it is already saved; throws when the store
     * is full, the answer is empty or too big, or the disk fails (nothing is kept then).
     */
    PhotoIndex.Entry save(String source, String id, long taken, InputStream in) throws IOException {
        return save(source, id, taken, "", "", "", in);
    }

    /** {@link #save(String, String, long, InputStream)} with what the Gallery shows under the photo. */
    PhotoIndex.Entry save(String source, String id, long taken, String place, String author, String licence, InputStream in)
            throws IOException {
        try (InputStream src = in) {
            synchronized (this) {
                known();                                      // a list that cannot be read may name this photo already
                if (has(source, id)) return null;
                if (!room()) throw new IOException("full");
            }
            String name = PhotoIndex.fileFor(source, id);
            if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("no folder " + dir);
            File part = new File(dir, name + ".part"), dst = new File(dir, name);
            long n = 0;
            try (FileOutputStream out = new FileOutputStream(part)) {
                byte[] buf = new byte[64 * 1024];
                for (int r; (r = src.read(buf)) > 0; ) {
                    n += r;
                    if (n > maxBytes) throw new IOException("too big");
                    out.write(buf, 0, r);
                }
                out.getFD().sync();
            } catch (IOException e) {
                part.delete();
                throw e;
            }
            if (n == 0) {
                part.delete();
                throw new IOException("empty");
            }
            synchronized (this) {
                if (!part.renameTo(dst)) {
                    part.delete();
                    throw new IOException("rename");
                }
                PhotoIndex.Entry e = new PhotoIndex.Entry(source, id, name, taken, place, author, licence);
                try {
                    List<PhotoIndex.Entry> l = known();
                    l.removeIf(x -> x.file.equals(name));
                    l.add(e);
                    write();
                } catch (IOException x) {
                    entries = null;                           // as the disk has it
                    dst.delete();
                    throw x;
                }
                return e;
            }
        }
    }

    /** Lets the {@code n} oldest saved photos go (the Gallery's daily turn); entries without their copy go too. */
    synchronized void dropOldest(int n) throws IOException {
        List<PhotoIndex.Entry> l = known();
        int gone = 0;
        while (gone < n && !l.isEmpty()) {
            PhotoIndex.Entry e = l.remove(0);
            File f = file(e);
            if (f.isFile()) gone++;
            f.delete();
        }
        write();
    }

    /** Removes every saved photo and the index. What the disk does not let go is still counted. */
    synchronized void clear() {
        File[] all = dir.listFiles();
        if (all != null) for (File f : all) f.delete();
        entries = null;
    }

    private void write() throws IOException {
        File tmp = new File(dir, PhotoIndex.FILE + ".part"), f = new File(dir, PhotoIndex.FILE);
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(PhotoIndex.format(entries).getBytes(StandardCharsets.UTF_8));
            out.getFD().sync();                               // an empty index would lose all photos of the user at once
        }
        if (!tmp.renameTo(f)) {
            tmp.delete();
            throw new IOException("index");
        }
    }
}
