// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.lumen.dsuinstall.Installs.failing;
import static org.lumen.dsuinstall.Installs.hb;
import static org.lumen.dsuinstall.Installs.untouched;
import static org.lumen.dsuinstall.Installs.x50At;
import static org.lumen.dsuinstall.Installs.z9x;

import java.io.File;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.function.Executable;
import org.lumen.areas.Blk;
import org.lumen.areas.Lp;
import org.lumen.areas.Sectors;
import org.lumen.areas.SuperHead;
import org.lumen.fwcopy.FwModel;
import org.lumen.fwcopy.FwSet;
import org.lumen.privacy.Choice;

/**
 * The last question before a write: is it in the plan that the user has confirmed? Each test takes one rule. Many rules refuse the same write
 * twice, by the plan and by the guard, so the tests also hand the guard a plan that is wrong. The boot areas are in FirstStageTest.
 */
@ExtendWith(FreshFolder.class)
final class WriteGuardTest {
    private static final String BY_NAME = "/dev/block/by-name/", MAPPER = "/dev/block/mapper/";

    private Scenario s;
    private Engine e;
    private Plan p;
    private WriteGuard g;

    /** the guard over the checked plan of this projector */
    private void on(Scenario projector) {
        s = projector;
        e = new Engine(s.d, null);
        p = e.check();
        assertThat(failing(p)).isNull();
        g = new WriteGuard(e.d, p);
    }

    private String why(String partition, long off, long len) { return g.why(BY_NAME + partition, off, len); }

    /** refused before the switch and after it, when the stock slot is no longer the one that starts */
    private String refused(Executable x) {
        String why = null;
        for (boolean switched : new boolean[] {true, false}) {
            g.switched = switched;
            Engine.Failure f = assertThrows(Engine.Failure.class, x);
            assertThat(f.step + " " + f.stockSafe).isEqualTo("guard " + !switched);
            why = f.getMessage();
        }
        return why;
    }

    /** refused at a step that only comes before the switch */
    private static String early(Executable x) {
        Engine.Failure f = assertThrows(Engine.Failure.class, x);
        assertThat(f.step + " " + f.stockSafe).isEqualTo("guard true");
        return f.getMessage();
    }

    // ------------------------------------------------------------------------------------------------ what a plan is

    @Test
    void withoutAWholePlanNothingIsWritten() throws Exception {
        List<java.util.function.Consumer<Plan>> broken = Arrays.asList(q -> q.profile = null, q -> q.lp = null, q -> q.s = null, q -> q.t = null, q -> q.t = q.s);
        for (int i = 0; i < broken.size(); i++) {
            on(hb());
            assertThat(why("misc", 0, 2048)).isNull();
            broken.get(i).accept(p);
            assertWithMessage("plan " + i).that(why("misc", 0, 2048)).isEqualTo("no confirmed plan");
        }
    }

    @Test
    void aWriteHasAPlaceAndALength() throws Exception {
        on(hb());
        assertThat(why("vbmeta_b", -1, 4096)).startsWith("odd write");
        assertThat(why("vbmeta_b", 0, 0)).startsWith("odd write");
        assertThat(why("vbmeta_b", 0, -1)).startsWith("odd write");
        assertThat(why("vbmeta_b", 0, 1)).isNull();
    }

    /** a refusal stops the install; after the switch the stock slot is no longer the one that starts */
    @Test
    void aRefusalStopsTheInstall() throws Exception {
        on(hb());
        g.allow(BY_NAME + "misc", 0, 2048);
        Engine.Failure f = assertThrows(Engine.Failure.class, () -> g.allow(BY_NAME + "boot_a", 0, 4096));
        assertThat(f.step + " " + f.stockSafe).isEqualTo("guard true");
        g.switched = true;
        assertThat(assertThrows(Engine.Failure.class, () -> g.allow(BY_NAME + "boot_a", 0, 4096)).stockSafe).isFalse();
    }

