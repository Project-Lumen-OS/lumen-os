// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.lumen.dsuinstall.Updates.afterOtas;
import static org.lumen.dsuinstall.Updates.cowNames;
import static org.lumen.dsuinstall.Updates.hbSpec;
import static org.lumen.dsuinstall.Updates.z9xSpec;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.function.Executable;
import org.lumen.areas.Lp;
import org.lumen.areas.Sectors;
import org.lumen.areas.SuperHead;

/** Where the new system goes in super, and the table that says so. Only the tables themselves, without a projector around them. */
@ExtendWith(FreshFolder.class)
final class PlannerTest {
    private static Lp.Metadata stock() { return Scenario.table("hb", false, false); }

    private interface Change { void on(Lp.Metadata table, LpPlan.Spec spec); }

    /** a plan on the table of the made-up HB after a change of the table or of what is asked */
    private static LpPlan planned(Change c) throws Exception {
        Lp.Metadata m = stock();
        LpPlan.Spec sp = hbSpec();
        c.on(m, sp);
        return LpPlan.of(SuperHead.of(m, 3, 65536, 4096), sp);
    }

    private static Lp.Group group(Lp.Metadata m, String name) { return m.groups.stream().filter(g -> g.name.equals(name)).findFirst().get(); }

    private static void refused(String why, Executable x) { assertThat(assertThrows(Lp.LpException.class, x)).hasMessageThat().contains(why); }

    // ------------------------------------------------------------------------------------------------ the new table

    /** the new system and the files of the stock behind the stock, each at a whole MiB, and the partitions of the stock shared */
    @Test
    void theNewTable() throws Exception {
        LpPlan p = planned((m, sp) -> { });
        assertThat(p.targetSlot).isEqualTo(1);
        assertThat(p.shared).containsExactly("vendor_b", "product_b", "system_ext_b").inOrder();
        Sectors system = p.placed.get("system_b"), blobs = p.placed.get("lumen_blobs_b");
        assertThat(system.start()).isEqualTo(Scenario.STOCK_END);
        assertThat(blobs.start()).isEqualTo((system.end() + 2047) / 2048 * 2048);
        assertThat(p.table.find("system_b").group + " " + p.table.find("lumen_blobs_b").group).isEqualTo("group_oem_b default");
        for (Lp.Partition q : p.table.parts) assertThat(q.name).endsWith("_b");
        // the Z9X shares the vendor alone
        LpPlan z = planned((m, sp) -> { sp.share.clear(); sp.share.addAll(Scenario.Z9X.share); sp.drop.addAll(Scenario.Z9X.drop); });
        assertThat(z.shared).containsExactly("vendor_b");
        assertThat(z.dropped).containsExactly("product_b", "system_ext_b");
    }

    /** the table and the place of the new system that the first prototype made of this projector, see LpTest */
    @Test
    void theTableIsThatOfTheFirstPrototype() throws Exception {
        LpPlan.Spec sp = new LpPlan.Spec();
        sp.fresh.put(Profile.SYSTEM, 633720832L);
        sp.share.addAll(Arrays.asList("vendor", "product", "system_ext"));
        byte[] head = Updates.z9xHead(1);
        LpPlan lp = LpPlan.of(head, sp);
        assertThat(lp.newTableSha256).isEqualTo("63a63889ca810e042b95909b5e4afa16ff675e7ee7b5cd99ae9c196a357a7462");
        assertWithMessage("the tables that the plan was made for").that(List.of(lp.sourceTableSha256, lp.currentTargetTableSha256))
                .isEqualTo(List.of(Lp.readSlot(head, 0, false).sha256, Lp.readSlot(head, 1, false).sha256));
        assertThat(lp.placed.get("system_b").start()).isEqualTo(5146624);
    }

