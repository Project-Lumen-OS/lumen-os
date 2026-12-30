// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.lumen.areas.AreaNote;
import org.lumen.areas.Bin;
import org.lumen.areas.Blk;
import org.lumen.areas.Lp;
import org.lumen.areas.Sectors;
import org.lumen.areas.SpareFile;
import org.lumen.areas.SpareTable;
import org.lumen.areas.SuperHead;
import org.lumen.privacy.Choice;

/** The installation beside the stock of a projector with one half. Nothing takes such a projector back, so every moment of it has to leave a system that starts. */
@ExtendWith(FreshFolder.class)
final class SpareTest {
    private static int nr;

    private static OneHalf play6() throws Exception { return new OneHalf(new File(Installs.folder, "play6-" + nr++)); }

    private static String refusal(OneHalf s) throws Exception {
        assertThat(s.run("check")).isEqualTo(1);
        assertThat(s.d.prop("sys.lumen.dsu.plan")).isEmpty();
        String[] line = s.report().lines().filter(x -> x.startsWith("2\t")).findFirst().orElseThrow().split("\t", 3);
        assertWithMessage("a text for the user").that(CheckText.failKey(line[1], line[2])).isNotEmpty();
        return line[1] + ": " + line[2];
    }

    /** what the report of an installation that failed says, "" for one that did not */
    private static String done(OneHalf s, String id) throws Exception { return s.run("install", id) == 0 ? "" : s.report(); }

    @Test
    void installs() throws Exception {
        OneHalf s = play6();
        byte[] sup = s.disk("super"), data = s.disk(Spare.DATA), recovery = s.disk("recovery");
        String id = s.check();
        assertThat(id).hasLength(64);
        assertThat(s.d.prop("sys.lumen.dsu.live")).isEqualTo("1");
        s.d.props.put(Engine.STATS_CHOICE, "0");
        assertThat(done(s, id)).isEmpty();
        assertThat(s.d.prop("sys.lumen.dsu.state")).isEqualTo("done");
        assertThat(s.starts()).isEqualTo("Lumen OS");
        // the other table keeps the stock's, and nothing else of super, the data and misc has changed
        byte[] now = s.disk("super");
        long[] copies = Lp.slotOffsets(Lp.geometry(s.head), 0);
        for (long at : copies) {
            assertThat(Lp.readSlot(now, 0, at == copies[1]).bdevs).hasSize(2);
            System.arraycopy(sup, (int) at, now, (int) at, 65536);
        }
        assertThat(Arrays.equals(now, sup)).isTrue();
        assertThat(Arrays.equals(s.disk(Spare.DATA), 4096, data.length, data, 4096, data.length)).isTrue();
        assertThat(s.disk("recovery")).isEqualTo(recovery);
        byte[] misc = s.disk("misc"), choice = Choice.miscBlock(false);
        assertThat(Bin.slice(misc, (int) Choice.MISC_OFFSET, Choice.MISC_SIZE)).isEqualTo(choice);
        Arrays.fill(misc, (int) Choice.MISC_OFFSET, (int) Choice.MISC_OFFSET + Choice.MISC_SIZE, (byte) 0);
        assertThat(note(s)).isEqualTo(new AreaNote(AreaNote.FIRST, 0, table(s, 0, false), table(s, 1, false)));
        Arrays.fill(misc, (int) AreaNote.OFFSET, (int) AreaNote.OFFSET + AreaNote.SIZE, (byte) 0);
        assertThat(misc).isEqualTo(new byte[misc.length]);
        assertThat(s.d.gsiCalls).contains("wipe");
        assertThat(s.d.waiting).isEmpty();
        for (String e : s.d.events) assertThat(e).doesNotContain("not brought to the disk");
        // its recovery would empty the partition where Lumen OS lies
        s.run("reboot");
        assertThat(s.d.events).contains("reboot reboot");
        assertThat(s.d.events).doesNotContain("reboot reboot,recovery");
    }

