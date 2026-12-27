// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.files.model;

import static com.google.common.truth.Truth.assertWithMessage;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.zip.GZIPOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Files' rules without Android: kinds, names, order, search, walks, picking, copy / move / delete, archives, DLNA. */
public final class ModelTest {
    @TempDir
    File tmp;

    private static void same(Object got, Object want, String what) { assertWithMessage(what).that(String.valueOf(got)).isEqualTo(String.valueOf(want)); }

    @Test
    void kinds() {
        same(Kinds.of("Film.MKV"), Kind.VIDEO, "mkv any case");
        same(Kinds.of("song.flac"), Kind.MUSIC, "flac");
        same(Kinds.of("IMG_1.heic"), Kind.PHOTO, "heic");
        same(Kinds.of("kodi.apk"), Kind.APK, "apk");
        same(Kinds.of("a.tar.gz"), Kind.ARCHIVE, "tar.gz");
        same(Kinds.of("doc.pdf"), Kind.DOCUMENT, "pdf");
        same(Kinds.of("noext"), Kind.OTHER, "no ending");
        same(Kinds.of("trail."), Kind.OTHER, "dot at the end");
        same(Kinds.mime("a.mkv"), "video/x-matroska", "mkv type");
        same(Kinds.mime("a.apk"), Kinds.APK_MIME, "apk type");
        same(Kinds.mime("a.xyz"), null, "unknown type left to the system");
        same(Kinds.fallback(Kind.VIDEO), "video/*", "video wildcard");
        same(Kinds.fallback(Kind.DOCUMENT), "application/octet-stream", "other wildcard");
        same(Kinds.ofMime("video/mp4"), Kind.VIDEO, "server type video");
        same(Kinds.ofMime("image/jpeg"), Kind.PHOTO, "server type photo");
        same(Kinds.ofMime(null), Kind.OTHER, "no server type");
        same(Kinds.extOf("video/mp4"), "mp4", "ending of a type");
        same(ArchiveFormat.of("x.ZIP"), ArchiveFormat.ZIP, "zip format");
        same(ArchiveFormat.of("x.tgz"), ArchiveFormat.TAR_GZ, "tgz format");
        same(ArchiveFormat.of("x.tar.gz"), ArchiveFormat.TAR_GZ, "tar.gz format");
        same(ArchiveFormat.of("x.tar"), ArchiveFormat.TAR, "tar format");
        same(ArchiveFormat.of("x.rar"), null, "rar is not unpacked");
    }

    @Test
    void names() {
        assertWithMessage("hidden names").that(Names.hidden(".git") && Names.hidden("._a.mkv") && Names.hidden("$RECYCLE.BIN") && Names.hidden("System Volume Information")
                && Names.hidden("LOST.DIR") && Names.hidden("")).isTrue();
        assertWithMessage("shown names").that(!Names.hidden("Movies") && !Names.hidden("a.b")).isTrue();
        same(Names.badShown(), "/ \\ : * ? \" < > |", "the refused characters as the message shows them");
        List<String> have = Arrays.asList("a.txt", "a (2).txt", "b", "c.tar.gz");
        same(Names.free("new.txt", have::contains), "new.txt", "free name kept");
        same(Names.free("a.txt", have::contains), "a (3).txt", "clash: next free number");
        same(Names.free("b", have::contains), "b (2)", "clash without an ending");
        same(Names.free("c.tar.gz", have::contains), "c (2).tar.gz", "double ending stays whole");
        same(Names.free(".env", s -> s.equals(".env")), ".env (2)", "dot file has no ending");
        same(Names.stem("Movies.zip"), "Movies", "stem of zip");
        same(Names.stem("x.tar.gz"), "x", "stem of tar.gz");
        same(Names.stem(".zip"), ".zip", "stem never empty");
        same(Names.check("  ", null), NameProblem.EMPTY, "empty");
        same(Names.check("..", null), NameProblem.DOTS, "dots");
        same(Names.check("a/b", null), NameProblem.BAD_CHAR, "slash");
        same(Names.check("a:b", null), NameProblem.BAD_CHAR, "colon (FAT)");
        same(Names.check("a?b", null), NameProblem.BAD_CHAR, "question mark (FAT)");
        char[] l = new char[200];
        Arrays.fill(l, '\u0436');
        same(Names.check(new String(l), null), NameProblem.TOO_LONG, "over 255 bytes in UTF-8");
        same(Names.check("Фильмы", s -> s.equals("Фильмы")), NameProblem.TAKEN, "taken");
        same(Names.check("Фильмы 2024", s -> false), null, "a good name");
    }

    static Entry e(String name, Kind k, long size, long date) {
        return new Entry(name, "/x/" + name, k, size, date);
    }