    /** the trial image, the files of the stock and Google services fit into a real Z9X beside its stock */
    @Test
    void theRealSizesFitWithGoogleServices() throws Exception {
        String al = new String(Files.readAllBytes(new File(System.getProperty("lumen.root"), "release/ota/image/gapps_allow.txt").toPath()), StandardCharsets.UTF_8);
        LpPlan.Spec sp = Updates.z9xSpec("_a", "_b");
        sp.fresh.put(Google.PART, Erofs.layout(Google.items(Google.parseAllow(al).get(0))).bytes());
        sp.drop.remove(Google.PART);
        LpPlan lp = LpPlan.of(Updates.z9xHead(1), sp);
        long used = 0;
        for (Sectors pl : lp.placed.values()) used += pl.bytes();
        assertThat(lp.freeBytesBefore - used).isGreaterThan(200L << 20);
    }

    @Test
    void whatATableNeedsForAPlan() throws Exception {
        refused("no free region", () -> planned((m, sp) -> sp.fresh.put("system", 500L << 20)));
        refused("source table has -cow partitions", () -> planned((m, sp) -> m.parts.add(SuperHead.part("system_b-cow", "default", 61440, 8))));
        refused("source partition product_a is not in this projector's profile", () -> planned((m, sp) -> sp.share.remove("product")));
        refused("source and target slot are the same", () -> planned((m, sp) -> sp.targetSuffix = "_a"));
        for (long flags : new long[] {0, 2}) refused("is not a virtual A/B table (flags 0x" + flags + ")", () -> planned((m, sp) -> m.flags = flags));
        assertThat(planned((m, sp) -> m.flags = 3).table.flags).isEqualTo(3);
        refused("expected one block device (super), found 2", () -> planned((m, sp) -> m.bdevs.add(m.bdevs.get(0))));
        refused("no default group", () -> planned((m, sp) -> m.groups.removeIf(g -> g.name.equals("default"))));
        refused("shared partition vendor_a missing or empty", () -> planned((m, sp) -> m.find("vendor_a").extents.clear()));
    }

    /** a partition without a slot stays as it is, one in the group of the copies too, and then the group stays */
    @Test
    void whatHasNoSlotIsKept() throws Exception {
        LpPlan p = planned((m, sp) -> {
            m.parts.add(SuperHead.part("factory", "default", 60000, 8));
            Lp.Group g = new Lp.Group();
            g.name = "cow";
            m.groups.add(g);
            m.parts.add(SuperHead.part("system_a-cow", "cow", 61440, 8));
            m.parts.add(SuperHead.part("notes", "cow", 63488, 8));
            sp.staleCow.add("system_a-cow");
        });
        assertThat(p.table.find("factory").extents.get(0).targetData).isEqualTo(60000);
        assertThat(p.table.find("notes").group).isEqualTo("cow");
        assertThat(p.table.find("system_a-cow")).isNull();
        assertThat(p.cleared).containsExactly("system_a-cow");
        // the group of the copies goes with them only: an empty one of the stock is left as it is
        LpPlan empty = planned((m, sp) -> { Lp.Group g = new Lp.Group(); g.name = "cow"; m.groups.add(g); });
        assertThat(group(empty.table, "cow")).isNotNull();
    }

    /** the limit of a group counts what it holds, the shared parts too; 0 is no limit */
    @Test
    void theLimitOfAGroup() throws Exception {
        long holds = (8L << 20) + (Scenario.VENDOR + Scenario.PRODUCT + Scenario.SYSTEM_EXT) * 512;
        assertThat(planned((m, sp) -> group(m, "group_oem_b").maxSize = holds).placed).containsKey("system_b");
        assertThat(planned((m, sp) -> group(m, "group_oem_b").maxSize = 0).placed).containsKey("system_b");
        refused("group group_oem_b would hold " + holds + " bytes > maximum " + (holds - 1), () -> planned((m, sp) -> group(m, "group_oem_b").maxSize = holds - 1));
    }