    private static AreaNote note(OneHalf s) throws Exception { return AreaNote.read(Bin.slice(s.disk("misc"), (int) AreaNote.OFFSET, AreaNote.SIZE)); }

    /** the digest of a whole copy, as the gate of the installed system takes it */
    private static String table(OneHalf s, int slot, boolean backup) throws Exception { return Bin.hex(Bin.sha256(Bin.slice(s.disk("super"), (int) Lp.slotOffsets(Lp.geometry(s.head), slot)[backup ? 1 : 0], 65536))); }

    /** An update of the stock over the air writes the table that starts and no other one, so the second one is that of the version before. It becomes the running one first. */
    @Test
    void anOlderTableBesideIt() throws Exception {
        byte[] older = OneHalf.older(), none = new byte[65536];
        // both copies, and what a cut in the middle of the two writes of an earlier try leaves
        for (byte[][] copies : new byte[][][] {{older, older}, {older, none}, {none, Arrays.copyOf(older, 65536)}}) {
            OneHalf s = play6();
            byte[] now = s.disk("super");
            long[] first = Lp.slotOffsets(Lp.geometry(s.head), 0), second = Lp.slotOffsets(Lp.geometry(s.head), 1);
            for (int copy = 0; copy < 2; copy++) System.arraycopy(copies[copy], 0, now, (int) second[copy], copies[copy].length);
            s.disk("super", now);
            String id = s.check();
            assertThat(id).hasLength(64);
            assertThat(s.report()).contains("the older table beside it gets the running one first");
            assertThat(s.run("dry", id)).isEqualTo(0);
            assertThat(s.disk("super")).isEqualTo(now);
            Set<String> seen = new LinkedHashSet<>();
            List<Long> order = new ArrayList<>();
            s.d.storage = (path, off, bytes) -> {
                try {
                    seen.add(s.starts());
                } catch (Exception e) {
                    throw new IOException(e);
                }
                if (path.endsWith("super")) order.add(off);
                return bytes;
            };
            assertThat(done(s, id)).isEmpty();
            assertThat(seen).containsExactly("stock", "empty stock").inOrder();
            assertThat(s.starts()).isEqualTo("Lumen OS");
            assertThat(order).containsExactly(second[1], second[0], first[1], first[0]).inOrder();
            String running = Bin.hex(Bin.sha256(Bin.slice(s.head, (int) first[0], 65536)));
            for (boolean backup : new boolean[] {false, true}) assertThat(table(s, 1, backup)).isEqualTo(running);
            assertThat(note(s).before()).isEqualTo(running);
        }
    }

    /** What the disk refuses of it leaves a stock that starts, and the next try can go on. */
    @Test
    void anOlderTableThatCannotBeWritten() throws Exception {
        for (int failed = 0; failed < 5; failed++) {
            OneHalf s = play6();
            s.beside(OneHalf.older());
            String id = s.check();
            int bad = failed;
            int[] n = {0};
            s.d.storage = (path, off, bytes) -> {
                if (n[0]++ == bad) throw new IOException("I/O error");
                return bytes;
            };
            assertThat(s.run("install", id)).isEqualTo(1);
            assertThat(s.d.prop("sys.lumen.dsu.state")).isEqualTo("failed_stock_safe");
            assertThat(s.starts()).isEqualTo("stock");
            s.d.storage = (path, off, bytes) -> bytes;
            assertWithMessage("write " + failed).that(done(s, s.check())).isEmpty();
            assertThat(s.starts()).isEqualTo("Lumen OS");
        }
    }

