// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.photos;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Random;

/**
 * The list of saved screensaver photos (index.tsv in a photos folder), one line each, oldest first:
 * {@code source <TAB> id <TAB> file <TAB> taken <TAB> place <TAB> author <TAB> licence}. source = usb (the Photos
 * screensaver), unsplash or commons (the Gallery), id = the photo's id there (a USB file's path with its size and
 * time, an Unsplash photo id, a Commons file title), file = the saved copy (a name this class made, never a path),
 * taken = when the photo was taken or kept (ms, 0 unknown), then what the Gallery shows under it (empty for USB). A
 * line that does not read is skipped. Plain Java.
 */
final class PhotoIndex {
    private PhotoIndex() {}

    static final String FILE = "index.tsv";

    static final class Entry {
        final String source, id, file, place, author, licence;
        final long taken;

        Entry(String source, String id, String file, long taken) {
            this(source, id, file, taken, "", "", "");
        }

        Entry(String source, String id, String file, long taken, String place, String author, String licence) {
            this.source = source;
            this.id = id;
            this.file = file;
            this.taken = taken;
            this.place = place == null ? "" : place;
            this.author = author == null ? "" : author;
            this.licence = licence == null ? "" : licence;
        }

        @Override
        public boolean equals(Object o) {
            if (!(o instanceof Entry)) return false;
            Entry e = (Entry) o;
            return source.equals(e.source) && id.equals(e.id) && file.equals(e.file) && taken == e.taken
                    && place.equals(e.place) && author.equals(e.author) && licence.equals(e.licence);
        }

        @Override
        public int hashCode() {
            return Objects.hash(source, id, file, taken, place, author, licence);
        }
    }

    /** The saved copy's name: the source, then a hash of the id (the same photo is always the same file). */
    static String fileFor(String source, String id) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest((source + "\n" + id).getBytes(StandardCharsets.UTF_8));
            StringBuilder b = new StringBuilder(source).append('-');
            for (int i = 0; i < 10; i++) b.append(String.format("%02x", d[i] & 0xff));
            return b.append(".jpg").toString();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** A name this class can have made: so an index line can never point outside the photos folder. */
    static boolean safeFile(String name) {
        return name != null && name.matches("[a-z]+-[0-9a-f]{20}\\.jpg");
    }

    static List<Entry> parse(String text) {
        List<Entry> out = new ArrayList<>();
        if (text == null) return out;
        for (String line : text.split("\n")) {
            if (line.isEmpty() || line.startsWith("#")) continue;
            String[] f = line.split("\t", -1);
            if ((f.length != 4 && f.length != 7) || f[0].isEmpty() || f[1].isEmpty() || !safeFile(f[2])) continue;
            long taken;
            try {
                taken = Long.parseLong(f[3]);
            } catch (NumberFormatException e) {
                taken = 0;
            }
            out.add(f.length == 7 ? new Entry(f[0], f[1], f[2], taken, f[4], f[5], f[6]) : new Entry(f[0], f[1], f[2], taken));
        }
        return out;
    }

    static String format(List<Entry> list) {
        StringBuilder b = new StringBuilder();
        for (Entry e : list) {
            b.append(clean(e.source)).append('\t').append(clean(e.id)).append('\t').append(e.file).append('\t')
                    .append(e.taken).append('\t').append(clean(e.place)).append('\t').append(clean(e.author)).append('\t')
                    .append(clean(e.licence)).append('\n');
        }
        return b.toString();
    }

    private static String clean(String s) {
        return s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ');
    }

    /** The screensaver's order for one start: every photo once, shuffled by {@code seed}. */
    static List<Entry> order(List<Entry> all, long seed) {
        List<Entry> l = new ArrayList<>(all);
        Collections.shuffle(l, new Random(seed));
        return l;
    }
}