    /** the last piece of super is used to its end, and a block more does not fit */
    @Test
    void theLastPieceOfSuper() throws Exception {
        long left = 64 * Scenario.MIB - Scenario.STOCK_END * 512;
        LpPlan p = planned((m, sp) -> { sp.fresh.clear(); sp.fresh.put("system", left); });
        assertThat(p.placed.get("system_b").start()).isEqualTo(Scenario.STOCK_END);
        assertThat(p.freeBytesBefore).isEqualTo(left);
        // the order of the partitions in the table does not matter
        assertThat(planned((m, sp) -> { java.util.Collections.reverse(m.parts); sp.fresh.clear(); sp.fresh.put("system", left); }).freeBytesBefore).isEqualTo(left);
        // not a whole block: rounded up
        assertThat(planned((m, sp) -> { sp.fresh.clear(); sp.fresh.put("system", 4097L); }).placed.get("system_b").bytes()).isEqualTo(8192);
        String full = assertThrows(Lp.LpException.class, () -> planned((m, sp) -> { sp.fresh.clear(); sp.fresh.put("system", left + 1); })).getMessage();
        assertThat(full).isEqualTo("no free region of " + (left + 4096) + " bytes in super for system (48 MiB free, largest piece 48 MiB of 64 MiB; taken (MiB from the start, "
                + "metadata slots): system_a@0,1,2 1-9; vendor_a@0,1,2 9-13; product_a@0,1,2 13-15; system_ext_a@0,1,2 15-16)");
    }

    private static LpSpace.Taken taken(long from, long to, String partition, int slot) { return new LpSpace.Taken(new Sectors(from, to - from), partition, slot); }

    /** free space is counted in whole aligned pieces, whatever overlaps or lies side by side */
    @Test
    void theFreeSpace() {
        Lp.BlockDevice b = new Lp.BlockDevice();
        b.firstLogicalSector = 2048; b.size = 20480 * 512L;
        List<LpSpace.Taken> taken = Arrays.asList(taken(2048, 4096, "x", 0), taken(3000, 3500, "y", 1), taken(4096, 4100, "z", 2), taken(8192, 10240, "x", 1));
        // 4100 is no start of a piece, 6144 is: 6144 to 8192, and 10240 to the end
        assertThat(new LpSpace(taken, b, 2048).freeBytes()).isEqualTo((2048 + 10240) * 512L);
        assertThat(new LpSpace(taken, b, 1).freeBytes()).isEqualTo((8192 - 4100 + 10240) * 512L);
        assertThat(new LpSpace(Arrays.asList(taken(2048, 20480, "x", 0)), b, 2048).freeBytes()).isEqualTo(0);
        assertThat(new LpSpace(taken, b, 2048).room()).isEqualTo("6 MiB free, largest piece 5 MiB of 10 MiB; taken (MiB from the start, metadata slots): x@0 1-2; y@1 1-1; z@2 2-2; x@1 4-5");
        assertThat(new LpSpace(Arrays.asList(taken(12288, 20480, "new", LpSpace.PLANNED), taken(2048, 4096, "x", 0), taken(2048, 4096, "x", 2)), b, 2048).room())
                .isEqualTo("4 MiB free, largest piece 4 MiB of 10 MiB; taken (MiB from the start, metadata slots): x@0,2 1-2; new@new 6-10");
        assertWithMessage("the shorter of two from the same start first").that(new LpSpace(Arrays.asList(taken(2048, 6144, "x", 0), taken(2048, 4096, "y", 1)), b, 2048).room())
                .endsWith(": y@1 1-2; x@0 1-3");
    }

    /** a table as long as its place in super is written, one that is longer is not */
    @Test
    void theLongestTable() throws Exception {
        Lp.Metadata m = stock();
        m.parts.removeIf(p -> p.name.endsWith("_b"));
        int free = 0;
        while (LpPlan.of(SuperHead.of(m, 3, 65536, 4096), Updates.hbSpec()).blob.length % 512 != 0) {
            // a group is 48 bytes, a partition 52
            if (++free % 13 != 0) m.parts.add(SuperHead.part("free" + free, "default", 0, 0));
            else { Lp.Group g = new Lp.Group(); g.name = "group" + free; m.groups.add(g); }
        }
        int size = LpPlan.of(SuperHead.of(m, 3, 65536, 4096), Updates.hbSpec()).blob.length;
        assertThat(LpPlan.of(SuperHead.of(m, 3, size, 4096), Updates.hbSpec()).blob).hasLength(size);
        LpPlan.Spec more = Updates.hbSpec();
        more.fresh.put("more", 4096L);
        refused("new table " + (size + 52 + 24) + " bytes > metadata_max_size", () -> LpPlan.of(SuperHead.of(m, 3, size, 4096), more));
    }