    // ------------------------------------------------------------------------------------------------ which partitions

    /** the names that no plan opens, in either slot, for every model */
    @Test
    void whatIsNeverWritten() throws Exception {
        on(z9x());
        for (String n : new String[] {"init_boot", "vendor_boot", "recovery", "uenv", "xgimicri", "xgimisps", "xgimidatabase", "persist", "project_id",
                "tvcertificate", "tvcustomer", "frp", "vendor", "vendor_dlkm", "odm", "product", "system_ext", "system", "metadata", "userdata", "cache",
                "mmcblk0", "mmcblk0boot0", "mmcblk0boot1", "mmcblk7"})
            for (String slot : new String[] {"", "_a", "_b"}) {
                p.copy.add(n);
                assertThat(why(n + slot, 0, 4096)).isEqualTo(n + slot + " is never written by this installer");
            }
        for (FwModel m : FwModel.ALL) {
            assertWithMessage(m.family).that(FwSet.of(m, null).copy()).containsNoneIn(Profile.NEVER_WRITE);
            assertWithMessage(m.family).that(FwSet.of(m, null).copy()).containsNoneIn(FwSet.NEVER);
        }
    }

    /** only partitions by name: no raw device, and of the device-mapper only the three of the installer */
    @Test
    void whichDevices() throws Exception {
        on(hb());
        assertThat(g.why("/dev/block/mmcblk0p20", 0, 4096)).isEqualTo("/dev/block/mmcblk0p20 is not a partition by name");
        for (String own : new String[] {"lumen_dsu_system", "lumen_dsu_blobs", "lumen_dsu_gapps"}) assertWithMessage(own).that(g.why(MAPPER + own, 0, 4096)).isNull();
        for (String other : new String[] {"system_a", "system_b", "vendor_a", "lumen_dsu_check", ""})
            assertThat(g.why(MAPPER + other, 0, 4096)).isEqualTo("device-mapper device " + other + " is not one of the install's own");
    }

    /** nothing of the stock slot, before the switch and after it, but its vbmeta */
    @Test
    void theStockSlotStaysAsItIs() throws Exception {
        for (Scenario projector : new Scenario[] {z9x(), x50At("G0111", "1.3.38")}) {
            on(projector);
            for (boolean switched : new boolean[] {false, true}) {
                g.switched = switched;
                for (String n : FwModel.of(p.model).pairs) if (!n.equals("vbmeta")) assertThat(why(n + "_a", 0, 4096)).isEqualTo(n + "_a belongs to the stock slot a");
            }
        }
    }

    /** the stock vbmeta opens with the switch, when the plan has it, from its start */
    @Test
    void theStockVbmetaOnlyAfterTheSwitch() throws Exception {
        on(hb());
        int all = p.vbmetaStockNew.length;
        assertThat(why("vbmeta_a", 0, all)).isEqualTo("vbmeta_a of stock: only after slot b read back active");
        g.switched = true;
        assertThat(why("vbmeta_a", 0, all)).isNull();
        assertThat(why("vbmeta_a", 64, 4)).isEqualTo("vbmeta_a: only the header");
        Files.write(s.d.f(s.d.byName("vbmeta_a")).toPath(), Avb.withFlags(s.read("vbmeta_a"), 3));
        on(s);
        g.switched = true;
        assertThat(why("vbmeta_a", 0, all)).isEqualTo("vbmeta_a of stock is not in the plan (flags 3 already)");
    }

    @Test
    void theNewVbmetaAsAWhole() throws Exception {
        on(hb());
        assertThat(why("vbmeta_b", 0, p.vbmetaNew.length)).isNull();
        assertThat(why("vbmeta_b", 64, 4)).isEqualTo("vbmeta_b: only the whole header");
    }

