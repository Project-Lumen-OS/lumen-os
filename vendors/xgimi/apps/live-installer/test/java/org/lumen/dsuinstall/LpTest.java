// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.lumen.areas.Bin;
import org.lumen.areas.Lp;
import org.lumen.areas.SuperHead;

/** The tables of super as Android has them: every field is read and written, and a damaged one is refused. */
@ExtendWith(FreshFolder.class)
final class LpTest {
    private static String described(Lp.Metadata m) {
        List<String> out = new ArrayList<>();
        out.add(m.major + "." + m.minor + " " + m.headerSize + " " + m.flags);
        for (Lp.Partition p : m.parts) {
            List<String> ext = new ArrayList<>();
            for (Lp.Extent e : p.extents) ext.add(e.numSectors + ":" + e.targetType + ":" + e.targetData + ":" + e.targetSource);
            out.add("partition " + p.name + " " + p.group + " " + p.attributes + " [" + String.join(" ", ext) + "]");
        }
        for (Lp.Group g : m.groups) out.add("group " + g.name + " " + g.flags + " " + g.maxSize);
        for (Lp.BlockDevice b : m.bdevs) out.add("device " + b.name + " " + b.firstLogicalSector + " " + b.alignment + " " + b.alignmentOffset + " " + b.size + " " + b.flags);
        return String.join("; ", out);
    }

    /** a table with something in every field; {@code r} decides about its size */
    private static Lp.Metadata full(Random r) {
        Lp.Metadata m = new Lp.Metadata();
        m.major = 10; m.minor = r.nextInt(3); m.headerSize = new int[] {128, 132, 256}[r.nextInt(3)];
        m.rawHeader = new byte[m.headerSize];
        r.nextBytes(m.rawHeader);
        m.flags = m.headerSize == 128 ? 0 : 1 + r.nextInt(1 << 30);
        for (int i = 0; i < 1 + r.nextInt(4); i++) {
            Lp.Group g = new Lp.Group();
            g.name = "group" + i; g.flags = 1 + r.nextInt(1 << 30); g.maxSize = 1 + (r.nextLong() >>> 8);
            m.groups.add(g);
        }
        for (int i = 0; i < 1 + r.nextInt(6); i++) {
            Lp.Partition p = SuperHead.part("partition_" + i, "group" + r.nextInt(m.groups.size()), 0, 0);
            p.attributes = 1 + r.nextInt(1 << 30);
            for (int k = r.nextInt(4); k > 0; k--) p.extents.add(new Lp.Extent(1 + (r.nextLong() >>> 20), r.nextInt(2), 1 + (r.nextLong() >>> 20), 1 + r.nextInt(9)));
            m.parts.add(p);
        }
        for (int i = 0; i < 1 + r.nextInt(3); i++) {
            Lp.BlockDevice b = new Lp.BlockDevice();
            b.name = "device" + i; b.firstLogicalSector = 1 + (r.nextLong() >>> 20); b.alignment = 1 + r.nextInt(1 << 30); b.alignmentOffset = 1 + r.nextInt(1 << 30);
            b.size = 1 + (r.nextLong() >>> 8); b.flags = 1 + r.nextInt(1 << 30);
            m.bdevs.add(b);
        }
        return m;
    }

    /**
     * Every field of a table is read and written as liblp does it. The digest is the one of what the first prototype said about the same tables, a program in Python that knew nothing of this one and
     * wrote all six tables of a stock HB and X50 byte for byte: whoever changes a table here changes what Android reads.
     */
    @Test
    void theTablesAreThoseOfTheFirstPrototype() throws Exception {
        Random r = new Random(3);
        StringBuilder all = new StringBuilder();
        for (int i = 0; i < 60; i++) {
            Lp.Metadata m = full(r);
            byte[] blob = Lp.serialize(m);
            Lp.Metadata back = Lp.parse(blob, 0, blob.length);
            assertThat(described(back)).isEqualTo(described(m));
            assertThat(Lp.serialize(back)).isEqualTo(blob);
            // inside of something larger, as in super
            byte[] in = new byte[blob.length + 700];
            System.arraycopy(blob, 0, in, 512, blob.length);
            assertThat(described(Lp.parse(in, 512, in.length - 512))).isEqualTo(described(m));
            assertThat(back.sha256).isEqualTo(Bin.hex(Bin.sha256(blob)));
            all.append(back.sha256).append(" True ").append(described(m)).append('\n');
        }
        assertThat(Bin.hex(Bin.sha256(all.toString().trim().getBytes(StandardCharsets.US_ASCII)))).isEqualTo("fbca2ff6d6bc17c5e835ef72ec04fe5b61aa4b5f0f4875fd25901c59b9e6cbbe");
    }

