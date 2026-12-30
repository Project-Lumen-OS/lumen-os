// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import org.lumen.areas.Bin;
import org.lumen.areas.Board;

/**
 * Google services of an installed system that keeps them on its data ({@link GoogleKind#LATER}), the root side of {@link GoogleActivity}. They are an ext4 in one file, for the kernel takes no
 * folder of the data partition for an overlay (release/ota/image/lumen_gapps_addon.sh, "In a file"). Nothing here writes a partition or a table, so the worst that can come of it is a start without
 * them. The file is made under another name and gets its own only when each file in it has the digest of the list of the image and all of it is on the disk: cut off before that, nothing has
 * changed, and what lies there is thrown away by the next try or behind the next start. From the next start on lumen_gapps_addon.sh mounts it and lays it over the system.
 *
 * While the system runs with the file nobody touches it. So "off" is a mark, and lumen_gapps_rights.sh takes the file away behind a start without it.
 */
final class GoogleFile {
    static final String AT = "/data/lumen/gapps.img", STATE = "/data/lumen/gapps_state";
    /** the user has switched them off */
    static final String UNWANTED = STATE + "/unwanted";
    /** what the reader leaves after starts that did not complete: its mark, and its count of them */
    static final String OFF = STATE + "/off", COUNT = STATE + "/count";
    /** "&lt;sha256 of the file&gt; &lt;sha256 of its MANIFEST&gt;": what was made, and of which list */
    static final String WHOLE = STATE + "/whole";
    /** what stays free for the rest of the projector */
    static final long MARGIN = 256L << 20;
    private static final String FRESH = AT + ".new", MANIFEST = "MANIFEST";
    /** an ext4 needs about a megabyte for itself (seen with mke2fs 1.46.6 of the image), and the folders a block each */
    private static final long BLOCK = 4096, MORE_BLOCKS = 1024;

    /** what a computer cannot do in a test ({@link LoopDrive}) */
    interface Drive {
        /** the folder of an empty ext4 of so many blocks of 4096 bytes, which lies in this file */
        File open(File image, long blocks) throws IOException;

        /** The file has everything, and nobody holds it any more. Also after an open that failed. */
        void close() throws IOException;
    }

    interface Progress { void at(long done, long total); }

    private final Board d;
    private final Google.Zip zip;
    private final Drive drive;

    GoogleFile(Board d, Google.Zip zip, Drive drive) { this.d = d; this.zip = zip; this.drive = drive; }

    /** The file is what was made of the list of this image. */
    boolean isWhole() {
        try {
            return new String(d.readFile(WHOLE), StandardCharsets.US_ASCII).trim().equals(record(d.file(AT)));
        } catch (IOException e) {
            return false;
        }
    }

    private String record(File image) throws IOException { return Bin.sha256Of(image) + ' ' + Bin.hex(Bin.sha256(Google.manifest(zip))); }

    /** A file that is not whole is of no use, and its space is needed. Never while the system runs with it. */
    void drop() throws IOException { for (String path : new String[] {WHOLE, AT, FRESH}) delete(path); }

    /** null = the file is there; {@link Fetch#SPACE} with the numbers, or why not */
    String put(File download, Progress progress) throws IOException {
        String why = Google.checkZip(download, zip);
        if (why != null) return why;
        delete(FRESH);
        long free = d.free("/data"), blocks = MORE_BLOCKS;
        if (free < zip.room()) return Fetch.SPACE + CheckText.needs(zip.room(), free);
        for (Google.Entry e : zip.files) blocks += (e.size + BLOCK - 1) / BLOCK;
        File image = fresh(d.file(FRESH));
        try {
            File at = drive.open(image, blocks);
            why = unpack(download, at, progress);
            if (why == null) write(new File(at, MANIFEST), Google.manifest(zip));
        } catch (IOException e) {
            delete(FRESH);
            throw e;
        } finally {
            drive.close();
        }
        if (why != null) {
            delete(FRESH);
            return why;
        }
        try (RandomAccessFile all = new RandomAccessFile(image, "rw")) { all.getFD().sync(); }
        write(d.file(WHOLE), (record(image) + '\n').getBytes(StandardCharsets.US_ASCII));
        if (!image.renameTo(d.file(AT))) throw new IOException("the file did not get its name");
        d.sync();
        return null;
    }

    private String unpack(File download, File at, Progress progress) throws IOException {
        long done = 0, total = 0;
        for (Google.Entry e : zip.files) total += e.size;
        try (ZipFile from = new ZipFile(download)) {
            for (Google.Entry e : zip.files) {
                String why = unpack(from, e, new File(at, e.path));
                if (why != null) return why;
                progress.at(done += e.size, total);
            }
        }
        return null;
    }

    private static String unpack(ZipFile from, Google.Entry e, File to) throws IOException {
        ZipEntry member = from.getEntry("system/" + e.path);
        if (member == null) return "the Google services package has no " + e.path;
        MessageDigest md = Bin.sha256();
        long size = 0;
        try (InputStream in = from.getInputStream(member); FileOutputStream out = new FileOutputStream(fresh(to))) {
            byte[] b = new byte[1 << 20];
            for (int n; (n = in.read(b)) > 0; size += n) {
                if (size + n > e.size) return e.path + " is longer than the list says";
                md.update(b, 0, n);
                out.write(b, 0, n);
            }
        }
        open(to, false);
        return size == e.size && Bin.hex(md.digest()).equals(e.sha256) ? null : e.path + " is not the file of the list";
    }

    /** From the next start on: {@code on} takes away what keeps the reader from the file, and off is a mark for it. */
    void want(boolean on) throws IOException {
        if (on) for (String mark : new String[] {UNWANTED, OFF, COUNT}) delete(mark);
        else write(d.file(UNWANTED), "by the user\n".getBytes(StandardCharsets.US_ASCII));
        d.sync();
    }

    private void delete(String path) throws IOException { Files.deleteIfExists(d.file(path).toPath()); }

    private static void write(File to, byte[] bytes) throws IOException {
        try (FileOutputStream out = new FileOutputStream(fresh(to))) {
            out.write(bytes);
            out.getFD().sync();
        }
        open(to, false);
    }

    /** a file whose folders are there, for everybody to read: through the overlay the apps see these rights as those of the system */
    private static File fresh(File f) throws IOException {
        File folder = f.getParentFile();
        if (folder.isDirectory()) return f;
        fresh(folder);
        if (!folder.mkdir()) throw new IOException("cannot create " + folder);
        open(folder, true);
        return f;
    }

    /** 0755 for a folder and 0644 for a file, whatever the umask of the service is */
    private static void open(File f, boolean folder) {
        f.setWritable(false, false);
        f.setWritable(true, true);
        f.setReadable(true, false);
        f.setExecutable(folder, false);
    }
}