    /** a file of XGIMI only when the list of the plan, the set of the model and the plan of the copy all have it, and not a byte past its end */
    @Test
    void whichFilesOfXgimi() throws Exception {
        on(z9x());
        assertThat(p.copy).containsExactly("optee", "owl", "satf", "vbmeta_system", "xgimiconfig");
        for (String n : p.copy) {
            long size = s.d.size(BY_NAME + n + "_b");
            assertWithMessage(n).that(why(n + "_b", 0, size)).isNull();
            assertWithMessage(n).that(why(n + "_b", size - 4096, 4096)).isNull();
            assertThat(why(n + "_b", size - 4096, 4097)).isEqualTo(n + "_b: outside the planned copy");
            assertThat(why(n, 0, 4096)).isEqualTo(n + " is not in the plan");
        }
        for (String n : new String[] {"boot", "mboot", "rom_emmc_boot", "armfw"}) assertThat(why(n + "_b", 0, 4096)).isEqualTo(n + "_b is not in the plan");
        // the list alone opens nothing: boot is the same in both slots, armfw is no partition of this model
        p.copy.addAll(Arrays.asList("boot", "armfw"));
        assertThat(why("boot_b", 0, 4096)).isEqualTo("boot_b: outside the planned copy");
        assertThat(why("armfw_b", 0, 4096)).isEqualTo("armfw_b is not in the plan");
        p.copy.remove("optee");
        assertThat(why("optee_b", 0, 4096)).isEqualTo("optee_b is not in the plan");
        FwSet set = p.fwSet;
        p.fwSet = null;
        assertThat(why("owl_b", 0, 4096)).isEqualTo("owl_b is not in the plan");
        p.fwSet = set;
        p.fw = null;
        assertThat(why("owl_b", 0, 4096)).isEqualTo("owl_b: outside the planned copy");
    }

    // ------------------------------------------------------------------------------------------------ misc and super

    /** the request for the wipe and the answer about statistics, not the A/B block between them and not the message of the boot HAL */
    @Test
    void whichBytesOfMisc() throws Exception {
        on(hb());
        assertThat(why("misc", 0, 2048)).isNull();
        assertThat(why("misc", Choice.MISC_OFFSET, Choice.MISC_SIZE)).isNull();
        for (long[] w : new long[][] {{0, 2049}, {0, 4096}, {1, 2047}, {2048, 32}, {32 * 1024, 64}, {Choice.MISC_OFFSET, Choice.MISC_SIZE + 1},
                {Choice.MISC_OFFSET, Choice.MISC_SIZE - 1}, {Choice.MISC_OFFSET + 1, Choice.MISC_SIZE}})
            assertWithMessage(w[0] + "+" + w[1]).that(why("misc", w[0], w[1])).startsWith("misc: only the boot request");
    }

    /** the two copies of the table of slot b, each from its start and never longer than it is */
    @Test
    void whichBytesOfSuper() throws Exception {
        on(hb());
        int one = p.lp.metadataMaxSize;
        for (long copy : new long[] {p.lp.primaryOffset, p.lp.backupOffset}) {
            assertThat(why("super", copy, p.lp.blob.length)).isNull();
            assertThat(why("super", copy, one)).isNull();
            assertThat(why("super", copy, one + 1)).isEqualTo("super: " + (one + 1) + " bytes > one metadata copy");
            assertThat(why("super", copy + 4096, 4096)).isEqualTo("super: only slot 1's LP metadata");
        }
        Lp.Geometry geo = Lp.geometry(p.head);
        for (int slot : new int[] {0, 2}) for (long o : Lp.slotOffsets(geo, slot)) assertThat(why("super", o, 4096)).isEqualTo("super: only slot 1's LP metadata");
        for (long o : new long[] {0, 4096, 1L << 20, p.lp.placed.get("system_b").offsetBytes()}) assertThat(why("super", o, 4096)).isEqualTo("super: only slot 1's LP metadata");
    }