    /** The stock loads its update by itself and leaves the order for the next restart, and that would write its system over Lumen OS. */
    @Test
    void anOrderForTheRecovery() throws Exception {
        String update = "recovery\n--update_package=/cache/update.zip\n";
        String[][] orders = {{"boot-recovery", update, "an update"}, {"boot-poweron", update, "an update"}, {"", update, "an update"}, {"boot-recovery", "recovery\n--wipe_data\n", "an order for the recovery"}, {"boot-recovery", "", "an order for the recovery"}};
        for (String[] o : orders) {
            OneHalf s = play6();
            byte[] misc = new byte[OneHalf.MIB];
            System.arraycopy(o[0].getBytes(), 0, misc, 0, o[0].length());
            System.arraycopy(o[1].getBytes(), 0, misc, 64, o[1].length());
            s.disk("misc", misc);
            assertThat(refusal(s)).isEqualTo("ota: " + o[2] + " waits for the next restart, and it would take Lumen OS away");
            assertThat(CheckText.failKey("ota", refusal(s).substring(5))).isEqualTo("chk_ota_waits");
        }
        // what a start leaves there: the boot loader puts 50 other bytes in the place of the word that it has read
        OneHalf s = play6();
        byte[] misc = new byte[OneHalf.MIB];
        for (int i = 0; i < 50; i++) misc[i] = (byte) (i * 37 + 91);
        s.disk("misc", misc);
        assertThat(s.check()).hasLength(64);
        System.arraycopy("boot-poweron\0".getBytes(), 0, misc, 0, 13);
        s.disk("misc", misc);
        assertThat(s.check()).hasLength(64);
    }

    /** the power goes away at any of its writes: a whole system starts, and Lumen OS never with the data of the stock */
    @Test
    void startsAtEveryMoment() throws Exception {
        OneHalf s = play6();
        String id = s.check();
        Set<String> seen = new LinkedHashSet<>();
        s.d.storage = (path, off, bytes) -> {
            try {
                seen.add(s.starts());
            } catch (Exception e) {
                throw new IOException(e);
            }
            return bytes;
        };
        s.d.props.put(Engine.STATS_CHOICE, "1");
        assertThat(done(s, id)).isEmpty();
        assertThat(seen).containsExactly("stock", "empty stock", "Lumen OS").inOrder();
    }

    /**
     * The power goes away before any of its writes, or in the middle of one, and the stock starts: whoever tries again gets Lumen OS, and the stock never stops starting on the way. What a cut leaves
     * between the two copies of the table is a second one that nobody reads and that names places on cache which the stock may use again.
     */
    @Test
    void afterACutItCanBeInstalledAgain() throws Exception {
        OneHalf s = play6();
        String id = s.check();
        record Write(String disk, int off, byte[] bytes) { }
        List<Write> writes = new ArrayList<>();
        s.d.storage = (path, off, bytes) -> {
            writes.add(new Write(path.substring(path.lastIndexOf('/') + 1), (int) off, bytes.clone()));
            return bytes;
        };
        assertThat(done(s, id)).isEmpty();
        int again = 0, second = 0, switched = 0;
        for (int cut = 0; cut < writes.size() * 3; cut++) {
            OneHalf t = play6();
            for (int i = 0; i <= cut / 3; i++) {
                Write w = writes.get(i);
                int written = i < cut / 3 ? w.bytes.length : cut % 3 == 0 ? 0 : cut % 3 == 1 ? 100 : w.bytes.length / 2;
                byte[] now = t.disk(w.disk);
                System.arraycopy(w.bytes, 0, now, w.off, written);
                t.disk(w.disk, now);
            }
            if (!t.starts().endsWith("stock")) {
                // the table of Lumen OS starts, whose file does not lie on this disk
                assertThat(t.starts()).isEqualTo("a damaged Lumen OS");
                switched++;
                continue;
            }
            // the stock has used the place since then
            t.put("/metadata/lumen/system.img", new byte[OneHalf.IMAGE / 2]);
            String next = t.check();
            assertWithMessage(t.report()).that(next).hasLength(64);
            if (t.report().contains("so does the second copy")) second++;
            Set<String> seen = new LinkedHashSet<>();
            t.d.storage = (path, off, bytes) -> {
                try {
                    seen.add(t.starts());
                } catch (Exception e) {
                    throw new IOException(e);
                }
                return bytes;
            };
            assertThat(done(t, next)).isEmpty();
            assertThat(t.starts()).isEqualTo("Lumen OS");
            assertThat(List.of("stock", "empty stock")).containsAtLeastElementsIn(seen);
            again++;
        }
        // the note, the second copy, the data, and the first copy before its first byte
        assertThat(List.of(again, second, switched)).containsExactly(10, 6, 2).inOrder();
    }