    /** update_engine names 512 bytes for an alignment, and a partition may end anywhere: a place still starts at 4 KiB */
    @Test
    void everyPlaceIsAligned() throws Exception {
        LpPlan p = planned((m, sp) -> {
            m.bdevs.get(0).alignment = 512;
            m.find("system_ext_a").extents.get(0).numSectors--;
        });
        for (Sectors pl : p.placed.values()) assertThat(pl.start() % 8).isEqualTo(0);
        assertThat(p.placed.get("system_b").start()).isEqualTo(Scenario.STOCK_END);
    }

    /** an update marks what it has written: a shared partition keeps the mark with its data, a new one has none */
    @Test
    void theMarkOfAnUpdateStaysWithTheShared() throws Exception {
        LpPlan p = planned((m, sp) -> { for (Lp.Partition q : m.parts) q.attributes = Lp.ATTR_READONLY | Lp.ATTR_UPDATED; });
        assertThat(p.table.find("system_b").attributes).isEqualTo(Lp.ATTR_READONLY);
        assertThat(p.table.find("lumen_blobs_b").attributes).isEqualTo(Lp.ATTR_NONE);
        for (String n : Scenario.HB.share) assertThat(p.table.find(n + "_b").attributes).isEqualTo(Lp.ATTR_READONLY | Lp.ATTR_UPDATED);
    }

    /** a table that an update of the stock has written knows only its own slot: the group of the other one is made like it */
    @Test
    void theGroupOfTheOtherSlotIsMadeFromTheRunningOne() throws Exception {
        LpPlan p = planned((m, sp) -> {
            m.parts.removeIf(q -> q.name.endsWith("_b"));
            m.groups.removeIf(g -> g.name.equals("group_oem_b"));
            group(m, "group_oem_a").flags = 7;
        });
        assertThat(group(p.table, "group_oem_b").maxSize + " " + group(p.table, "group_oem_b").flags).isEqualTo(400 * Scenario.MIB + " 7");
        for (String n : new String[] {"system_b", "vendor_b"}) assertThat(p.table.find(n).group).isEqualTo("group_oem_b");
        // a partition of the stock in a group without a slot stays in it
        assertThat(planned((m, sp) -> m.find("vendor_a").group = "default").table.find("vendor_b").group).isEqualTo("default");
    }

    // ------------------------------------------------------------------------------------------------ what updates have left

    /** the head with this table in both copies of a slot */
    private static byte[] with(byte[] head, int slot, Lp.Metadata m) throws Exception {
        byte[] h = head.clone(), b = Lp.serialize(m);
        for (long off : Lp.slotOffsets(Lp.geometry(h), slot)) System.arraycopy(b, 0, h, (int) off, b.length);
        return h;
    }

    private static Lp.Metadata cows(Lp.Metadata m, String group, long at, String... names) {
        if (m.groups.stream().noneMatch(g -> g.name.equals("cow"))) { Lp.Group g = new Lp.Group(); g.name = "cow"; m.groups.add(g); }
        for (String n : names) { m.parts.add(SuperHead.part(n, group, at, 2048)); at += 2048; }
        return m;
    }

    private static LpPlan.Spec stale(String... names) {
        LpPlan.Spec sp = hbSpec();
        sp.staleCow.addAll(Arrays.asList(names));
        return sp;
    }