    static String names(List<Entry> l) {
        StringBuilder b = new StringBuilder();
        for (Entry x : l) b.append(b.length() == 0 ? "" : ",").append(x.name);
        return b.toString();
    }

    @Test
    void sorter() {
        List<Entry> l = new ArrayList<>(Arrays.asList(e("b.mkv", Kind.VIDEO, 5, 3), e("Z", Kind.FOLDER, 0, 1), e("a.mkv", Kind.VIDEO, 9, 1),
                e("c.mkv", Kind.VIDEO, 1, 9), e("A", Kind.FOLDER, 0, 2)));
        Sorter.sort(l, Sort.NAME, String::compareToIgnoreCase);
        same(names(l), "A,Z,a.mkv,b.mkv,c.mkv", "by name, folders first");
        Sorter.sort(l, Sort.DATE, String::compareToIgnoreCase);
        same(names(l), "A,Z,c.mkv,b.mkv,a.mkv", "by date, newest first, folders first");
        Sorter.sort(l, Sort.SIZE, String::compareToIgnoreCase);
        same(names(l), "A,Z,a.mkv,b.mkv,c.mkv", "by size, largest first, folders by name");
        same(Sorter.cap(l, 3), 2, "cut count");
        same(names(l), "A,Z,a.mkv", "cut keeps the first rows");
        same(Sorter.next(Sort.NAME), Sort.DATE, "next order");
        same(Sorter.next(Sort.SIZE), Sort.NAME, "order wraps");
    }

    @Test
    void search() {
        same(Search.norm("  Ёлки_2.Новый-ГОД "), "елки 2 новыи год", "norm: case, ё, separators, accents");
        assertWithMessage("every word somewhere in the name").that(Search.matches("Ёлки 2 (2011).mkv", Search.norm("елки 2011"))).isTrue();
        assertWithMessage("a missing word").that(!Search.matches("Ёлки 2 (2011).mkv", Search.norm("елки 2012"))).isTrue();
        assertWithMessage("accents do not matter").that(Search.matches("Amélie.mkv", Search.norm("amelie"))).isTrue();
        assertWithMessage("empty query finds nothing").that(Search.matches("anything", "")).isFalse();
    }

    @Test
    void selection() {
        Selection s = new Selection();
        Entry a = e("a", Kind.VIDEO, 10, 0), b = e("b", Kind.FOLDER, 0, 0), c = e("c", Kind.MUSIC, 5, 0);
        assertWithMessage("toggle on").that(s.toggle(a) && s.toggle(b) && s.has(a)).isTrue();
        assertWithMessage("toggle off").that(!s.toggle(a) && !s.has(a)).isTrue();
        s.toggle(c);
        same(names(s.items()), "b,c", "picking order");
        same(s.bytes(), 5, "bytes of picked files");
        s.keepOnly(Arrays.asList(c));
        same(names(s.items()), "c", "gone rows drop out");
        s.all(Arrays.asList(a, b));
        same(s.count(), 3, "select all adds");
        s.clear();
        assertWithMessage("cleared").that(s.empty()).isTrue();
    }

    @Test
    void places() {
        List<Place> l = Arrays.asList(new Place(PlaceKind.USB, "Kingston", "/storage/B", 100, 40), new Place(PlaceKind.SD, "Card", "/storage/C", -1, -1),
                new Place(PlaceKind.INTERNAL, "Projector storage", "/storage/emulated/0", 10, 5), new Place(PlaceKind.USB, "Card", "/storage/D", 1, 1));
        List<Place> o = Places.order(l, String::compareToIgnoreCase);
        same(o.get(0).root + o.get(1).root + o.get(2).root + o.get(3).root, "/storage/emulated/0/storage/D/storage/C/storage/B",
                "internal first, then by name, USB before SD on a tie");
        same(Math.round(l.get(0).used() * 100), 60, "used share");
        same(l.get(1).used(), 0.0f, "unknown space");
        same(Sizes.format(1_234_567_890L, new String[]{"KB", "MB", "GB", "TB"}, Locale.ROOT), "1.2 GB", "GB");
        same(Sizes.format(734_000_000L, new String[]{"KB", "MB", "GB", "TB"}, Locale.ROOT), "734 MB", "MB");
        same(Sizes.format(1L, new String[]{"KB", "MB", "GB", "TB"}, Locale.ROOT), "1 KB", "a byte shows as 1 KB");
        same(Sizes.format(0L, new String[]{"KB", "MB", "GB", "TB"}, Locale.ROOT), "0 KB", "empty");
        same(Sizes.format(2_500_000_000_000L, new String[]{"KB", "MB", "GB", "TB"}, Locale.ROOT), "2.5 TB", "TB");
        same(Fit.width(300, 200.4f, 44, 560), 300, "a short line keeps the design width");
        same(Fit.width(300, 290.2f, 44, 560), 335, "a long free space line widens the card to fit it (rounded up)");
        same(Fit.width(300, 900f, 44, 560), 560, "never wider than the cap");
        same(Fit.width(300, 256f, 44, 560), 300, "exactly fitting keeps the design width");
        same(Sizes.percent(50, 200), 25, "percent");
        same(Sizes.percent(5, 0), 0, "percent of nothing");
        same(Sizes.percent(300, 200), 100, "percent capped");
    }