    /** A failure of that next try leaves the stock with two copies of its own table. */
    @Test
    void aCutAndThenAFailure() throws Exception {
        for (int failed = 0; failed < 5; failed++) {
            OneHalf s = play6();
            byte[] sup = s.disk("super"), cut = sup.clone(), other = OneHalf.older();
            System.arraycopy(other, 0, cut, (int) Lp.slotOffsets(Lp.geometry(s.head), 0)[1], other.length);
            s.disk("super", cut);
            String id = s.check();
            assertThat(s.run("dry", id)).isEqualTo(0);
            assertThat(s.disk("super")).isEqualTo(cut);
            int bad = failed;
            int[] n = {0};
            s.d.storage = (path, off, bytes) -> {
                if (n[0]++ == bad) throw new IOException("I/O error");
                return bytes;
            };
            assertThat(s.run("install", id)).isEqualTo(1);
            assertThat(s.d.prop("sys.lumen.dsu.state")).isEqualTo("failed_stock_safe");
            assertThat(s.starts()).isEqualTo("stock");
            if (failed > 0) assertWithMessage("write " + failed).that(Arrays.equals(Arrays.copyOf(s.disk("super"), s.head.length), Arrays.copyOf(sup, s.head.length))).isTrue();
        }
    }

    /** a write that the disk refuses, or keeps with other bytes: what was there comes back */
    @Test
    void everyFailedWriteIsTakenBack() throws Exception {
        for (boolean silent : new boolean[] {false, true})
            for (int failed = 0; failed < 4; failed++) {
                OneHalf s = play6();
                String id = s.check(), about = "write " + failed + (silent ? " with other bytes" : " refused");
                byte[] sup = s.disk("super"), data = s.disk(Spare.DATA);
                int bad = failed;
                int[] n = {0};
                s.d.storage = (path, off, bytes) -> {
                    if (n[0]++ != bad) return bytes;
                    if (!silent) throw new IOException("I/O error");
                    byte[] other = bytes.clone();
                    other[7] ^= 1;
                    return other;
                };
                assertWithMessage(about).that(s.run("install", id)).isEqualTo(1);
                assertWithMessage(about).that(n[0]).isGreaterThan(bad);
                assertWithMessage(about).that(s.d.prop("sys.lumen.dsu.state")).isEqualTo("failed_stock_safe");
                assertWithMessage(about).that(s.starts()).isEqualTo("stock");
                assertWithMessage(about).that(Arrays.equals(s.disk("super"), sup)).isTrue();
                assertWithMessage(about).that(Arrays.equals(s.disk(Spare.DATA), data)).isTrue();
                assertWithMessage(about).that(s.d.exists("/metadata/lumen/system.img")).isFalse();
                assertWithMessage(about).that(s.d.gsiCalls).doesNotContain("wipe");
            }
    }

    /** a disk that takes nothing any more cannot be put right, and nobody says that it is */
    @Test
    void saysWhenTheStockIsNotSafe() throws Exception {
        OneHalf s = play6();
        String id = s.check();
        int[] n = {0};
        s.d.storage = (path, off, bytes) -> {
            if (n[0]++ >= 3) throw new IOException("I/O error");
            return bytes;
        };
        assertThat(s.run("install", id)).isEqualTo(1);
        assertThat(s.d.prop("sys.lumen.dsu.state")).isEqualTo("failed");
        assertThat(s.d.exists("/metadata/lumen/system.img")).isTrue();
    }