    /** a plan that names the wrong slot or place is stopped by the table on the projector itself */
    @Test
    void aWrongPlanNeverReachesAnotherTable() throws Exception {
        on(hb());
        long right = p.lp.primaryOffset;
        Lp.Geometry geo = Lp.geometry(p.head);
        for (int slot : new int[] {0, 2})
            for (int copy = 0; copy < 2; copy++) {
                p.lp.primaryOffset = Lp.slotOffsets(geo, slot)[copy];
                assertThat(why("super", p.lp.primaryOffset, 4096)).isEqualTo("super: overlaps metadata slot " + slot);
            }
        // from the last sector of the running slot's copy into that of slot b, and the other way round
        p.lp.primaryOffset = right - 512;
        assertThat(why("super", p.lp.primaryOffset, 1024)).isEqualTo("super: overlaps metadata slot 0");
        p.lp.primaryOffset = right + 512;
        assertThat(why("super", p.lp.primaryOffset, geo.maxSize)).isEqualTo("super: overlaps metadata slot 2");
        assertThat(why("super", p.lp.primaryOffset, geo.maxSize - 512)).isEqualTo("super: not at a metadata copy of slot 1");
        p.lp.primaryOffset = right;
        assertThat(why("super", right, geo.maxSize)).isNull();

        p.lp.targetSlot = 0;
        assertThat(why("super", right, 4096)).isEqualTo("super: the plan's metadata slots are wrong");
        p.lp.targetSlot = 1;
        p.lp.sourceSlot = 1;
        assertThat(why("super", right, 4096)).isEqualTo("super: the plan's metadata slots are wrong");
        p.lp.sourceSlot = 0;
        p.head = new byte[p.head.length];
        assertThat(why("super", right, 4096)).startsWith("super: no LP geometry");
    }

    // ------------------------------------------------------------------------------------------------ the space in super

    private void place(String partition, long start, long sectors) { p.lp.placed.put(partition, new Sectors(start, sectors)); }

    private static List<Sectors> extent(long start, long sectors) { return List.of(new Sectors(start, sectors)); }

    /** a device over exactly the planned space, each under its own name */
    @Test
    void whichSpace() throws Exception {
        on(z9x());
        GoogleKit.yes(s);
        on(s);
        for (String[] n : new String[][] {{"lumen_dsu_system", "system_b"}, {"lumen_dsu_blobs", "lumen_blobs_b"}, {"lumen_dsu_gapps", "lumen_gapps_addon_b"}}) {
            Sectors at = p.lp.placed.get(n[1]);
            long a = at.start(), k = at.count();
            g.allowDm(n[0], extent(a, k));
            for (List<Sectors> other : List.of(extent(a + 8, k), extent(a - 8, k), extent(a, k + 8), extent(a, k - 8), List.<Sectors>of(),
                    List.of(new Sectors(a, k), new Sectors(a + k, 8))))
                assertThat(refused(() -> g.allowDm(n[0], other))).isEqualTo("refused " + n[0] + ": not exactly the planned extent of " + n[1]);
            p.lp.placed.remove(n[1]);
            assertThat(refused(() -> g.allowDm(n[0], extent(a, k)))).contains("not exactly the planned extent");
        }
        assertThat(refused(() -> g.allowDm("system_a", extent(2048, 8)))).isEqualTo("refused a writable device-mapper device system_a");
        p.lp = null;
        assertThat(refused(() -> g.allowDm("lumen_dsu_system", extent(2048, 8)))).contains("not exactly the planned extent");
    }