    @Test
    void nav() {
        Nav n = new Nav();
        LocalFs fs = new LocalFs(new File("/tmp"));
        n.root(new Nav.Loc(LocKind.FOLDER, fs, "/tmp", "USB"));
        assertWithMessage("root has no up").that(!n.canUp() && n.up() == null).isTrue();
        n.open(new Nav.Loc(LocKind.FOLDER, fs, "/tmp/a", "a"), "a");
        n.open(new Nav.Loc(LocKind.FOLDER, fs, "/tmp/a/b", "b"), "b");
        same(String.join("/", n.crumbs()), "USB/a/b", "crumbs");
        Nav.Loc up = n.up();
        same(up.path + " " + up.focus, "/tmp/a b", "BACK focuses the folder it came from");
        assertWithMessage("the store of a step, not another one of the same drive").that(n.holds(fs) && !n.holds(new LocalFs(new File("/tmp")))).isTrue();
    }

    static void write(File f, int bytes) throws IOException {
        f.getParentFile().mkdirs();
        try (FileOutputStream o = new FileOutputStream(f)) {
            byte[] b = new byte[bytes];
            for (int i = 0; i < bytes; i++) b[i] = (byte) (i * 7);
            o.write(b);
        }
    }

    /** A store over another one: other free space, read only. */
    static final class Fake implements Fs {
        final Fs in;
        final long free;
        final boolean rw;

        Fake(Fs in, long free, boolean rw) {
            this.in = in;
            this.free = free;
            this.rw = rw;
        }

        public boolean writable() { return rw; }
        public List<Entry> list(String d) throws IOException { return in.list(d); }
        public Entry stat(String p) throws IOException { return in.stat(p); }
        public InputStream read(String p) throws IOException { return in.read(p); }
        public OutputStream create(String p) throws IOException { return in.create(p); }
        public void mkdir(String p) throws IOException { in.mkdir(p); }
        public void remove(String p) throws IOException { in.remove(p); }
        public boolean rename(String a, String b) { return in.rename(a, b); }
        public long free(String d) { return free; }
        public String child(String d, String n) { return in.child(d, n); }
        public String parent(String p) { return in.parent(p); }
        public boolean same(Fs o) { return in.same(o instanceof Fake ? ((Fake) o).in : o); }
    }

    private static Walk.Found walk(Fs fs, String root, String label, Predicate<Entry> want, int limit, BooleanSupplier stop) {
        Walk.Found f = new Walk.Found();
        Walk.into(fs, root, label, want, limit, stop, f);
        return f;
    }