    /** the image on the partition is not what was written: nothing of the table and of the data is touched */
    @Test
    void anImageThatReadsBackDifferently() throws Exception {
        OneHalf s = play6();
        String id = s.check();
        FakeDevice.Held disk = s.d.held.get("/metadata");
        s.d.held.put("/metadata", () -> {
            byte[] whole = s.image.clone(), bad = s.image.clone();
            bad[OneHalf.IMAGE / 2] ^= 1;
            s.put("/metadata/lumen/system.img", bad);
            disk.toDisk();
            s.put("/metadata/lumen/system.img", whole);
        });
        assertThat(s.run("install", id)).isEqualTo(1);
        assertThat(s.d.prop("sys.lumen.dsu.fail")).isEqualTo("system");
        assertThat(s.starts()).isEqualTo("stock");
        assertThat(s.d.events.stream().noneMatch(e -> e.startsWith("write-open"))).isTrue();
    }

    /** the partition is let go again when it cannot be read, or everything that writes there would hang */
    @Test
    void letsGoOfThePartition() throws Exception {
        OneHalf s = play6();
        String id = s.check();
        s.d.held.put("/metadata", () -> s.disk("cache", new byte[OneHalf.CACHE]));
        assertThat(s.run("install", id)).isEqualTo(1);
        assertThat(s.d.prop("sys.lumen.dsu.state")).isEqualTo("failed_stock_safe");
        assertThat(s.d.waiting).isEmpty();
        // a hold that failed halfway too
        OneHalf t = play6();
        String other = t.check();
        t.d.held.put("/metadata", () -> { throw new IOException("fsfreeze: I/O error"); });
        assertThat(t.run("install", other)).isEqualTo(1);
        assertThat(t.d.waiting).isEmpty();
    }

    @Test
    void aDryRunWritesNothing() throws Exception {
        OneHalf s = play6();
        assertWithMessage("" + s.d.log).that(s.run("dry", s.check())).isEqualTo(0);
        assertThat(s.starts()).isEqualTo("stock");
        assertThat(s.d.events.stream().noneMatch(e -> e.startsWith("write-open") || e.startsWith("hold"))).isTrue();
        assertThat(s.d.exists("/metadata/lumen")).isFalse();
    }

    /** what an earlier try left is written over, and its space counts */
    @Test
    void aRetry() throws Exception {
        OneHalf s = play6();
        s.put("/metadata/lumen/system.img", new byte[OneHalf.IMAGE + 4096]);
        s.d.free.put("/metadata", 65L * OneHalf.MIB);
        assertThat(done(s, s.check())).isEmpty();
        assertThat(s.starts()).isEqualTo("Lumen OS");
    }

