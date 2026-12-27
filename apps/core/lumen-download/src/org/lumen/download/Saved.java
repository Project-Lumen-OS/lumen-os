// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.download;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** The state file: which package (sha256, size, ETag) and the missing ranges, one "pos end" per line. */
final class Saved {
    private static final String MAGIC = "lumen-download 1";

    final String key, etag;
    final long total;
    final List<long[]> missing;

    Saved(String key, long total, String etag, List<long[]> missing) {
        this.key = key;
        this.total = total;
        this.etag = etag;
        this.missing = missing;
    }

    long missingBytes() {
        long n = 0;
        for (long[] r : missing) n += r[1] - r[0];
        return n;
    }

    void write(File f) throws IOException {
        StringBuilder b = new StringBuilder(MAGIC).append('\n').append(key).append('\n').append(total).append('\n')
                .append(etag.replace('\n', ' ')).append('\n');
        for (long[] r : missing) b.append(r[0]).append(' ').append(r[1]).append('\n');
        File tmp = new File(f.getPath() + ".tmp");
        try (FileOutputStream o = new FileOutputStream(tmp)) {
            o.write(b.toString().getBytes(StandardCharsets.UTF_8));
            o.getFD().sync();
        }
        if (!tmp.renameTo(f)) throw new IOException("cannot rename " + tmp);
    }

    /** null when missing, unreadable, or of another package (key null = any package of that size). */
    static Saved read(File f, String key, long total) {
        if (!f.isFile()) return null;
        try (BufferedReader r = new BufferedReader(new FileReader(f))) {
            if (!MAGIC.equals(r.readLine())) return null;
            String k = r.readLine();
            long t = Long.parseLong(r.readLine().trim());
            String etag = r.readLine();
            if (k == null || etag == null || t != total || key != null && !key.equals(k)) return null;
            List<long[]> missing = new ArrayList<>();
            for (String l; (l = r.readLine()) != null; ) {
                String[] a = l.trim().split(" ");
                if (a.length != 2) return null;
                missing.add(new long[] {Long.parseLong(a[0]), Long.parseLong(a[1])});
            }
            if (Segments.of(total, 1, missing) == null) return null;
            return new Saved(k, t, etag, missing);
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }
}