    @Test
    void transfer() throws Exception {
        File d1 = new File(tmp, "drive1"), d2 = new File(tmp, "drive2");
        write(new File(d1, "Films/a.mkv"), 200_000);
        write(new File(d1, "Films/sub/b.srt"), 10);
        write(new File(d1, "c.txt"), 5);
        write(new File(d2, "c.txt"), 1);
        new File(d2, "to").mkdirs();
        LocalFs one = new LocalFs(d1), two = new LocalFs(d2);
        AtomicBoolean stop = new AtomicBoolean();
        List<Entry> films = Arrays.asList(one.stat(d1 + "/Films"), one.stat(d1 + "/c.txt"));
        long[] last = {0, 0};
        Transfer t = new Transfer(one, two, TransferOp.COPY, films, d2.getPath(), stop::get, (done, total, n) -> {
            last[0] = done;
            last[1] = total;
        });
        same(t.run(), Outcome.DONE, "copy to another drive");
        assertWithMessage("folder copied whole")
                .that(new File(d2, "Films/a.mkv").length() == 200_000 && new File(d2, "Films/sub/b.srt").length() == 10).isTrue();
        assertWithMessage("clash gets a free name, old file kept")
                .that(new File(d2, "c (2).txt").length() == 5 && new File(d2, "c.txt").length() == 1).isTrue();
        assertWithMessage("copy keeps the source").that(new File(d1, "Films/a.mkv").exists()).isTrue();
        same(last[0] + "/" + last[1], "200015/200015", "progress reaches the total");
        same(t.made.size(), 2, "made rows");

        same(new Transfer(one, one, TransferOp.COPY, Arrays.asList(one.stat(d1 + "/Films")), d1 + "/Films/sub", stop::get, null).run(),
                Outcome.INTO_ITSELF, "a folder into itself");
        same(new Transfer(one, new Fake(two, 100, true), TransferOp.COPY, films, d2 + "/to", stop::get, null).run(), Outcome.NO_SPACE,
                "free space checked first");
        same(new File(d2, "to").list().length, 0, "nothing written without space");
        same(new Transfer(one, new Fake(two, -1, false), TransferOp.COPY, films, d2 + "/to", stop::get, null).run(), Outcome.READ_ONLY,
                "read only target");
        same(new Transfer(new Fake(one, -1, false), two, TransferOp.MOVE, films, d2 + "/to", stop::get, null).run(), Outcome.READ_ONLY,
                "move from a read only store");

        AtomicBoolean halt = new AtomicBoolean();
        Transfer c = new Transfer(one, two, TransferOp.COPY, Arrays.asList(one.stat(d1 + "/Films")), d2 + "/to", halt::get,
                (done, total, n) -> halt.set(true));
        same(c.run(), Outcome.CANCELLED, "cancel during a copy");
        same(new File(d2, "to").list().length, 0, "a cancelled copy leaves nothing");

        File m = new File(d1, "c.txt");
        assertWithMessage("old date set").that(m.setLastModified(1_000_000_000_000L)).isTrue();
        new File(d1, "dest").mkdirs();
        same(new Transfer(one, one, TransferOp.MOVE, Arrays.asList(one.stat(m.getPath())), d1 + "/dest", stop::get, null).run(), Outcome.DONE,
                "move on the same drive");
        File moved = new File(d1, "dest/c.txt");
        assertWithMessage("a move on one drive is a rename (date kept)")
                .that(moved.exists() && !m.exists() && moved.lastModified() == 1_000_000_000_000L).isTrue();
        same(new Transfer(one, one, TransferOp.MOVE, Arrays.asList(one.stat(moved.getPath())), d1 + "/dest", stop::get, null).run(), Outcome.DONE,
                "move into its own folder");
        assertWithMessage("nothing happens in its own folder").that(moved.exists() && new File(d1, "dest").list().length == 1).isTrue();

        same(new Transfer(one, two, TransferOp.MOVE, Arrays.asList(one.stat(moved.getPath())), d2 + "/to", stop::get, null).run(), Outcome.DONE,
                "move to another drive");
        assertWithMessage("copied, then the source removed").that(!moved.exists() && new File(d2, "to/c.txt").length() == 5).isTrue();

        Clip copy = new Clip(TransferOp.COPY, one, Arrays.asList(one.stat(d1 + "/Films")));
        assertWithMessage("copy into its own folder (a second copy)").that(copy.fits(one, d1.getPath())).isTrue();
        assertWithMessage("no copy into itself").that(copy.fits(one, d1 + "/Films/sub")).isFalse();
        assertWithMessage("copy to another drive").that(copy.fits(two, d2.getPath())).isTrue();
        assertWithMessage("no paste into a read only place").that(!copy.fits(new Fake(two, -1, false), d2.getPath())).isTrue();
        Clip move = new Clip(TransferOp.MOVE, one, Arrays.asList(one.stat(d1 + "/Films")));
        assertWithMessage("no move into the folder it is in").that(!move.fits(one, d1.getPath())).isTrue();
        assertWithMessage("move to another folder").that(move.fits(one, d1 + "/dest")).isTrue();

        same(Transfer.delete(one, Arrays.asList(one.stat(d1 + "/Films")), stop::get), Outcome.DONE, "delete a folder");
        assertWithMessage("folder and its files gone").that(!new File(d1, "Films").exists()).isTrue();
        same(Transfer.delete(new Fake(two, -1, false), Arrays.asList(two.stat(d2 + "/to")), stop::get), Outcome.READ_ONLY, "no delete on read only");
        assertWithMessage("parent stops at the drive")
                .that(one.parent(d1.getPath()) == null && one.parent(d1 + "/dest").equals(d1.getPath())).isTrue();
        assertWithMessage("a drive holds only its own paths").that(one.holds(d1 + "/dest") && !one.holds(d1 + "/../drive2")).isTrue();
    }