    @Test
    void refuses() throws Exception {
        OneHalf s = play6();
        s.d.props.put("ro.boot.slot_suffix", "_a");
        assertThat(refusal(s)).startsWith("ab: this projector has a second half");
        s = play6();
        s.d.props.put("ro.boot.dynamic_partitions", "");
        assertThat(refusal(s)).isEqualTo("ab: no dynamic partitions");
        s = play6();
        s.disk("vbmeta", new byte[4096]);
        assertThat(refusal(s)).startsWith("vbmeta: there is a partition vbmeta");
        s = play6();
        s.d.free.put("/metadata", 68L * OneHalf.MIB);
        assertThat(refusal(s)).isEqualTo("super: no free region for Lumen OS on cache; needs 69 MiB, 68 MiB free");
        s = play6();
        s.d.running.clear();
        assertThat(refusal(s)).isEqualTo("super: cache is not mounted");
        s = play6();
        s.put(SpareCheck.SKIPPED, "/product\n/cache/*\n".getBytes());
        assertThat(refusal(s)).isEqualTo("image: this image would mount /cache, where the installed system lies");
        s = play6();
        Files.delete(s.d.f(SpareCheck.SKIPPED).toPath());
        assertThat(refusal(s)).startsWith("image: cannot read which mounts");
        s = play6();
        Files.delete(s.d.f(s.d.byName(Spare.DATA)).toPath());
        assertThat(refusal(s)).isEqualTo("data: there is no partition userdata");
        s = play6();
        Files.delete(s.d.f(s.d.byName("cache")).toPath());
        assertThat(refusal(s)).isEqualTo("super: there is no partition cache");
        s = play6();
        s.d.props.put("ro.vendor.build.version.incremental", "v1.1.10");
        assertThat(refusal(s)).startsWith("revision: G0058 on stock 1.1.10: it is the firmware of the G0080");
        s = play6();
        s.d.props.put("ro.xgimi.product.name", "Product_other");
        assertThat(refusal(s)).startsWith("product: ");
        s = play6();
        s.d.props.put("ro.lumen.device", "z9x");
        assertThat(refusal(s)).startsWith("image: ");
    }

    /** One image serves every code of the Play 6. A pair of a code and a stock that nobody has started yet gets the check and the dry run, one with the firmware of a sister nothing. */
    @Test
    void everyCodeHasItsAnswer() throws Exception {
        for (Revisions.Row row : Revisions.rows) {
            if (!row.profile.equals("play6")) continue;
            OneHalf s = play6();
            s.d.props.put("ro.boot.xgimi.modelname", row.model);
            s.d.props.put("ro.vendor.build.version.incremental", "v" + row.version);
            s.d.props.put("ro.xgimi.product.name", String.valueOf(row.product));
            s.put(Profile.XGIMICONFIG + "/" + row.model + "/system.ini", new byte[1]);
            byte[] sup = s.disk("super"), cache = s.disk("cache");
            String id = s.check();
            assertWithMessage(row + "").that(id.isEmpty()).isEqualTo(row.verdict == RevisionVerdict.REFUSE);
            assertWithMessage(row + "").that(s.d.prop("sys.lumen.dsu.live")).isEqualTo(row.verdict == RevisionVerdict.LIVE ? "1" : "0");
            if (row.verdict == RevisionVerdict.LIVE) continue;
            if (!id.isEmpty()) assertWithMessage(row + "").that(s.run("dry", id)).isEqualTo(0);
            assertWithMessage(row + "").that(s.run("install", id.isEmpty() ? "0".repeat(64) : id)).isEqualTo(1);
            assertWithMessage(row + "").that(s.disk("super")).isEqualTo(sup);
            assertWithMessage(row + "").that(s.disk("cache")).isEqualTo(cache);
        }
    }

    /** a table that somebody has changed is no table of the stock */
    @Test
    void refusesTables() throws Exception {
        OneHalf s = play6();
        byte[] sup;
        Lp.Metadata m;
        s.beside(new byte[65536]);
        assertThat(refusal(s)).isEqualTo("super: the table beside the one that starts is damaged");
        for (int what = 0; what < 3; what++) {
            s = play6();
            m = OneHalf.table();
            if (what == 0) m.parts.remove(0);
            else if (what == 1) m.parts.get(0).extents.clear();
            else m.bdevs.add(m.bdevs.get(0));
            byte[] head = SuperHead.of(m, 2, 65536, 4096);
            sup = s.disk("super");
            System.arraycopy(head, 0, sup, 0, head.length);
            s.disk("super", sup);
            assertThat(refusal(s)).isEqualTo("super: " + (what == 2 ? "expected one block device (super), found 2" : "the stock has no system in its table"));
        }
        s = play6();
        byte[] head = SuperHead.of(OneHalf.table(), 1, 65536, 4096);
        sup = s.disk("super");
        System.arraycopy(head, 0, sup, 0, head.length);
        s.disk("super", sup);
        assertThat(refusal(s)).startsWith("super: one table only");
    }

