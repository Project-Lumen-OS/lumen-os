// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.areas;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * A made-up projector with one half on which Lumen OS was installed beside the stock: super has the stock's system and the vendor and two tables, {@code cache} is a
 * real ext4 with the image as a file, misc is empty. Partitions are files under {@link #root}, and so is the running system. Systems are real ext4 images, so what
 * is mounted here is what lies in the pieces that a table names. {@link #starts} is the first stage, {@link #boot} a start.
 */
public final class TwoAreas implements AreaHost {
    public static final int MIB = 1 << 20, SUPER = 16 * MIB, CACHE = 24 * MIB, IMAGE = 4 * MIB, VENDOR = 2048 + 12 * 1024;
    public static final String STOCK = "stock";
    private static final byte[] ELF32 = {0x7f, 'E', 'L', 'F', 1, 1, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 3, 0, 40, 0, 1, 0, 0, 0};

    /** the power goes: nothing of the program that runs gets to its end */
    public static final class PowerCut extends Error {
        PowerCut() { super("the power is gone", null, false, false); }
    }

    /** what the disk makes of a write: other bytes, an error, or the bytes as they are */
    public interface Disk { byte[] written(String partition, long off, byte[] data) throws IOException; }

    public final Path root;
    public final Map<String, String> props = new HashMap<>();
    public final List<String> log = new ArrayList<>();
    public Disk disk = (partition, off, data) -> data;
    /** the free bytes of the other partition */
    public long free = 100L * MIB;
    /** the partitions that something else holds, as an automatic mount does */
    public final Set<String> busy = new HashSet<>();
    public boolean stopped;
    /** the build that runs, and what the kernel has mapped for it */
    public String runs;
    private String lies;
    /** each system that was ever made: its digest and its name */
    private final Map<String, String> known = new HashMap<>();
    private final Map<String, byte[]> images = new LinkedHashMap<>();
    /** mke2fs takes its time, and a test has many projectors with the same systems */
    private static final Map<String, byte[]> MADE = new HashMap<>();
    private final Map<String, List<Sectors>> mapped = new HashMap<>();
    private final Map<String, String> over = new HashMap<>();
    private final byte[] stock = new byte[12 * 1024 * 512];

    /** {@code texts} are files that each system gets beside those that it needs here, by their path */
    public TwoAreas(Path root, String build, Map<String, String> texts) throws Exception {
        this.root = root;
        this.texts = texts;
        Random random = new Random(58);
        random.nextBytes(stock);
        known.put(Bin.hex(Bin.sha256(stock)), STOCK);
        byte[] sup = new byte[SUPER], head = SuperHead.of(table(), 2, 65536, 4096);
        random.nextBytes(sup);
        System.arraycopy(head, 0, sup, 0, head.length);
        System.arraycopy(stock, 0, sup, 2048 * 512, stock.length);
        partition("super", sup);
        partition("misc", new byte[MIB]);
        // the installation out of Lumen OS Live
        Path folder = Files.createDirectories(root.resolve("made"));
        Files.createDirectories(folder.resolve("lumen"));
        Files.write(folder.resolve("lumen/system.img"), system(build));
        Files.writeString(folder.resolve("of the maker"), "x");
        partition("cache", fileSystem(folder));
        try (Blk raw = open(byName("cache"), false)) {
            byte[] made = Arrays.copyOf(SpareTable.of(head, "cache", CACHE, SpareFile.places(raw, SpareFile.IMAGE, IMAGE), IMAGE), 65536);
            for (long at : Lp.slotOffsets(Lp.geometry(head), 0)) System.arraycopy(made, 0, sup, (int) at, made.length);
        }
        partition("super", sup);
        String[][] said = {{"ro.lumen.device", "one"}, {"ro.lumen.models", "ONE"}, {"ro.build.version.sdk", "34"}, {"ro.vndk.version", "30"}, {"ro.lumen.ota.gate", "1"}};
        for (String[] p : said) props.put(p[0], p[1]);
        boot();
    }

    private final Map<String, String> texts;

    static Lp.Metadata table() {
        Lp.Metadata m = new Lp.Metadata();
        m.major = 10; m.minor = 0; m.headerSize = 128; m.rawHeader = new byte[128];
        m.parts.add(SuperHead.part("system", "main", 2048, 12 * 1024));
        m.parts.add(SuperHead.part("vendor", "main", VENDOR, 8 * 1024));
        for (String name : new String[] {"default", "main"}) { Lp.Group g = new Lp.Group(); g.name = name; m.groups.add(g); }
        Lp.BlockDevice b = new Lp.BlockDevice();
        b.firstLogicalSector = 2048; b.alignment = MIB; b.size = SUPER; b.name = "super";
        m.bdevs.add(b);
        return m;
    }

    /** The other partition with what this folder has. mke2fs leaves blocks of zeros out of a file, and the kernel that writes one does not: so the image gets its bytes behind it. */
    private static byte[] fileSystem(Path folder) throws IOException {
        Path file = folder.resolve("lumen/system.img");
        if (!Files.exists(file)) return Mkfs.image(folder.toFile(), CACHE, "-t", "ext4", "-b", "4096", "-I", "256");
        byte[] image = Files.readAllBytes(file), full = new byte[image.length];
        Arrays.fill(full, (byte) 1);
        Files.write(file, full);
        byte[] whole = Mkfs.image(folder.toFile(), CACHE, "-t", "ext4", "-b", "4096", "-I", "256");
        Files.write(file, image);
        Path raw = Files.write(folder.resolveSibling("raw.img"), whole);
        int at = 0;
        try (Blk b = new Blk.Raf(raw.toString(), false, 0)) {
            for (Sectors s : SpareFile.places(b, SpareFile.IMAGE, image.length)) {
                System.arraycopy(image, at, whole, (int) s.offsetBytes(), (int) s.bytes());
                at += (int) s.bytes();
            }
        }
        return whole;
    }

    // ---- systems

    /** the files of a system that a test may change: {@code null} takes one away */
    public byte[] system(String build, String... changes) throws Exception {
        String key = build + Arrays.toString(changes);
        if (images.containsKey(key)) return images.get(key);
        Map<String, String> files = new HashMap<>(Map.of(
                "/system/build.prop", "ro.build.version.sdk=34\n",
                "/system/product/etc/build.prop", "ro.lumen.build_id=old\nro.lumen.device=one\nro.lumen.models=ONE\nro.lumen.ota.gate=1\n# the last one counts\nro.lumen.build_id=" + build + "\n",
                "/system/system_ext/etc/init/config/skip_mount.cfg", "/product\n/cache\n",
                "/system/system_ext/apex/com.android.vndk.v30.apex", "x",
                "/system/etc/selinux/mapping/30.0.cil", "x",
                "/system/etc/lumen/lumen_port_k1.ko", "x",
                "/system/etc/init/lumen_areas.rc", "on init\n    exec -- /system/bin/sh /system/etc/lumen/lumen_ota.sh early\n",
                "/system/etc/lumen/lumen_ota.sh", "areas_early\n",
                "/system/etc/lumen/ota_gate.conf", "hal=areas\n"));
        files.putAll(texts);
        byte[] before = MADE.get(key + texts);
        if (before != null) return keep(key, build, before);
        for (int i = 0; i < changes.length; i += 2) if (changes[i + 1] == null) files.remove(changes[i]); else files.put(changes[i], changes[i + 1]);
        Path tree = Files.createTempDirectory(Files.createDirectories(root.resolve("trees")), "system");
        for (Map.Entry<String, String> f : files.entrySet()) write(tree, f.getKey(), f.getValue().getBytes(StandardCharsets.ISO_8859_1));
        if (!files.containsKey("/system/bin/init")) write(tree, "/system/bin/init", ELF32);
        byte[] filler = new byte[MIB];
        new Random(key.hashCode()).nextBytes(filler);
        write(tree, "/system/filler", filler);
        byte[] made = Mkfs.image(tree.toFile(), IMAGE, "-t", "ext4", "-b", "4096", "-O", "^has_journal", "-I", "256");
        MADE.put(key + texts, made);
        return keep(key, build, made);
    }

    private byte[] keep(String key, String build, byte[] made) {
        known.put(Bin.hex(Bin.sha256(made)), build);
        images.put(key, made);
        return made;
    }

    /** the bytes of a system that was made already */
    public byte[] images(String build) { return images.get(build + "[]"); }

    private static void write(Path tree, String path, byte[] bytes) throws IOException {
        Path at = tree.resolve(path.substring(1));
        Files.createDirectories(at.getParent());
        Files.write(at, bytes);
    }

    /** a package with this system, and the order for it */
    public AreaOrder order(String build, byte[] image) throws IOException {
        Path pack = root.resolve(build + ".zip");
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(pack))) {
            zip.putNextEntry(new ZipEntry(AreaOrder.ENTRY));
            zip.write(image);
        }
        return new AreaOrder("/" + pack.getFileName(), image.length, Bin.hex(Bin.sha256(image)), build, "cache");
    }

    public AreaOrder order(String build) throws Exception { return order(build, system(build)); }

    /** An update to this build. Null when it was written, else why not. */
    public AreaFailure update(String build) throws Exception { return update(order(build)); }

    public AreaFailure update(AreaOrder o) {
        try {
            engine().run(o);
            return null;
        } catch (AreaFailure f) {
            return f;
        } finally {
            settle();
        }
    }

    public AreaFailure undo() {
        try {
            engine().undo();
            return null;
        } catch (AreaFailure f) {
            return f;
        }
    }

    private AreaUpdate engine() {
        return new AreaUpdate(this, new AreaUpdate.Listener() {
            @Override public void progress(int percent) {}

            @Override public void line(String said) { log.add(said); }

            @Override public boolean stopped() { return stopped; }
        });
    }

    /** what is mapped and mounted goes with the program or with the power */
    private void settle() {
        mapped.clear();
        over.clear();
        mounted = null;
    }

    // ---- a start

    /** The name of the system that a start would map now, with all of its bytes. Anything else is a projector that does not start. */
    public String starts() throws Exception {
        Lp.Metadata t = firstStage();
        Lp.Partition vendor = t.find("vendor"), system = t.find("system");
        if (vendor.extents.size() != 1 || vendor.extents.get(0).targetSource != 0 || vendor.extents.get(0).targetData != VENDOR) return "another vendor";
        String name = known.get(Bin.hex(Bin.sha256(bytes(t.bdevs.get(system.extents.get(0).targetSource).name, system.sectors()))));
        return name == null ? "a damaged system" : name;
    }

    private Lp.Metadata firstStage() throws Exception {
        byte[] sup = partition("super");
        Lp.Metadata t = Lp.slotOrNull(sup, 0, false);
        return t == null ? Lp.readSlot(sup, 0, true) : t;
    }

    private byte[] bytes(String partition, List<Sectors> at) throws IOException {
        byte[] all = partition(partition), found = new byte[0];
        for (Sectors s : at) found = Bin.join(found, Bin.slice(all, (int) s.offsetBytes(), (int) s.bytes()));
        return found;
    }

    /** The projector starts, and what runs lies there. */
    public void boot() throws Exception {
        settle();
        runs = starts();
        Lp.Metadata t = firstStage();
        Lp.Partition system = t.find("system");
        lies = t.bdevs.get(system.extents.get(0).targetSource).name;
        if (runs.equals(STOCK) || runs.startsWith("a ")) return;
        Path at = root.resolve("system");
        delete(at);
        unpack(bytes(lies, system.sectors()), root);
        write(root, "/vendor/etc/selinux/plat_sepolicy_vers.txt", "30.0\n".getBytes(StandardCharsets.US_ASCII));
    }

    private static void delete(Path folder) throws IOException {
        if (!Files.exists(folder)) return;
        try (Stream<Path> all = Files.walk(folder)) {
            for (Path p : all.sorted((a, b) -> b.compareTo(a)).toList()) Files.delete(p);
        }
    }

    private static void unpack(byte[] image, Path to) throws IOException {
        Ext4 fs = Ext4.open(new Ext4.Src() {
            @Override public long length() { return image.length; }

            @Override public void read(long at, byte[] b, int o, int n) { System.arraycopy(image, (int) at, b, o, n); }
        }, 0, image.length);
        unpack(fs, fs.root(), to);
    }

    private static void unpack(Ext4 fs, Ext4.Inode dir, Path to) throws IOException {
        Files.createDirectories(to);
        for (Map.Entry<String, Long> e : fs.list(dir).entrySet()) {
            if (Set.of(".", "..", "lost+found").contains(e.getKey())) continue;
            Ext4.Inode in = fs.inode(e.getValue());
            if (in.isDir()) unpack(fs, in, to.resolve(e.getKey()));
            else Files.write(to.resolve(e.getKey()), fs.read(in, 64 * MIB));
        }
    }

    // ---- the disk

    public byte[] partition(String name) throws IOException { return Files.readAllBytes(file(byName(name)).toPath()); }

    public void partition(String name, byte[] bytes) throws IOException { write(root, byName(name), bytes); }

    /** The disk keeps the first {@code bytes} of this write, and then the power is gone. */
    public void cut(String partition, long off, byte[] data, int bytes) throws IOException {
        byte[] now = partition(partition);
        System.arraycopy(data, 0, now, (int) off, bytes);
        partition(partition, now);
        settle();
        throw new PowerCut();
    }

    // ---- AreaHost

    @Override public String prop(String key) { return props.getOrDefault(key, ""); }

    @Override public void setProp(String key, String value) {
        if (value.length() <= PROP_VALUE_MAX) props.put(key, value);
    }

    @Override public String byName(String name) { return "/dev/block/by-name/" + name; }

    @Override public String mapper(String name) { return "/dev/block/mapper/" + name; }

    @Override public boolean exists(String path) { return file(path).exists(); }

    @Override public byte[] readFile(String path) throws IOException { return Files.readAllBytes(file(path).toPath()); }

    @Override public String realPath(String path) { return path.replace("/by-name/", "/mmc_"); }

    @Override public long size(String path) { return file(path).length(); }

    @Override public Blk open(String path, boolean write) throws IOException {
        String name = path.substring(path.lastIndexOf('/') + 1);
        Blk.Raf file = new Blk.Raf(file(path).getPath(), write, 0);
        return new Blk() {
            @Override public long size() throws IOException { return file.size(); }

            @Override public void readFully(long off, byte[] b, int o, int n) throws IOException { file.readFully(off, b, o, n); }

            @Override public void write(long off, byte[] b, int o, int n) throws IOException { file.write(off, disk.written(name, off, Arrays.copyOfRange(b, o, o + n)), 0, n); }

            @Override public void sync() {}

            @Override public void close() throws IOException { file.close(); }
        };
    }

    @Override public String dmCreate(String name, List<Sectors> extents, boolean readOnly) throws IOException { throw new IOException("nobody asks for it"); }

    @Override public String dmOver(String name, String partition, List<Sectors> pieces) throws IOException {
        hold(partition, false);
        mapped.put(mapper(name), pieces);
        over.put(mapper(name), partition);
        return mapper(name);
    }

    @Override public void dmDelete(String name) { mapped.remove(mapper(name)); }

    @Override public String mountRo(String device, String label) throws IOException {
        Path at = root.resolve("mnt/" + label);
        delete(at);
        try {
            unpack(bytes(over.get(device), mapped.get(device)), at);
        } catch (IOException | RuntimeException e) {
            throw new IOException("cannot mount " + device + " read-only: " + e.getMessage());
        }
        return at.toString();
    }

    @Override public void unmountAll() {}

    private Path mounted;

    /** as the kernel: device-mapper and a mount do not share a partition, two devices of device-mapper do */
    private void hold(String partition, boolean mount) throws IOException {
        if (busy.contains(partition) || mount && lies.equals(partition) || !mount && mounted != null && mounted.endsWith(partition)) throw new IOException(partition + ": Device or resource busy");
    }

    @Override public String mountRw(String partition) throws IOException {
        hold(partition, true);
        Path at = root.resolve("mnt/" + partition);
        delete(at);
        unpack(partition(partition), at);
        mounted = at;
        return at.toString();
    }

    @Override public void unmountRw(String folder) throws IOException {
        String name = mounted.getFileName().toString();
        byte[] whole = fileSystem(mounted);
        mounted = null;
        partition(name, disk.written(name, 0, whole));
    }

    @Override public List<String> under(String name) { return List.of("mmc_" + lies); }

    @Override public File file(String path) { return root.resolve(path.substring(1)).toFile(); }

    @Override public String workDir() { return root.resolve("data").toString(); }

    @Override public long free(String mountPoint) { return free; }

    @Override public void forget(String device) {}

    @Override public void sync() {}

    @Override public void log(String line) { log.add(line); }
}