    @Test
    void walk() throws Exception {
        File d = new File(tmp, "walk");
        write(new File(d, "Android/data/x.mkv"), 1);
        write(new File(d, "a/1.mkv"), 1);
        write(new File(d, "a/b/2.mkv"), 1);
        write(new File(d, "a/b/c.jpg"), 1);
        write(new File(d, ".hidden/3.mkv"), 1);
        write(new File(d, "4.MKV"), 1);
        LocalFs fs = new LocalFs(d);
        Walk.Found f = walk(fs, d.getPath(), "USB", e -> e.kind == Kind.VIDEO, 10, () -> false);
        List<String> n = new ArrayList<>();
        for (Entry e : f.entries) n.add(e.name);
        n.sort(null);
        same(String.join(",", n), "1.mkv,2.mkv,4.MKV", "kind view: no hidden folders, no Android/ at the top");
        Entry two = null;
        for (Entry e : f.entries) if (e.name.equals("2.mkv")) two = e;
        same(two == null ? null : two.where, "USB / a / b", "where it lies");
        Walk.Found g = walk(fs, d.getPath(), "USB", e -> e.kind == Kind.VIDEO, 2, () -> false);
        assertWithMessage("limit reached").that(g.entries.size() == 2 && g.more).isTrue();
        assertWithMessage("stop at once").that(walk(fs, d.getPath(), "USB", e -> true, 10, () -> true).entries.isEmpty()).isTrue();
        String q = Search.norm("c");
        same(walk(fs, d.getPath(), "USB", e -> Search.matches(e.name, q), 10, () -> false).entries.size(), 1, "search by name");
    }

