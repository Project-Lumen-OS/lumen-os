// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

import org.lumen.areas.Bin;
import org.lumen.areas.Lp;
import org.lumen.areas.Mkfs;
import org.lumen.areas.SuperHead;

/**
 * A fake Play 6 (G0058) on its stock 1.7.116 with Lumen OS running as a trial: one half, system and vendor in super, two tables of which the first one
 * starts, a nearly empty cache that the trial has mounted as /metadata, and the data of the stock. What the disk holds of cache is a real ext4 made of the
 * folder of that mount, as fsfreeze brings it there.
 */
final class OneHalf {
    static final int MIB = 1 << 20, SUPER = 16 * MIB, CACHE = 24 * MIB, IMAGE = 5 * MIB;
    final FakeDevice d;
    final byte[] image = new byte[IMAGE], head;

    OneHalf(File root) throws Exception {
        d = new FakeDevice(root);
        Random random = new Random(58);
        random.nextBytes(image);
        head = SuperHead.of(table(), 2, 65536, 4096);
        byte[] sup = new byte[SUPER], data = new byte[MIB];
        random.nextBytes(sup);
        random.nextBytes(data);
        System.arraycopy(head, 0, sup, 0, head.length);
        disk("super", sup);
        disk(Spare.DATA, data);
        disk("cache", new byte[CACHE]);
        disk("misc", new byte[MIB]);
        disk("recovery", new byte[4096]);
        put(d.mapper("system_gsi"), image);
        put(SpareCheck.SKIPPED, "/product\n/cache\n".getBytes(StandardCharsets.US_ASCII));
        put(Profile.XGIMICONFIG + "/G0058/system.ini", new byte[1]);
        d.stack = List.of("system_gsi");
        d.running.put("cache", "/metadata");
        d.free.put("/metadata", 100L * MIB);
        d.held.put("/metadata", this::toDisk);
        d.halKind = "none";
        String[][] props = {{"ro.boot.xgimi.modelname", "G0058"}, {"ro.xgimi.product.name", "Product_dayao"}, {"ro.vendor.build.version.incremental", "v1.7.116"},
                {"ro.gsid.image_running", "1"}, {"ro.gsid.dsu_slot", "dsu"}, {"ro.boot.verifiedbootstate", "orange"}, {"ro.boot.dynamic_partitions", "true"},
                {"ro.lumen.device", "play6"}, {"ro.lumen.version", "1.0.11"}, {"ro.serialno", "SERIAL"}};
        for (String[] p : props) d.props.put(p[0], p[1]);
    }

    static Lp.Metadata table() {
        Lp.Metadata m = new Lp.Metadata();
        m.major = 10; m.minor = 0; m.headerSize = 128; m.rawHeader = new byte[128];
        m.parts.add(SuperHead.part("system", "main", 2048, 12 * 1024));
        m.parts.add(SuperHead.part("vendor", "main", 2048 + 12 * 1024, 8 * 1024));
        for (String name : new String[] {"default", "main"}) { Lp.Group g = new Lp.Group(); g.name = name; m.groups.add(g); }
        Lp.BlockDevice b = new Lp.BlockDevice();
        b.firstLogicalSector = 2048; b.alignment = MIB; b.size = SUPER; b.name = "super";
        m.bdevs.add(b);
        return m;
    }

    /** the table of the version before: a smaller system, and the vendor behind it */
    static byte[] older() throws Lp.LpException {
        Lp.Metadata m = table();
        m.parts.set(0, SuperHead.part("system", "main", 2048, 8 * 1024));
        return Lp.serialize(m);
    }

    /** the second table, both copies of it */
    void beside(byte[] table) throws Exception {
        byte[] sup = disk("super");
        for (long at : Lp.slotOffsets(Lp.geometry(head), 1)) System.arraycopy(table, 0, sup, (int) at, table.length);
        disk("super", sup);
    }

    private void toDisk() throws IOException { disk("cache", Mkfs.image(d.f("/metadata"), CACHE, "-t", "ext4", "-b", "4096", "-O", "^has_journal", "-I", "256")); }

    void put(String path, byte[] b) throws IOException {
        d.f(path).getParentFile().mkdirs();
        Files.write(d.f(path).toPath(), b);
    }

    void disk(String partition, byte[] b) throws IOException { put(d.byName(partition), b); }

    byte[] disk(String partition) throws IOException { return Files.readAllBytes(d.f(d.byName(partition)).toPath()); }

    String check() {
        run("check");
        return d.prop("sys.lumen.dsu.plan");
    }

    String report() throws IOException { return Files.readString(new File(d.workDir(), "report.txt").toPath()); }

    int run(String... cmd) {
        return RootMain.run(d, cmd[0], cmd.length > 1 ? cmd[1] : null, "", new PrintStream(new ByteArrayOutputStream()));
    }

    /**
     * What the projector would start now: the first stage reads the first copy of the first table, and the second one if that is broken. "stock", with "empty " before it when
     * Android would format the data, "Lumen OS" with all of its bytes and empty data, else what is wrong.
     */
    String starts() throws Exception {
        byte[] sup = disk("super"), data = disk(Spare.DATA);
        boolean empty = Arrays.equals(Arrays.copyOf(data, Spare.DATA_HEAD), new byte[Spare.DATA_HEAD]);
        Lp.Metadata t = Lp.slotOrNull(sup, 0, false);
        if (t == null) t = Lp.readSlot(sup, 0, true);
        Lp.Partition system = t.find("system"), vendor = t.find("vendor");
        if (vendor.extents.size() != 1 || vendor.extents.get(0).targetSource != 0 || vendor.extents.get(0).targetData != 2048 + 12 * 1024) return "another vendor";
        if (system.extents.get(0).targetSource == 0) return (empty ? "empty " : "") + (t.sha256.equals(Lp.readSlot(head, 0, false).sha256) ? "stock" : "another table");
        byte[] cache = disk("cache"), found = new byte[0];
        for (Lp.Extent e : system.extents) {
            if (!t.bdevs.get(e.targetSource).name.equals("cache")) return "a system on " + t.bdevs.get(e.targetSource).name;
            found = Bin.join(found, Bin.slice(cache, (int) (e.targetData * 512), (int) (e.numSectors * 512)));
        }
        if (!Arrays.equals(found, image)) return "a damaged Lumen OS";
        return empty ? "Lumen OS" : "Lumen OS with the data of the stock";
    }
}