    /** what counts as free: the proven leftovers of the running table and of the old one, by name and group. All else stays taken */
    @Test
    void whichLeftoversAreFree() throws Exception {
        long at = Scenario.STOCK_END;
        String[] two = {"system_a-cow", "vendor_a-cow"};
        byte[] head = SuperHead.of(stock(), 3, 65536, 4096), run = with(head, 0, cows(stock(), "cow", at, two));
        LpPlan p = LpPlan.of(run, stale(two));
        assertThat(p.placed.get("system_b").start()).isEqualTo(at);
        assertThat(p.cleared).containsExactlyElementsIn(two).inOrder();
        assertThat(p.table.groups.stream().map(g -> g.name).toArray()).asList().containsExactly("default", "group_oem_a", "group_oem_b");
        assertThat(p.freeBytesBefore - p.freeBytesKept).isEqualTo(2 << 20);
        assertThat(LpPlan.freeFor(run, stale(two))).isEqualTo(p.freeBytesBefore);
        // what a refusal says is free: the old table of the slot counts, whatever is in it but the copies of an update, and the other tables do not
        byte[] old = with(run, 1, cows(stock(), "default", at, "odm_b")), copies = with(run, 1, cows(stock(), "cow", at, "system_b-cow"));
        assertThat(LpPlan.freeFor(old, stale(two))).isEqualTo(p.freeBytesBefore);
        assertThat(LpPlan.freeFor(copies, stale(two))).isEqualTo(p.freeBytesBefore - (1 << 20));
        assertThat(LpPlan.freeFor(with(run, 2, cows(stock(), "cow", at, two)), stale(two))).isEqualTo(p.freeBytesBefore - (2 << 20));
        // the same names in the spare table are not proven by anybody
        assertThat(LpPlan.of(with(run, 2, cows(stock(), "cow", at, two)), stale(two)).placed.get("system_b").start()).isEqualTo(at + 4096);
        // the old table: free when it is named and in the group of the copies, taken otherwise
        for (Object[] x : new Object[][] {{"cow", true, at}, {"default", true, at + 2048}, {"cow", false, at + 2048}}) {
            byte[] h = with(run, 1, cows(stock(), (String) x[0], at, "system_b-cow"));
            LpPlan.Spec sp = stale(two);
            if ((Boolean) x[1]) sp.staleOld.add("system_b-cow");
            assertWithMessage(x[0] + " " + x[1]).that(LpPlan.of(h, sp).placed.get("system_b").start()).isEqualTo(x[2]);
        }
        // an update that never started has them in the old table alone
        LpPlan.Spec alone = hbSpec();
        alone.staleOld.add("system_b-cow");
        LpPlan q = LpPlan.of(with(head, 1, cows(stock(), "cow", at, "system_b-cow")), alone);
        assertThat(q.placed.get("system_b").start()).isEqualTo(at);
        assertThat(q.freeBytesBefore - q.freeBytesKept).isEqualTo(1 << 20);
    }

    /** a name that is no leftover is never taken for one, whoever says so */
    @Test
    void thePlannerTakesNoOtherNames() throws Exception {
        for (String no : new String[] {"system_a", "odm_a-cow", "odm_a", "vendor_a-cow"}) {
            // odm_a is no copy by its name, and vendor_a-cow is one in another group
            Lp.Metadata m = cows(stock(), "cow", 61440, "system_a-cow", "odm_a");
            if (no.equals("vendor_a-cow")) cows(m, "default", 71680, no);
            byte[] head = SuperHead.of(m, 3, 65536, 4096);
            refused("stale COW partition " + no + " is not a -cow partition of group cow", () -> LpPlan.of(head, stale("system_a-cow", no)));
        }
        byte[] clean = SuperHead.of(cows(stock(), "cow", 61440, "system_a-cow"), 3, 65536, 4096);
        LpPlan.Spec other = stale("system_a-cow");
        other.staleOld.add("system_b");
        refused("old COW partition system_b is not a -cow partition", () -> LpPlan.of(clean, other));
    }