    @Test
    void theGuard() throws Exception {
        OneHalf s = play6();
        Plan p = new Engine(s.d, null).check();
        assertThat(p.id).isNotNull();
        WriteGuard g = new WriteGuard(s.d, p);
        String at = "/dev/block/by-name/";
        long[] first = Lp.slotOffsets(Lp.geometry(s.head), 0), second = Lp.slotOffsets(Lp.geometry(s.head), 1);
        // before the image lies there
        assertThat(g.why(at + "super", first[0], 512)).isEqualTo("super: the image does not lie on cache yet");
        assertThat(g.why(at + "userdata", 0, 4096)).isEqualTo("userdata: the image does not lie on cache yet");
        p.spare.image(s.head, List.of(new Sectors(4096, OneHalf.IMAGE / 512)), OneHalf.IMAGE);
        for (long off : first) assertThat(g.why(at + "super", off, 65536)).isNull();
        for (long off : new long[] {0, second[0], second[1], first[0] + 1, 1 << 20}) assertThat(g.why(at + "super", off, 512)).isNotNull();
        assertThat(g.why(at + "super", first[0], 65537)).isNotNull();
        assertThat(g.why(at + "userdata", 0, 4096)).isNull();
        assertThat(g.why(at + "userdata", 0, 4097)).isNotNull();
        assertThat(g.why(at + "userdata", 4096, 4096)).isNotNull();
        assertThat(g.why(at + "misc", Choice.MISC_OFFSET, Choice.MISC_SIZE)).isNull();
        assertThat(g.why(at + "misc", 0, 2048)).isNotNull();
        assertThat(g.why(at + "misc", AreaNote.OFFSET, AreaNote.SIZE)).isNull();
        assertThat(g.why(at + "misc", AreaNote.OFFSET, AreaNote.SIZE + 1)).isNotNull();
        for (String no : new String[] {"cache", "recovery", "boot", "MBOOT", "vbmeta", "vendor", "system"}) assertThat(g.why(at + no, 0, 512)).isEqualTo(no + " is not in the plan");
        assertThat(g.why("/dev/block/mapper/system", 0, 512)).isNotNull();
        assertThat(g.why("/dev/block/mapper/" + OwnDevice.SYSTEM.device, 0, 512)).isNotNull();
        g.allowFile("/metadata/lumen/system.img");
        assertThrows(Engine.Failure.class, () -> g.allowFile("/metadata/gsi/dsu/booted"));
        assertThrows(Engine.Failure.class, () -> g.allowDm(OwnDevice.SYSTEM.device, List.of(new Sectors(4096, 8))));
        assertThrows(Engine.Failure.class, () -> g.unbootable(0));
        g.switched = true;
        assertThrows(Engine.Failure.class, () -> g.allowFile("/metadata/lumen/system.img"));
        assertThat(g.why(at + "misc", AreaNote.OFFSET, AreaNote.SIZE)).isNotNull();
        // an older table beside it may be written, before the switch alone
        s.beside(OneHalf.older());
        Plan older = new Engine(s.d, null).check();
        WriteGuard h = new WriteGuard(s.d, older);
        assertThat(h.why(at + "super", second[0], 65536)).isEqualTo("super: the image does not lie on cache yet");
        assertThat(h.why(at + "misc", AreaNote.OFFSET, AreaNote.SIZE)).isEqualTo("misc: the image does not lie on cache yet");
        older.spare.image(s.head, List.of(new Sectors(4096, OneHalf.IMAGE / 512)), OneHalf.IMAGE);
        for (long off : new long[] {first[0], first[1], second[0], second[1]}) assertThat(h.why(at + "super", off, 65536)).isNull();
        for (long off : new long[] {0, second[0] + 1, 1 << 20}) assertThat(h.why(at + "super", off, 512)).isNotNull();
        h.switched = true;
        for (long off : second) assertThat(h.why(at + "super", off, 65536)).isNotNull();
        assertThat(older.id).isNotEqualTo(p.id);
    }