    // ------------------------------------------------------------------------------------------------ damaged tables

    private static void refused(String why, org.junit.jupiter.api.function.Executable x) { assertThat(assertThrows(Lp.LpException.class, x)).hasMessageThat().contains(why); }

    /** a geometry with these words and the right checksum over its first {@code size} bytes */
    private static byte[] geometry(int size, long max, long slots) {
        byte[] head = new byte[Lp.RESERVED + Lp.GEOMETRY_SIZE], g = new byte[Math.max(size, 52)];
        Bin.put32le(g, 0, Lp.GEOMETRY_MAGIC); Bin.put32le(g, 4, size); Bin.put32le(g, 40, max); Bin.put32le(g, 44, slots); Bin.put32le(g, 48, 4096);
        System.arraycopy(Bin.sha256(Arrays.copyOf(g, size)), 0, g, 8, 32);
        System.arraycopy(g, 0, head, Lp.RESERVED, Math.min(g.length, Lp.GEOMETRY_SIZE));
        return head;
    }

    @Test
    void aGeometryHasToMakeSense() throws Exception {
        for (int size : new int[] {52, 4096}) assertThat(Lp.geometry(geometry(size, 65536, 3)).maxSize).isEqualTo(65536);
        for (int slots : new int[] {1, 2, 3}) assertThat(Lp.geometry(geometry(52, 512, slots)).slotCount).isEqualTo(slots);
        assertThat(Lp.geometry(Arrays.copyOf(geometry(52, 65536, 3), Lp.RESERVED + 52)).blockSize).isEqualTo(4096);
        refused("super head too short", () -> Lp.geometry(Arrays.copyOf(geometry(52, 65536, 3), Lp.RESERVED + 51)));
        refused("no LP geometry (magic 0x00000000)", () -> Lp.geometry(new byte[Lp.RESERVED + Lp.GEOMETRY_SIZE]));
        for (int size : new int[] {51, 4097}) refused("bad geometry size " + size, () -> Lp.geometry(geometry(size, 65536, 3)));
        for (long[] odd : new long[][] {{0, 3}, {65536 + 256, 3}, {0x80000000L, 3}, {65536, 0}, {65536, 4}}) refused("odd geometry", () -> Lp.geometry(geometry(52, odd[0], odd[1])));
        byte[] bad = geometry(52, 65536, 3);
        bad[Lp.RESERVED + 48] ^= 1;
        refused("geometry checksum mismatch", () -> Lp.geometry(bad));
    }

    /** {primary, backup} of each slot, one after the other behind the two copies of the geometry */
    @Test
    void whereTheTablesAre() throws Exception {
        Lp.Geometry g = Lp.geometry(geometry(52, 65536, 3));
        long base = 4096 + 2 * 4096;
        for (int slot = 0; slot < 3; slot++) assertThat(Lp.slotOffsets(g, slot)).isEqualTo(new long[] {base + slot * 65536L, base + (3 + slot) * 65536L});
        assertThat(Lp.metadataAreaBytes(g)).isEqualTo(base + 6 * 65536L);
        for (int slot : new int[] {-1, 3}) refused("slot " + slot + " not in 0..2", () -> Lp.slotOffsets(g, slot));
        byte[] head = Updates.z9xHead(1);
        assertThat(Lp.readSlot(head, 2, true).parts).hasSize(8);
        refused("super head too short for slot 2", () -> Lp.readSlot(Arrays.copyOf(head, head.length - 1), 2, true));
        assertThat(Arrays.asList(Lp.slotIndex("_a"), Lp.slotIndex("_b"))).containsExactly(0, 1).inOrder();
        refused("bad slot suffix _c", () -> Lp.slotIndex("_c"));
    }

    private interface Patch { void on(byte[] header, byte[] tables); }