    /** a plan over the stock is stopped by the running table: one sector is too much, side by side is fine */
    @Test
    void neverOverTheStock() throws Exception {
        on(hb());
        for (Lp.Partition q : Lp.readSlot(p.head, 0, false).parts) {
            if (q.extents.isEmpty()) continue;
            long a = q.extents.get(0).targetData, k = q.extents.get(0).numSectors;
            for (long[] over : new long[][] {{a, k}, {a + 8, 8}, {a + k - 1, 1}, {a - 1, 2}, {a - 1, k + 2}}) {
                place("system_b", over[0], over[1]);
                assertWithMessage(q.name + " " + over[0] + "+" + over[1]).that(refused(() -> g.allowDm("lumen_dsu_system", extent(over[0], over[1])))).contains("of the running slot");
            }
        }
        place("system_b", Scenario.STOCK_END, 8);
        g.allowDm("lumen_dsu_system", extent(Scenario.STOCK_END, 8));
        place("system_b", Scenario.FIRST - 8, 8);
        g.allowDm("lumen_dsu_system", extent(Scenario.FIRST - 8, 8));
        p.head = new byte[p.head.length];
        assertThat(refused(() -> g.allowDm("lumen_dsu_system", extent(Scenario.FIRST - 8, 8)))).contains("no LP geometry");
    }

    /** an HB with the copies that a finished update has left */
    private void onLeftovers() throws Exception {
        Scenario projector = hb();
        projector.addCow("system_a-cow", "vendor_a-cow");
        projector.put("/metadata/ota/state", new byte[0]);
        on(projector);
        assertThat(p.lp.cleared).containsExactly("system_a-cow", "vendor_a-cow");
    }

    /** the space of a leftover counts as free only while the plan clears it, and only if it is one by its name and by its group */
    @Test
    void theSpaceOfALeftover() throws Exception {
        onLeftovers();
        Lp.Extent copy = Lp.readSlot(p.head, 0, false).find("system_a-cow").extents.get(0), stock = Lp.readSlot(p.head, 0, false).find("vendor_a").extents.get(0);
        place("system_b", copy.targetData, 8);
        g.allowDm("lumen_dsu_system", extent(copy.targetData, 8));
        p.lp.cleared.remove("system_a-cow");
        assertThat(refused(() -> g.allowDm("lumen_dsu_system", extent(copy.targetData, 8)))).contains("overlaps system_a-cow");
        p.lp.cleared.add("vendor_a");
        place("system_b", stock.targetData, 8);
        assertThat(refused(() -> g.allowDm("lumen_dsu_system", extent(stock.targetData, 8)))).contains("overlaps vendor_a");
    }

    /** the only devices of the stock that are taken down: leftovers of the running slot that this plan clears */
    @Test
    void whatIsUnmapped() throws Exception {
        onLeftovers();
        g.allowUnmap("system_a-cow");
        g.allowUnmap("vendor_a-cow");
        for (String other : new String[] {"system_a", "system_a-base", "product_a-cow", "lumen_dsu_system"})
            assertThat(early(() -> g.allowUnmap(other))).isEqualTo("refused to unmap " + other + " is not a leftover this plan clears");
        // a plan that clears what it must not
        Lp.Metadata m = Lp.readSlot(p.head, 0, false);
        m.parts.add(SuperHead.part("system_b-cow", "cow", 100000, 2048));
        m.parts.add(SuperHead.part("odm_a-cow", "default", 110000, 2048));
        p.head = SuperHead.of(m, 3, 65536, 4096);
        p.lp.cleared.addAll(Arrays.asList("system_b-cow", "odm_a-cow", "gone_a-cow"));
        assertThat(early(() -> g.allowUnmap("system_b-cow"))).contains("is not a COW partition of the stock slot a");
        for (String n : new String[] {"odm_a-cow", "gone_a-cow"}) assertThat(early(() -> g.allowUnmap(n))).contains("is not in the cow group of the running table");
        p.head = new byte[p.head.length];
        assertThat(early(() -> g.allowUnmap("system_a-cow"))).contains("no LP geometry");
        p.lp = null;
        assertThat(early(() -> g.allowUnmap("system_a-cow"))).contains("is not a leftover this plan clears");
    }

