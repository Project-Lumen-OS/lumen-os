// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.lumen.dsuinstall.StockSet.BANNER;
import static org.lumen.dsuinstall.StockSet.set;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.HashMap;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.lumen.areas.Bin;
import org.lumen.areas.Blk;
import org.lumen.areas.Ext4;
import org.lumen.areas.Lp;

/**
 * The readers against files of real projectors. XGIMI's files are never in the tree, so each test runs only for somebody who has them and
 * names their place in the variable of the test: ./gradlew :live-installer:test --tests '*RealStockTest'
 */
@ExtendWith(FreshFolder.class)
final class RealStockTest {
    private static File given(String variable) {
        String place = System.getenv(variable);
        assumeTrue(place != null && !place.isEmpty(), variable + " is not set");
        return new File(place);
    }

    @BeforeEach
    void theBuildsOfTheMadeUpImages() { StockBuilds.builds = StockSet.builds(); }

    @AfterEach
    void theShippedBuilds() { StockBuilds.builds = StockBuilds.TABLE; }

    /** LF_SUPER_HEADS: a folder with the first MiB of super of any projector (*.bin). Every copy of the table is written back byte for byte. */
    @Test
    void everyTableIsWrittenBackByteForByte() throws Exception {
        for (File f : given("LF_SUPER_HEADS").listFiles((d, n) -> n.endsWith(".bin"))) {
            byte[] head = Files.readAllBytes(f.toPath());
            Lp.Geometry g = Lp.geometry(head);
            for (int slot = 0; slot < g.slotCount; slot++)
                for (int copy = 0; copy < 2; copy++) {
                    int at = (int) Lp.slotOffsets(g, slot)[copy];
                    byte[] blob = Lp.serialize(Lp.readSlot(head, slot, copy == 1));
                    assertWithMessage(f.getName() + " slot " + slot + " copy " + copy).that(blob).isEqualTo(Arrays.copyOfRange(head, at, at + blob.length));
                }
        }
    }

    /**
     * LF_SLOT_PARTS: tvconfig, tvservice and bootdata of units, cut down by {@link TrimPart}, and parts.txt with a line for each: name with
     * slot, file, bytes, sha256 of the whole partition, sha256 of its mark, stock version.
     */
    @Test
    void theMarksAndTheKnownBytesNameTheSameBuild() throws Exception {
        File dir = given("LF_SLOT_PARTS"), root = Installs.dir(), byName = new File(root, "dev/block/by-name");
        StockBuilds.builds = StockBuilds.TABLE;
        assertThat(byName.mkdirs()).isTrue();
        for (String l : Files.readAllLines(new File(dir, "parts.txt").toPath())) {
            if (l.isEmpty() || l.startsWith("#")) continue;
            String[] f = l.trim().split("\\s+");
            String part = f[0].substring(0, f[0].length() - 2), slot = f[0].substring(f[0].length() - 2);
            Files.createSymbolicLink(new File(byName, f[0]).toPath(), new File(dir, f[1]).toPath());
            SlotPart sp = SlotPart.of(new FakeDevice(root), Scenario.Z9X, "G0082", part, slot);
            assertWithMessage(f[0]).that(sp.bytes + " " + sp.version + " " + sp.via).isEqualTo(f[2] + " " + f[5] + " mark " + f[4]);
            assertWithMessage(f[0]).that(KnownParts.find("z9x", "G0082", part, sp.bytes, f[3], new HashMap<>()).version).isEqualTo(f[5]);
        }
    }

    private static byte[] kernel(String version) throws Exception { return Files.readAllBytes(new File(given("LF_KERNELS"), "boot_" + version + ".img").toPath()); }

    /** LF_KERNELS: boot_6.15.19.img, boot_6.15.58.img and boot_6.15.62.img of the official updates. The facts are those of another reader. */
    @Test
    void theFactsOfTheOfficialKernels() throws Exception {
        for (String v : StockSet.BUILDS.keySet()) {
            File f = new File(Installs.dir(), "boot");
            Files.write(f.toPath(), kernel(v));
            try (Blk b = new Blk.Raf(f.getPath(), false, 0)) {
                Kernel k = Kernel.of(b);
                assertWithMessage(v).that(k.release + " " + k.stamp).isEqualTo("5.15.167-android14-11-g6af14f615a75-dirty #1 SMP PREEMPT Wed Aug 20 13:52:29 HKT 2025");
                assertWithMessage(v).that(k.config).isEqualTo("f85b4516915dc924bd8ec9fcabb4f7dc808b5cc2efd6dc6744cf1c9ae31c75ea");
                assertWithMessage(v).that(k.symbols + " " + k.abi).isEqualTo("14526 c7ebe1f0e7ad060057784c44ae621b7601827aeaa5ab05f6b756f9eabdc421ac");
            }
        }
    }

    /** LF_KERNELS: every pair of the official kernels works, the factory kernel differs only in the name of the time zone, one checksum refuses */
    @Test
    void theOfficialKernelsBesideEachOther() throws Exception {
        for (String[] pair : new String[][] {{"6.15.58", "6.15.62"}, {"6.15.62", "6.15.58"}, {"6.15.58", "6.15.19"}}) {
            Scenario s = Installs.z9xAt(pair[0]);
            set(s, "_a", pair[0], null, BANNER);
            set(s, "_b", pair[1], null, BANNER);
            byte[] other = kernel(pair[1]);
            if (pair[1].equals("6.15.19")) other = new String(other, StandardCharsets.ISO_8859_1).replace("13:52:29 HKT 2025", "13:52:29 CST 2025").getBytes(StandardCharsets.ISO_8859_1);
            s.put(s.d.byName("boot_a"), kernel(pair[0]));
            s.put(s.d.byName("boot_b"), other);
            assertWithMessage(pair[0] + " and " + pair[1]).that(Installs.plan(s).otherStock).isEqualTo(pair[1]);
            other[2048 + 0x19c37a8 + 4 * 100] ^= 1;     // the checksum of symbol 100
            s.put(s.d.byName("boot_b"), other);
            assertWithMessage(pair[0] + " and " + pair[1] + " with another checksum").that(Installs.plan(s).otherStock).isNull();
        }
    }

    /** LF_STOCK_VNDK_APEX: com.android.vndk.current.apex of a Z9X on 6.15.58. The two libraries are those of the image's list. */
    @Test
    void theLibrariesOfTheStockApex() throws Exception {
        Apex.Payload pl = Apex.payload(given("LF_STOCK_VNDK_APEX"), Installs.dir());
        assertThat(Apex.nameOf(given("LF_STOCK_VNDK_APEX"))).isEqualTo("com.android.vndk.v34");
        Ext4 x = Ext4.open(pl.file(), pl.offset(), pl.size());
        String from = "/apex/com.android.vndk.v34/";
        int n = 0;
        for (Blobs.Line l : Blobs.parse(new String(Files.readAllBytes(new File(System.getProperty("lumen.root"), "release/ota/image/blobs_allow.txt").toPath()), StandardCharsets.UTF_8)).lines) {
            if (!l.src.startsWith(from)) continue;
            Ext4.Inode at = x.root();
            for (String c : l.src.substring(from.length()).split("/")) at = x.inode(x.child(at, c));
            assertWithMessage(l.src).that(Bin.hex(Bin.sha256(x.read(at, 64L << 20)))).isEqualTo(l.sha256);
            n++;
        }
        assertThat(n).isEqualTo(2);
    }
}