    /** the sizes of a real Z9X after two updates of the stock: their copies fill super, and cleared the image fits */
    @Test
    void theSpaceAfterTwoUpdates() throws Exception {
        byte[] head = afterOtas(1, 2);
        Lp.Metadata run = Lp.readSlot(head, 0, false);
        List<String> stale = cowNames(run), old = cowNames(Lp.readSlot(head, 1, false));
        assertThat(stale).containsExactly("system_a-cow", "vendor_a-cow");
        assertThat(old).containsExactly("system_b-cow", "vendor_b-cow");
        refused("source table has -cow partitions", () -> LpPlan.of(head, z9xSpec("_a", "_b")));
        LpPlan.Spec sp = z9xSpec("_a", "_b");
        sp.staleCow.addAll(stale);
        refused("no free region", () -> LpPlan.of(head, sp));
        sp.staleOld.addAll(old);
        LpPlan p = LpPlan.of(head, sp);
        assertThat(p.cleared).isEqualTo(stale);
        assertThat(p.ignoredOld).isEqualTo(old);
        assertThat(p.freeBytesKept).isLessThan(16L << 20);
        assertThat(p.freeBytesBefore).isGreaterThan(1800L << 20);
        assertThat(LpPlan.freeFor(head, sp)).isEqualTo(p.freeBytesBefore);
        assertThat(p.table.find("vendor_b").extents.get(0).targetData).isEqualTo(run.find("vendor_a").extents.get(0).targetData);
        Updates.noCowIn(p.table);
        Updates.overlapsOnlyCow(head, p);
    }

    /** after one update the stock runs from slot b, and slot a gets the image */
    @Test
    void theSpaceAfterOneUpdate() throws Exception {
        byte[] head = afterOtas(1, 1);
        LpPlan.Spec sp = z9xSpec("_b", "_a");
        sp.staleCow.addAll(cowNames(Lp.readSlot(head, 1, false)));
        LpPlan p = LpPlan.of(head, sp);
        assertThat(p.cleared).containsExactly("system_b-cow", "vendor_b-cow");
        assertThat(p.ignoredOld).isEmpty();
        assertThat(p.table.find("system_a").group).isEqualTo("group_oem_a");
        assertThat(p.freeBytesBefore).isGreaterThan(1800L << 20);
        Updates.noCowIn(p.table);
        Updates.overlapsOnlyCow(head, p);
    }

    /** the report names the old partitions whose space is used again, not their neighbours */
    @Test
    void whichOldSpaceIsUsedAgain() throws Exception {
        long at = Scenario.STOCK_END, mib = 2048, end = 64 * mib;
        Lp.Metadata stock = stock(), old = stock(), spare = stock();
        long[][] pieces = {{at, 4 * mib}, {at + 4 * mib, 4 * mib}, {at + 8 * mib, end - at - 8 * mib}};
        for (int i = 0; i < 3; i++) old.parts.add(SuperHead.part("old" + i + "_b", "default", pieces[i][0], pieces[i][1]));
        // the first piece is in the spare table too, so it stays taken, and the new system fills the second one
        spare.parts.add(SuperHead.part("kept", "default", pieces[0][0], pieces[0][1]));
        byte[] head = SuperHead.of(stock, 3, 65536, 4096);
        Lp.Geometry g = Lp.geometry(head);
        for (boolean backup : new boolean[] {false, true}) {
            for (Object[] t : new Object[][] {{1, old}, {2, spare}}) {
                byte[] b = Lp.serialize((Lp.Metadata) t[1]);
                System.arraycopy(b, 0, head, (int) Lp.slotOffsets(g, (Integer) t[0])[backup ? 1 : 0], b.length);
            }
        }
        LpPlan.Spec sp = Updates.hbSpec();
        sp.fresh.clear();
        sp.fresh.put("system", 4 * mib * 512);
        LpPlan p = LpPlan.of(head, sp);
        assertThat(p.placed.get("system_b").start()).isEqualTo(pieces[1][0]);
        assertThat(p.reusedOld).containsExactly("old1_b@1");
    }
}