    /** of an update that was begun, only its own files, and only while the stock slot still starts */
    @Test
    void whatIsEnded() throws Exception {
        Scenario begun = hb();
        Updates.begin(begun, "_a", "_b");
        on(begun);
        String snapshots = "/metadata/ota/snapshots/", state = "/metadata/ota/state";
        for (String own : new String[] {snapshots + "system_b", snapshots + "vendor_b", state}) g.allowEnding(own);
        for (String other : new String[] {snapshots + "system_a", snapshots + "odm_b", "/metadata/ota/snapshot-boot", "/metadata/gsi/dsu/active"})
            assertThat(early(() -> g.allowEnding(other))).isEqualTo("refused to end " + other + ": is not of an update that this plan ends");
        // a plan that names what it must not
        p.ending.addAll(Arrays.asList(snapshots + "system_a", "/metadata/ota/snapshot-boot"));
        assertThat(early(() -> g.allowEnding(snapshots + "system_a"))).contains("is not of slot b");
        assertThat(early(() -> g.allowEnding("/metadata/ota/snapshot-boot"))).contains("is no file of an update");
        g.switched = true;
        Engine.Failure late = assertThrows(Engine.Failure.class, () -> g.allowEnding(state));
        assertThat(late.getMessage() + ", " + late.stockSafe).isEqualTo("refused to end " + state + ": the switch is done, false");
        g.switched = false;
        p.update.state = org.lumen.snapshot.UpdateState.UNVERIFIED;
        assertThat(early(() -> g.allowEnding(state))).contains("is not of an update that this plan ends");
        p.update = null;
        assertThat(early(() -> g.allowEnding(state))).contains("is not of an update that this plan ends");
    }

    // ------------------------------------------------------------------------------------------------ the boot HAL and the writer

    @Test
    void onlyTheNewSlotIsClosed() throws Exception {
        on(hb());
        g.unbootable(1);
        for (int slot : new int[] {0, 2, -1})
            assertThat(early(() -> g.unbootable(slot))).isEqualTo("refused to mark slot " + slot + " unbootable (the stock slot is 0)");
        p.si = 1;
        assertThat(early(() -> g.unbootable(1))).contains("the stock slot is 1");
    }

    /** a boot area that this plan does not write is never made writable */
    @Test
    void noOtherBootArea() throws Exception {
        on(hb());
        for (String node : new String[] {"mmcblk0", "mmcblk0boot0", "mmcblk0boot1"}) assertThat(refused(() -> g.allowWritable(node))).startsWith("refused to make " + node + " writable");
    }

    /** every way to write asks before it opens anything, in the dry run too */
    @Test
    void theWriterAsksFirst() throws Exception {
        on(z9x());
        Map<String, String> before = s.snapshot();
        byte[] sup = s.superBytes();
        Lp.Extent stock = Lp.readSlot(p.head, 0, false).find("system_a").extents.get(0);
        place("system_b", stock.targetData, stock.numSectors);
        Sectors over = p.lp.placed.get("system_b");
        File file = new File(s.root, "file");
        Files.write(file.toPath(), new byte[4096]);
        for (boolean real : new boolean[] {true, false}) {
            Writer w = new Writer(e.d, e.l, real, g);
            refused(() -> w.put(BY_NAME + "boot_a", 0, new byte[4096], "x"));
            refused(() -> w.viaDm("lumen_dsu_system", over, p.sourcePath, 4096, "x", null));
            refused(() -> w.viaDm("lumen_dsu_system", over, null, 4096, "x", new byte[4096]));
            refused(() -> w.viaDmFile("lumen_dsu_system", over, file, 4096, "x"));
        }
        try (Blk image = e.d.open(p.sourcePath, false)) {
            refused(() -> new Writer(e.d, e.l, true, g).stream(image, MAPPER + "system_a", 4096));
        }
        assertThat(s.snapshot()).isEqualTo(before);
        assertThat(Arrays.equals(sup, s.superBytes())).isTrue();
        untouched(s);
    }
}