    /** The one file outside of the trial's own data goes to its place alone, and the report says so. */
    @Test
    void theFileOfTheImage() throws Exception {
        OneHalf s = play6();
        Plan p = new Engine(s.d, null).check();
        List<String> said = new ArrayList<>();
        Engine.Listener l = new Engine.Listener() {
            @Override public void step(String id, int n, int total) {}

            @Override public void progress(long done, long total) {}

            @Override public void line(String text) { said.add(text); }
        };
        String sum = Bin.hex(Bin.sha256(s.image));
        for (boolean real : new boolean[] {false, true}) {
            Writer w = new Writer(s.d, l, real, new WriteGuard(s.d, p));
            assertThrows(Engine.Failure.class, () -> w.intoFile("/metadata/gsi/other", p.sourcePath, p.sourceBytes, sum));
            w.intoFile(p.spare.path(), p.sourcePath, p.sourceBytes, sum);
            assertThat(s.d.exists(p.spare.path())).isEqualTo(real);
        }
        assertThat(said).containsExactly("WOULD: write 5 MiB to /metadata/lumen/system.img", "written: /metadata/lumen/system.img (5 MiB)").inOrder();
        assertThat(s.d.exists("/metadata/gsi/other")).isFalse();
    }

    @Test
    void theTable() throws Exception {
        byte[] head = SuperHead.of(OneHalf.table(), 2, 65536, 4096);
        List<Sectors> at = List.of(new Sectors(8192, 16), new Sectors(2048, 8));
        Lp.Metadata m = Lp.parse(SpareTable.of(head, "cache", 1 << 24, at, 24 * 512), 0, SpareTable.of(head, "cache", 1 << 24, at, 24 * 512).length);
        List<String> said = new ArrayList<>();
        for (Lp.Extent e : m.find("system").extents) said.add(e.targetSource + " " + e.targetData + "+" + e.numSectors);
        assertThat(said).containsExactly("1 8192+16", "1 2048+8").inOrder();
        assertThat(m.find("system").attributes).isEqualTo(Lp.ATTR_READONLY);
        assertThat(m.bdevs.get(1).name + " " + m.bdevs.get(1).size).isEqualTo("cache " + (1 << 24));
        for (List<Sectors> wrong : List.of(List.<Sectors>of(), List.of(new Sectors(7, 24)), List.of(new Sectors(32760, 24)), List.of(new Sectors(4096, 16), new Sectors(4104, 8)), List.of(new Sectors(4096, 25))))
            assertThrows(Lp.LpException.class, () -> SpareTable.of(head, "cache", 1 << 24, wrong, 24 * 512));
    }

    /** a file with a hole, of another length or not there has no place that a table could name */
    @Test
    void placesOfAFile() throws Exception {
        OneHalf s = play6();
        byte[] b = new byte[3 * 4096];
        b[0] = b[2 * 4096] = 1;
        s.put("/metadata/lumen/system.img", b);
        s.d.hold("/metadata", true);
        try (Blk raw = s.d.open(s.d.byName("cache"), false)) {
            assertThat(assertThrows(IOException.class, () -> SpareFile.places(raw, SpareFile.IMAGE, b.length)).getMessage()).contains("a hole at block 1");
            assertThat(assertThrows(IOException.class, () -> SpareFile.places(raw, SpareFile.IMAGE, 4096)).getMessage()).contains("12288 bytes on the disk, not 4096");
            assertThat(assertThrows(IOException.class, () -> SpareFile.places(raw, "/lumen/none", 4096)).getMessage()).contains("no /lumen/none");
            assertThrows(IOException.class, () -> SpareFile.places(raw, "/lumen", 4096));
        }
    }
}