    static byte[] zip(String[][] files) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(b)) {
            for (String[] f : files) {
                z.putNextEntry(new ZipEntry(f[0]));
                if (f.length > 1) z.write(f[1].getBytes(StandardCharsets.UTF_8));
                z.closeEntry();
            }
        }
        return b.toByteArray();
    }

    static void header(ByteArrayOutputStream o, String name, long size, char type, String prefix) {
        byte[] h = new byte[512];
        byte[] n = name.getBytes(StandardCharsets.UTF_8);
        System.arraycopy(n, 0, h, 0, Math.min(100, n.length));
        byte[] s = String.format("%011o", size).getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(s, 0, h, 124, s.length);
        h[156] = (byte) type;
        System.arraycopy("ustar".getBytes(StandardCharsets.US_ASCII), 0, h, 257, 5);
        if (prefix != null) {
            byte[] p = prefix.getBytes(StandardCharsets.UTF_8);
            System.arraycopy(p, 0, h, 345, p.length);
        }
        o.write(h, 0, 512);
    }

    static void data(ByteArrayOutputStream o, byte[] d) {
        o.write(d, 0, d.length);
        int pad = (512 - d.length % 512) % 512;
        o.write(new byte[pad], 0, pad);
    }

    static byte[] tar(boolean evil) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        header(o, "dir", 0, '5', null);
        byte[] a = "hello".getBytes(StandardCharsets.UTF_8);
        header(o, "a.txt", a.length, '0', "dir");
        data(o, a);
        StringBuilder longName = new StringBuilder("deep/");
        for (int i = 0; i < 10; i++) longName.append("long_part_").append(i).append('_');
        longName.append(".txt");
        byte[] ln = (longName + "\0").getBytes(StandardCharsets.UTF_8);
        header(o, "././@LongLink", ln.length, 'L', null);
        data(o, ln);
        header(o, "ignored", 2, '0', null);
        data(o, "xy".getBytes(StandardCharsets.UTF_8));
        header(o, "link", 0, '2', null);
        if (evil) {
            header(o, "../escape.txt", 1, '0', null);
            data(o, "!".getBytes(StandardCharsets.UTF_8));
        }
        o.write(new byte[1024], 0, 1024);
        return o.toByteArray();
    }

    @Test
    void archives() throws Exception {
        same(Archive.safe("a/b.txt"), "a/b.txt", "plain name");
        same(Archive.safe("./a//b/./c"), "a/b/c", "dots and doubled slashes");
        same(Archive.safe("..\\evil"), null, "backslash dots");
        same(Archive.safe("a/../../evil"), null, "dots inside");
        same(Archive.safe("/etc/passwd"), null, "absolute");
        same(Archive.safe("C:/x"), null, "drive letter");
        same(Archive.safe(""), null, "empty");
        File d = new File(tmp, "arch");
        d.mkdirs();
        LocalFs fs = new LocalFs(d);
        byte[] z = zip(new String[][]{{"Movies/"}, {"Movies/a.txt", "one"}, {"Movies/sub/b.txt", "two"}, {"top.txt", "3"}});
        new File(d, "z").mkdirs();
        long[] p = {0, 0};
        same(Archive.extract(new ByteArrayInputStream(z), ArchiveFormat.ZIP, fs, d + "/z", z.length, Long.MAX_VALUE, () -> false, (a, b, n) -> {
            p[0] = a;
            p[1] = b;
        }), Outcome.DONE, "zip unpacked");
        assertWithMessage("zip folders and files")
                .that(new File(d, "z/Movies/sub/b.txt").length() == 3 && new File(d, "z/top.txt").length() == 1).isTrue();
        assertWithMessage("progress over the archive bytes").that(p[1] == z.length && p[0] > 0).isTrue();
        byte[] slip = zip(new String[][]{{"ok.txt", "1"}, {"../../slip.txt", "x"}});
        new File(d, "s").mkdirs();
        same(Archive.extract(new ByteArrayInputStream(slip), ArchiveFormat.ZIP, fs, d + "/s", slip.length, Long.MAX_VALUE, () -> false, null),
                Outcome.UNSAFE, "zip slip refused");
        assertWithMessage("nothing written outside").that(!new File(tmp, "slip.txt").exists() && !new File(d, "slip.txt").exists()).isTrue();
        byte[] big = zip(new String[][]{{"big.txt", new String(new char[5000]).replace('\0', 'a')}});
        new File(d, "b").mkdirs();
        same(Archive.extract(new ByteArrayInputStream(big), ArchiveFormat.ZIP, fs, d + "/b", big.length, 1000, () -> false, null), Outcome.NO_SPACE,
                "stops at the free space");
        new File(d, "c").mkdirs();
        same(Archive.extract(new ByteArrayInputStream(z), ArchiveFormat.ZIP, fs, d + "/c", z.length, Long.MAX_VALUE, () -> true, null),
                Outcome.CANCELLED, "cancel");
        new File(d, "t").mkdirs();
        byte[] t = tar(false);
        same(Archive.extract(new ByteArrayInputStream(t), ArchiveFormat.TAR, fs, d + "/t", t.length, Long.MAX_VALUE, () -> false, null),
                Outcome.DONE, "tar unpacked");
        assertWithMessage("ustar prefix joins the name").that(new File(d, "t/dir/a.txt").length()).isEqualTo(5);
        File[] deep = new File(d, "t/deep").listFiles();
        assertWithMessage("GNU long name")
                .that(deep != null && deep.length == 1 && deep[0].getName().startsWith("long_part_0") && deep[0].length() == 2).isTrue();
        assertWithMessage("links skipped, long name replaces the short one")
                .that(!new File(d, "t/link").exists() && !new File(d, "t/ignored").exists()).isTrue();
        ByteArrayOutputStream gz = new ByteArrayOutputStream();
        try (GZIPOutputStream g = new GZIPOutputStream(gz)) {
            g.write(t);
        }
        new File(d, "g").mkdirs();
        same(Archive.extract(new ByteArrayInputStream(gz.toByteArray()), ArchiveFormat.TAR_GZ, fs, d + "/g", gz.size(), Long.MAX_VALUE, () -> false,
                null), Outcome.DONE, "tar.gz unpacked");
        assertWithMessage("tar.gz content").that(new File(d, "g/dir/a.txt").length()).isEqualTo(5);
        byte[] et = tar(true);
        new File(d, "e").mkdirs();
        same(Archive.extract(new ByteArrayInputStream(et), ArchiveFormat.TAR, fs, d + "/e", et.length, Long.MAX_VALUE, () -> false, null),
                Outcome.UNSAFE, "tar escape refused");
        assertWithMessage("no tar escape written").that(!new File(d, "escape.txt").exists()).isTrue();
        same(Archive.pax("30 path=a/very/long/name.mkv\n20 mtime=1234567\n"), "a/very/long/name.mkv", "pax path record");
        byte[] neg = new byte[12];
        neg[0] = (byte) 0x80;
        neg[11] = 7;
        same(Archive.number(neg, 0, 12), 7, "base-256 size");
    }

    @Test
    void dlna() throws Exception {
        String ssdp = "HTTP/1.1 200 OK\r\nCACHE-CONTROL: max-age=1800\r\nLocation: http://192.0.2.7:8200/rootDesc.xml\r\nST: urn:schemas-upnp-org:device:MediaServer:1\r\n\r\n";
        same(Upnp.location(ssdp), "http://192.0.2.7:8200/rootDesc.xml", "SSDP answer of a media server");
        same(Upnp.location(ssdp.replace("MediaServer", "MediaRenderer")), null, "a renderer is not a server");
        same(Upnp.location(ssdp.replace("http://", "file://")), null, "only http descriptions");
        same(Upnp.location("M-SEARCH * HTTP/1.1\r\n"), null, "a search is not an answer");
        assertWithMessage("search message").that(Upnp.search().contains("ST: " + Upnp.ST) && Upnp.search().endsWith("\r\n\r\n")).isTrue();
        String desc = "<?xml version=\"1.0\"?><root xmlns=\"urn:schemas-upnp-org:device-1-0\"><URLBase>http://192.0.2.7:8200/</URLBase>"
                + "<device><friendlyName>NAS &amp; Films</friendlyName><UDN>uuid:4d696e69</UDN><serviceList>"
                + "<service><serviceType>urn:schemas-upnp-org:service:ConnectionManager:1</serviceType><controlURL>/cm</controlURL></service>"
                + "<service><serviceType>urn:schemas-upnp-org:service:ContentDirectory:1</serviceType><controlURL>ctl/ContentDir</controlURL></service>"
                + "</serviceList></device></root>";
        Upnp.Device dv = Upnp.describe(desc, "http://192.0.2.7:8200/rootDesc.xml");
        same(dv.name + "|" + dv.udn + "|" + dv.control, "NAS & Films|uuid:4d696e69|http://192.0.2.7:8200/ctl/ContentDir", "description");
        assertWithMessage("no ContentDirectory: no server")
                .that(Upnp.describe(desc.replace("ContentDirectory", "AVTransport"), "http://192.0.2.7/")).isNull();
        String bomb = "<?xml version=\"1.0\"?><!DOCTYPE d [<!ENTITY a \"aaaa\">]><root>&a;</root>";
        assertThrows(IOException.class, () -> Xml.parse(bomb), "a document type of a stranger is refused before the parser sees it");
        assertWithMessage("object id escaped").that(Upnp.browse("64$1 <&>", 0, 200).contains("<ObjectID>64$1 &lt;&amp;&gt;</ObjectID>")).isTrue();
        String didl = "<DIDL-Lite xmlns=\"urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/\" xmlns:dc=\"http://purl.org/dc/elements/1.1/\" "
                + "xmlns:upnp=\"urn:schemas-upnp-org:metadata-1-0/upnp/\">"
                + "<container id=\"64\" parentID=\"0\"><dc:title>Video</dc:title><upnp:class>object.container.storageFolder</upnp:class></container>"
                + "<item id=\"64$0\" parentID=\"64\"><dc:title>Film</dc:title><upnp:class>object.item.videoItem</upnp:class>"
                + "<res protocolInfo=\"http-get:*:video/x-matroska:*\" size=\"1234\">http://192.0.2.7:8200/MediaItems/1.mkv</res></item>"
                + "<item id=\"64$1\"><dc:title>song.mp3</dc:title><upnp:class>object.item.audioItem.musicTrack</upnp:class>"
                + "<res protocolInfo=\"rtsp-rtp-udp:*:audio/mpeg:*\">rtsp://x</res><res protocolInfo=\"http-get:*:audio/mpeg:*\">http://192.0.2.7/2.mp3</res></item>"
                + "<item id=\"64$2\"><dc:title>no res</dc:title><upnp:class>object.item.imageItem</upnp:class></item>"
                + "<item id=\"64$3\"><dc:title>Pic</dc:title><upnp:class>object.item.imageItem.photo</upnp:class>"
                + "<res protocolInfo=\"http-get:*:image/jpeg:*\">http://192.0.2.7/3.jpg</res></item></DIDL-Lite>";
        String soap = "<?xml version=\"1.0\"?><s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\"><s:Body>"
                + "<u:BrowseResponse xmlns:u=\"urn:schemas-upnp-org:service:ContentDirectory:1\"><Result>"
                + didl.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                + "</Result><NumberReturned>4</NumberReturned><TotalMatches>9</TotalMatches></u:BrowseResponse></s:Body></s:Envelope>";
        Upnp.Page p = Upnp.result(soap);
        same(p.returned + "/" + p.total, "4/9", "page counts");
        List<Entry> l = p.entries;
        same(l.size(), 4, "items without a resource are left out");
        same(l.get(0).kind + " " + l.get(0).path + " " + l.get(0).name, "FOLDER 64 Video", "container");
        same(l.get(1).kind + " " + l.get(1).name + " " + l.get(1).size + " " + l.get(1).mime, "VIDEO Film.mkv 1234 video/x-matroska",
                "video item, ending from its type");
        same(l.get(1).url, "http://192.0.2.7:8200/MediaItems/1.mkv", "item address");
        same(l.get(2).kind + " " + l.get(2).url, "MUSIC http://192.0.2.7/2.mp3", "the http resource wins over rtsp");
        same(l.get(3).kind + " " + l.get(3).name, "PHOTO Pic.jpg", "photo item");
        assertWithMessage("empty result").that(Didl.parse("").isEmpty()).isTrue();
    }

    static OpenWith.App app(String pkg, String cls, String label) {
        return new OpenWith.App(pkg, cls, label);
    }

    static String labels(List<OpenWith.App> l) {
        List<String> s = new ArrayList<>();
        for (OpenWith.App a : l) s.add(a.label);
        return s.toString();
    }

    /** "Open with": which apps, in which order, and the app the user chose with "Always" for a group of files. */
    @Test
    void openWith() {
        same(OpenWith.group(Kind.VIDEO, "video/x-matroska"), "video", "every video shares one remembered app");
        same(OpenWith.group(Kind.MUSIC, "audio/flac"), "music", "music");
        same(OpenWith.group(Kind.PHOTO, "image/png"), "photo", "photos");
        same(OpenWith.group(Kind.DOCUMENT, "Application/PDF"), "type:application/pdf", "any other file: by its type");
        same(OpenWith.group(Kind.OTHER, ""), "type:*/*", "no type");
        same(OpenWith.group(Kind.ARCHIVE, null), "type:*/*", "null type");
        same(OpenWith.group(Kind.APK, "application/vnd.android.package-archive"), null, "an APK always goes to the installer");
        same(OpenWith.group(Kind.FOLDER, ""), null, "a folder opens in Files");
        same(app("org.videolan.vlc", "org.videolan.vlc.StartActivity", "VLC").id(), "org.videolan.vlc/org.videolan.vlc.StartActivity", "id");

        List<OpenWith.App> found = Arrays.asList(
                app("org.videolan.vlc", "org.videolan.vlc.StartActivity", "VLC"),
                app("org.xbmc.kodi", "org.xbmc.kodi.Splash", "kodi"),
                app("com.xgimiru.player", "com.xgimiru.player.PlayerActivity", "Lumen Play"),
                app("org.videolan.vlc", "org.videolan.vlc.StartActivity", "VLC"),
                app("org.lumen.files", "org.lumen.files.open.PlayerActivity", "Files"),
                app("com.mx.player", "com.mx.player.Main", "MX Player"));
        same(labels(OpenWith.order(found, null, "org.lumen.files")), "[Lumen Play, kodi, MX Player, VLC]",
                "Lumen Play first, then by name in any case; one row per app; never Files itself");
        same(labels(OpenWith.order(found, "org.videolan.vlc/org.videolan.vlc.StartActivity", "org.lumen.files")),
                "[VLC, Lumen Play, kodi, MX Player]", "the remembered app comes first");
        same(labels(OpenWith.order(found, "gone.app/gone.app.Main", "org.lumen.files")), "[Lumen Play, kodi, MX Player, VLC]",
                "a remembered app that is gone changes nothing");
        same(labels(OpenWith.order(new ArrayList<>(), null, "org.lumen.files")), "[]", "no app at all");
        List<OpenWith.App> withStub = new ArrayList<>(found);
        withStub.add(new OpenWith.App("com.android.tv.frameworkpackagestubs", "com.android.tv.frameworkpackagestubs.Stubs$MediaStub", "None", -1));
        withStub.add(new OpenWith.App("some.fallback", "some.fallback.Main", "Fallback", -5));
        same(labels(OpenWith.order(withStub, null, "org.lumen.files")), "[Lumen Play, kodi, MX Player, VLC]",
                "like the system chooser: only the best priority, never the TV stub that says nothing opens it");
        same(labels(OpenWith.order(Arrays.asList(new OpenWith.App("com.android.tv.frameworkpackagestubs",
                "com.android.tv.frameworkpackagestubs.Stubs$DocumentsStub", "None", -1)), null, "org.lumen.files")), "[]",
                "only the TV stub: no app (Files says so itself)");
        same(labels(OpenWith.order(Arrays.asList(new OpenWith.App("a.low", "a.low.M", "Low", -3)), null, "org.lumen.files")), "[Low]",
                "a low priority app that is the only one still shows");

        same(OpenWith.remembered(found, "org.videolan.vlc/org.videolan.vlc.StartActivity", "org.lumen.files").label, "VLC", "the remembered app is still there");
        same(OpenWith.remembered(found, "gone.app/gone.app.Main", "org.lumen.files"), null, "a removed app is never started");
        same(OpenWith.remembered(found, null, "org.lumen.files"), null, "nothing remembered");
        same(OpenWith.remembered(found, "org.videolan.vlc", "org.lumen.files"), null, "a stored value without an activity is not an app");
        same(OpenWith.remembered(found, "org.lumen.files/org.lumen.files.open.PlayerActivity", "org.lumen.files"), null, "Files never opens a file with itself");
    }

}