    /** a table with this change and right checksums again */
    private static byte[] patched(Patch p) throws Exception {
        Lp.Metadata m = Lp.readSlot(Updates.z9xHead(1), 0, false);
        byte[] blob = Lp.serialize(m), h = Arrays.copyOf(blob, m.headerSize), t = Arrays.copyOfRange(blob, m.headerSize, blob.length);
        p.on(h, t);
        System.arraycopy(Bin.sha256(t), 0, h, 48, 32);
        Arrays.fill(h, 12, 44, (byte) 0);
        System.arraycopy(Bin.sha256(h), 0, h, 12, 32);
        System.arraycopy(h, 0, blob, 0, h.length);
        System.arraycopy(t, 0, blob, h.length, t.length);
        return blob;
    }

    private static void damaged(String why, Patch p) throws Exception {
        byte[] b = patched(p);
        refused(why, () -> Lp.parse(b, 0, b.length));
    }

    @Test
    void aDamagedTableIsNeverRead() throws Exception {
        byte[] good = patched((h, t) -> { });
        int parts = 8, extents = 4, groups = 3;
        assertThat(Lp.parse(good, 0, good.length).parts).hasSize(parts);
        Lp.Metadata nothing = new Lp.Metadata();
        nothing.major = 10; nothing.headerSize = 128; nothing.rawHeader = new byte[128];
        assertThat(Lp.parse(Lp.serialize(nothing), 0, 128).parts).isEmpty();
        for (int at : new int[] {20, 100, 255}) { byte[] b = good.clone(); b[at] ^= 1; refused("header checksum mismatch", () -> Lp.parse(b, 0, b.length)); }
        byte[] last = good.clone();
        last[last.length - 1] ^= 1;
        refused("tables checksum mismatch", () -> Lp.parse(last, 0, last.length));
        refused("short metadata", () -> Lp.parse(good, 0, 127));
        refused("bad header size 256", () -> Lp.parse(good, 0, 255));
        refused("tables outside the metadata area", () -> Lp.parse(good, 0, good.length - 1));
        byte[] magic = good.clone();
        magic[0] ^= 1;
        refused("bad metadata header magic", () -> Lp.parse(magic, 0, magic.length));
        damaged("unsupported LP version 11.2", (h, t) -> Bin.put16le(h, 4, 11));
        damaged("bad header size 127", (h, t) -> Bin.put32le(h, 8, 127));
        for (int i = 0; i < 4; i++) {
            int table = i;
            damaged("table " + i + " entry size", (h, t) -> Bin.put32le(h, 88 + 12 * table, 1));
            damaged("table " + i + " outside tables", (h, t) -> Bin.put32le(h, 84 + 12 * table, 1000));
        }
        // one entry more than there is room for: the last table ends where the tables end
        damaged("table 3 outside tables", (h, t) -> Bin.put32le(h, 84 + 36, 2));
        // the first partition names extents, or a group, that do not exist
        damaged("bad partition entry system_a", (h, t) -> Bin.put32le(t, 40, extents));
        damaged("bad partition entry system_a", (h, t) -> Bin.put32le(t, 40, -1));
        damaged("bad partition entry system_a", (h, t) -> Bin.put32le(t, 44, extents + 1));
        damaged("bad partition entry system_a", (h, t) -> Bin.put32le(t, 44, -1));
        damaged("bad partition entry system_a", (h, t) -> Bin.put32le(t, 48, groups));
        damaged("bad partition entry system_a", (h, t) -> Bin.put32le(t, 48, -1));
        assertThat(Lp.parse(patched((h, t) -> Bin.put32le(t, 44, extents)), 0, good.length).parts.get(0).extents).hasSize(extents);
    }

    @Test
    void whatCannotBeWritten() throws Exception {
        Lp.Metadata m = Lp.readSlot(Updates.z9xHead(1), 0, false);
        m.parts.get(0).name = "p".repeat(35);
        assertThat(Lp.parse(Lp.serialize(m), 0, Lp.serialize(m).length).parts.get(0).name).hasLength(35);
        m.parts.get(0).name = "p".repeat(36);
        refused("name too long", () -> Lp.serialize(m));
        m.parts.get(0).name = "system_a";
        m.parts.get(0).group = "nobody";
        refused("partition system_a names a missing group nobody", () -> Lp.serialize(m));
        m.parts.get(0).group = "default";
        m.rawHeader = new byte[128];
        refused("raw header size mismatch", () -> Lp.serialize(m));
    }

}
