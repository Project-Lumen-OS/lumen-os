// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import org.lumen.areas.Bin;
import org.lumen.areas.Board;

/**
 * Google services of an installed system that keeps them in a folder on its data ({@link GoogleKind#LATER}), the root side of {@link GoogleActivity}. It writes no partition and no table, so
 * the worst that can come of it is a start without them. The folder is made beside its place and gets its name only when each file has the digest of the list of the image and all of it is on
 * the disk: cut off before that, nothing has changed, and what lies there is thrown away by the next try or the next start. From the next start on lumen_gapps_addon.sh
 * (release/ota/image, "In a folder") lays it over the system.
 *
 * While the system runs with the folder nobody touches it. So "off" is a mark, and lumen_gapps_rights.sh takes the folder away behind a start without it.
 */
final class GoogleFolder {
    static final String AT = "/data/lumen/gapps", STATE = "/data/lumen/gapps_state";
    /** the user has switched them off */
    static final String UNWANTED = STATE + "/unwanted";
    /** what the reader leaves after starts that did not complete: its mark, and its count of them */
    static final String OFF = STATE + "/off", COUNT = STATE + "/count";
    static final String LABEL = "u:object_r:system_file:s0";
    private static final String FRESH = AT + ".new", OLD = AT + ".old", MANIFEST = "MANIFEST";
    /** what stays free for the rest of the projector */
    private static final long MARGIN = 256L << 20;

    /** what a computer cannot do in a test */
    interface Labels { void set(String path) throws IOException; }

    interface Progress { void at(long done, long total); }

    private final Board d;
    private final Google.Zip zip;
    private final Labels labels;

    GoogleFolder(Board d, Google.Zip zip, Labels labels) { this.d = d; this.zip = zip; this.labels = labels; }

    /** The folder is exactly what the list says, with every digest. */
    boolean isWhole() {
        try {
            Path at = d.file(AT).toPath();
            Set<String> listed = new HashSet<>(Set.of(MANIFEST));
            for (Google.Entry e : zip.files) {
                File f = at.resolve(e.path).toFile();
                if (!f.isFile() || f.length() != e.size || !Bin.sha256Of(f).equals(e.sha256)) return false;
                listed.add(e.path);
            }
            if (!Arrays.equals(Files.readAllBytes(at.resolve(MANIFEST)), Google.manifest(zip))) return false;
            try (Stream<Path> all = Files.walk(at)) {
                return all.filter(p -> !Files.isDirectory(p)).allMatch(p -> listed.contains(at.relativize(p).toString()));
            }
        } catch (IOException e) {
            return false;
        }
    }

    /** null = the folder is there; {@link Fetch#SPACE} with the numbers, or why not */
    String put(File download, Progress progress) throws IOException {
        String why = Google.checkZip(download, zip);
        if (why != null) return why;
        delete(FRESH);
        delete(OLD);
        long total = 0;
        for (Google.Entry e : zip.files) total += e.size;
        long free = d.free("/data");
        if (free < total + MARGIN) return Fetch.SPACE + CheckText.needs(total + MARGIN, free);
        try (ZipFile from = new ZipFile(download)) {
            long done = 0;
            for (Google.Entry e : zip.files) {
                why = unpack(from, e);
                if (why != null) break;
                progress.at(done += e.size, total);
            }
        }
        if (why != null) {
            delete(FRESH);
            return why;
        }
        write(FRESH + "/" + MANIFEST, Google.manifest(zip));
        labels.set(d.file(FRESH).getPath());
        d.sync();
        File at = d.file(AT);
        if (at.exists() && !at.renameTo(d.file(OLD))) throw new IOException("the older folder stays in the way");
        if (!d.file(FRESH).renameTo(at)) throw new IOException("the folder did not get its name");
        d.sync();
        delete(OLD);
        return null;
    }

    private String unpack(ZipFile from, Google.Entry e) throws IOException {
        ZipEntry member = from.getEntry("system/" + e.path);
        if (member == null) return "the Google services package has no " + e.path;
        MessageDigest md = Bin.sha256();
        long size = 0;
        try (InputStream in = from.getInputStream(member); FileOutputStream out = new FileOutputStream(fresh(FRESH + "/" + e.path))) {
            byte[] b = new byte[1 << 20];
            for (int n; (n = in.read(b)) > 0; size += n) {
                if (size + n > e.size) return e.path + " is longer than the list says";
                md.update(b, 0, n);
                out.write(b, 0, n);
            }
            out.getFD().sync();
        }
        open(FRESH + "/" + e.path);
        return size == e.size && Bin.hex(md.digest()).equals(e.sha256) ? null : e.path + " is not the file of the list";
    }

    /** From the next start on: {@code on} takes away what keeps the reader from the folder, and off is a mark for it. */
    void want(boolean on) throws IOException {
        if (on) for (String mark : new String[] {UNWANTED, OFF, COUNT}) Files.deleteIfExists(d.file(mark).toPath());
        else write(UNWANTED, "by the user\n".getBytes(StandardCharsets.US_ASCII));
        d.sync();
    }

    private void write(String path, byte[] bytes) throws IOException {
        try (FileOutputStream out = new FileOutputStream(fresh(path))) {
            out.write(bytes);
            out.getFD().sync();
        }
        open(path);
    }

    /** a file whose folders are there, for everybody to read: through the overlay the apps see these rights as those of the system */
    private File fresh(String path) throws IOException {
        File f = d.file(path), folder = f.getParentFile();
        if (!folder.isDirectory()) {
            if (!folder.mkdirs()) throw new IOException("cannot create " + folder);
            File top = d.file("/data");
            for (File up = folder; up != null && !up.equals(top); up = up.getParentFile()) open(up, true);
        }
        return f;
    }

    private void open(String path) { open(d.file(path), false); }

    /** 0755 for a folder and 0644 for a file, whatever the umask of the service is */
    private static void open(File f, boolean folder) {
        f.setWritable(false, false);
        f.setWritable(true, true);
        f.setReadable(true, false);
        f.setExecutable(folder, false);
    }

    private void delete(String path) throws IOException {
        Path at = d.file(path).toPath();
        if (!Files.exists(at)) return;
        try (Stream<Path> all = Files.walk(at)) {
            for (Path p : all.sorted((a, b) -> b.compareTo(a)).toList()) Files.delete(p);
        }
    }
}
