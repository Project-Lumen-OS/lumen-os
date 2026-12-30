// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.areas;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Updates of a projector with one half. Its boot loader takes nothing back, so whatever happens to a write, a whole system has to start. */
final class AreaUpdateTest {
    @TempDir Path folder;
    private int nr;

    private TwoAreas projector() throws Exception { return new TwoAreas(folder.resolve("p" + nr++), "one", Map.of()); }

    /** one that has had its first update, so its system lies in super and the one before in the file */
    private TwoAreas updated() throws Exception {
        TwoAreas p = projector();
        assertThat(p.update("two")).isNull();
        p.boot();
        proven(p);
        return p;
    }

    /** what the gate of the new version does behind its first complete start */
    private static void proven(TwoAreas p) throws IOException {
        byte[] misc = p.partition("misc");
        AreaNote n = AreaNote.read(Arrays.copyOfRange(misc, (int) AreaNote.OFFSET, (int) AreaNote.OFFSET + AreaNote.SIZE));
        System.arraycopy(new AreaNote(AreaNote.KEPT, 0, n.next(), n.before()).bytes(), 0, misc, (int) AreaNote.OFFSET, AreaNote.SIZE);
        p.partition("misc", misc);
    }

    private static String keeps(TwoAreas p) throws Exception {
        byte[] sup = p.partition("super");
        Lp.Metadata m = Lp.readSlot(sup, 1, false);
        assertThat(Lp.readSlot(sup, 1, true).sha256).isEqualTo(m.sha256);
        return m.bdevs.get(m.find("system").extents.get(0).targetSource).name;
    }

    @Test
    void theFirstOneTakesThePlaceOfTheStock() throws Exception {
        TwoAreas p = projector();
        byte[] sup = p.partition("super"), cache = p.partition("cache"), misc = p.partition("misc");
        assertThat(p.starts()).isEqualTo("one");
        assertThat(p.update("two")).isNull();
        assertThat(p.starts()).isEqualTo("two");
        assertThat(keeps(p)).isEqualTo("cache");
        // the running system, the vendor and everything else of super and misc are as they were
        assertThat(Arrays.equals(p.partition("cache"), cache)).isTrue();
        byte[] now = p.partition("super");
        for (int slot = 0; slot < 2; slot++) for (long at : Lp.slotOffsets(Lp.geometry(sup), slot)) System.arraycopy(sup, (int) at, now, (int) at, 65536);
        System.arraycopy(sup, 2048 * 512, now, 2048 * 512, TwoAreas.IMAGE);
        assertThat(Arrays.equals(now, sup)).isTrue();
        now = p.partition("misc");
        AreaNote note = AreaNote.read(Arrays.copyOfRange(now, (int) AreaNote.OFFSET, (int) AreaNote.OFFSET + AreaNote.SIZE));
        assertThat(note.state() + note.starts()).isEqualTo("try0");
        Arrays.fill(now, (int) AreaNote.OFFSET, (int) AreaNote.OFFSET + AreaNote.SIZE, (byte) 0);
        assertThat(now).isEqualTo(misc);
        // a table over super alone: nothing holds the other partition any more
        assertThat(Lp.readSlot(p.partition("super"), 0, false).bdevs).hasSize(1);
    }

    @Test
    void theTwoAreasTakeTurns() throws Exception {
        TwoAreas p = updated();
        for (String next : List.of("three", "four", "five", "six")) {
            String before = p.runs;
            assertThat(p.update(next)).isNull();
            p.boot();
            assertThat(p.runs).isEqualTo(next);
            assertThat(keeps(p)).isEqualTo(next.equals("four") || next.equals("six") ? "cache" : "super");
            // the one before is whole: its table brings it back
            byte[] sup = p.partition("super"), now = sup.clone();
            for (int copy = 0; copy < 2; copy++) System.arraycopy(sup, (int) Lp.slotOffsets(Lp.geometry(sup), 1)[copy], now, (int) Lp.slotOffsets(Lp.geometry(sup), 0)[copy], 65536);
            p.partition("super", now);
            assertThat(p.starts()).isEqualTo(before);
            p.partition("super", sup);
            proven(p);
        }
        // whoever mounts the partition later finds a file system, with the files of the maker
        assertThat(Files.readString(Path.of(p.mountRw("cache"), "of the maker"))).isEqualTo("x");
    }

    /** The power goes at each write, before it, in the middle of it and behind it. */
    @Test
    void aWholeSystemStartsWheneverThePowerGoes() throws Exception {
        for (boolean first : new boolean[] {true, false}) {
            String runs = first ? "one" : "two";
            Set<String> seen = new HashSet<>();
            for (int cut = 0; ; cut++) {
                boolean cameToIt = false;
                for (int part = 0; part < 3; part++) {
                    TwoAreas p = first ? projector() : updated();
                    AreaOrder o = p.order("next");
                    AtomicInteger n = new AtomicInteger();
                    int at = cut, much = part;
                    p.disk = (partition, off, data) -> {
                        if (n.getAndIncrement() == at) p.cut(partition, off, data, much == 0 ? 0 : much == 1 ? Math.min(300, data.length / 2) : data.length);
                        return data;
                    };
                    try {
                        p.update(o);
                    } catch (TwoAreas.PowerCut gone) {
                        cameToIt = true;
                    }
                    p.disk = (partition, off, data) -> data;
                    String starts = p.starts();
                    assertWithMessage("write " + cut + ", part " + part + " of an update of " + runs).that(starts).isAnyOf(runs, "next");
                    seen.add(starts);
                    if (starts.equals(runs)) {
                        // and the next try goes through, whatever this one has left
                        p.boot();
                        assertWithMessage("a second try behind write " + cut).that(p.update(o)).isNull();
                        assertThat(p.starts()).isEqualTo("next");
                    }
                }
                if (!cameToIt) break;
                assertThat(cut).isLessThan(20);
            }
            assertThat(seen).containsExactly(runs, "next");
        }
    }

    /** A write that the disk refuses, or keeps with another byte. */
    @Test
    void aFailedWriteLeavesTheRunningVersion() throws Exception {
        for (boolean first : new boolean[] {true, false})
            for (boolean silent : new boolean[] {false, true})
                for (int bad = 0; ; bad++) {
                    TwoAreas p = first ? projector() : updated();
                    String runs = p.runs, about = "write " + bad + (silent ? " with another byte" : " refused") + ", " + runs;
                    AreaOrder o = p.order("next");
                    AtomicInteger n = new AtomicInteger();
                    int which = bad;
                    p.disk = (partition, off, data) -> {
                        if (n.getAndIncrement() != which) return data;
                        if (!silent) throw new IOException("I/O error");
                        byte[] other = data.clone();
                        // in the image or the table itself, for the rest of a file system nobody reads here
                        other[partition.equals("cache") ? place(data, p.images("next")) : 100] ^= 1;
                        return other;
                    };
                    AreaFailure f = p.update(o);
                    if (n.get() <= bad) {
                        assertWithMessage(about).that(f).isNull();
                        break;
                    }
                    assertWithMessage(about).that(f).isNotNull();
                    assertWithMessage(about).that(f.why).isEqualTo(AreaFailure.Why.DISK);
                    assertWithMessage(about).that(p.starts()).isEqualTo(runs);
                    p.disk = (partition, off, data) -> data;
                    p.boot();
                    assertWithMessage(about + ": " + p.log).that(p.update(o)).isNull();
                }
    }

    /** where the partition has a block of the image that no other file has */
    private static int place(byte[] all, byte[] image) {
        int of = 0;
        while (Arrays.equals(image, of, of + 64, new byte[64], 0, 64) || Bin.u32le(image, of) == Bin.u32le(image, of + 4)) of += 4096;
        for (int at = 0; at < all.length; at += 4096) if (Arrays.equals(all, at, at + 4096, image, of, of + 4096)) return at;
        throw new IllegalStateException("the image is not there");
    }

    /** a disk that takes nothing any more in the last step cannot be put right, and nobody says that it is */
    @Test
    void saysWhenNobodyKnowsWhatStarts() throws Exception {
        TwoAreas p = projector();
        AtomicInteger tables = new AtomicInteger();
        p.disk = (partition, off, data) -> {
            if (partition.equals("super") && data.length == 65536 && tables.incrementAndGet() > 3) {
                if (tables.get() == 4) return new byte[data.length];   // the first copy of the table that starts
                throw new IOException("I/O error");
            }
            return data;
        };
        AreaFailure f = p.update("two");
        assertThat(f.why).isEqualTo(AreaFailure.Why.HALF);
        assertWithMessage("by the second copy, and the new version is as whole as the running one").that(p.starts()).isEqualTo("two");
    }

    @Test
    void whatIsNotTheImageOfTheManifest() throws Exception {
        TwoAreas p = projector();
        AreaOrder good = p.order("two");
        assertThat(p.update(new AreaOrder(good.pack(), good.size(), "0".repeat(64), "two", "cache")).why).isEqualTo(AreaFailure.Why.PACKAGE);
        assertThat(p.update(new AreaOrder(good.pack(), good.size() + 4096, good.sha256(), "two", "cache")).why).isEqualTo(AreaFailure.Why.PACKAGE);
        Files.write(p.root.resolve("empty.zip"), new byte[] {'P', 'K', 5, 6, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0});
        assertThat(p.update(new AreaOrder("/empty.zip", good.size(), good.sha256(), "two", "cache")).why).isEqualTo(AreaFailure.Why.PACKAGE);
        assertThat(p.starts()).isEqualTo("one");
        assertWithMessage("no table was touched").that(keeps(p)).isEqualTo("super");
    }

    /** What a system lacks is found before its table is written. */
    @Test
    void whatCannotStartHereIsNotStarted() throws Exception {
        String props = "/system/product/etc/build.prop", said = "ro.lumen.build_id=two\nro.lumen.device=one\nro.lumen.models=ONE\nro.lumen.ota.gate=1\n";
        Map<String[], String> all = Map.ofEntries(
                Map.entry(new String[] {props, said.replace("=two", "=other")}, "ro.lumen.build_id is other"),
                Map.entry(new String[] {props, said.replace("=one", "=another")}, "ro.lumen.device is another"),
                Map.entry(new String[] {props, said.replace("=ONE", "=TWO THREE")}, "it is for TWO THREE"),
                Map.entry(new String[] {props, said.replace("gate=1", "gate=0")}, "it cannot take itself back"),
                Map.entry(new String[] {"/system/build.prop", "ro.build.version.sdk=33\n"}, "its Android is older"),
                Map.entry(new String[] {"/system/bin/init", "\177ELF\2\1\1" + "\0".repeat(9) + "\3\0\u00b7\0" + "\0".repeat(8)}, "its init is another kind"),
                Map.entry(new String[] {"/system/bin/init", "#!/system/bin/sh, which is no program"}, "no program"),
                Map.entry(new String[] {"/system/system_ext/apex/com.android.vndk.v30.apex", null}, "it has no /system/system_ext/apex/com.android.vndk.v30.apex"),
                Map.entry(new String[] {"/system/etc/selinux/mapping/30.0.cil", null}, "it has no /system/etc/selinux/mapping/30.0.cil"),
                Map.entry(new String[] {"/system/etc/lumen/lumen_port_k1.ko", null}, "it has no /system/etc/lumen/lumen_port_k1.ko"),
                Map.entry(new String[] {"/system/system_ext/etc/init/config/skip_mount.cfg", "/product\n"}, "it would mount /cache"),
                Map.entry(new String[] {"/system/etc/init/lumen_areas.rc", "on init\n"}, "it cannot take itself back"),
                Map.entry(new String[] {"/system/etc/lumen/lumen_ota.sh", "exit 0\n"}, "it cannot take itself back"),
                Map.entry(new String[] {"/system/etc/lumen/ota_gate.conf", "hal=aidl\n"}, "it cannot take itself back"));
        for (Map.Entry<String[], String> one : all.entrySet()) {
            TwoAreas p = projector();
            AreaFailure f = p.update(p.order("two", p.system("two", one.getKey())));
            assertWithMessage(one.getValue()).that(f).isNotNull();
            assertThat(f.getMessage()).contains(one.getValue());
            assertThat(p.starts()).isEqualTo("one");
            assertWithMessage("no table was touched").that(keeps(p)).isEqualTo("super");
        }
        TwoAreas p = projector();
        byte[] noSystem = new byte[TwoAreas.IMAGE];
        assertThat(p.update(p.order("two", noSystem)).getMessage()).contains("cannot mount");
        assertThat(p.starts()).isEqualTo("one");
    }

    @Test
    void theStateOfTheProjector() throws Exception {
        TwoAreas p = projector();
        p.props.put("ro.boot.slot_suffix", "_a");
        assertThat(p.update("two").getMessage()).isEqualTo("this projector has a second half");
        p.props.put("ro.boot.slot_suffix", "");
        p.props.put("ro.gsid.image_running", "1");
        assertThat(p.update("two").why).isEqualTo(AreaFailure.Why.STATE);
        p.props.put("ro.gsid.image_running", "0");
        AreaOrder o = p.order("two");
        assertThat(p.update(new AreaOrder(o.pack(), o.size(), o.sha256(), "two", "another")).getMessage()).contains("the other place is another");
        // finished, and no restart yet
        assertThat(p.update("two")).isNull();
        assertThat(p.update("three").getMessage()).contains("a restart waits");
        assertThat(p.starts()).isEqualTo("two");
        // started, and not proven
        p.boot();
        assertThat(p.update("three").getMessage()).isEqualTo("the running version has not proven itself yet");
        proven(p);
        // somebody has mounted the partition where the file goes
        p.busy.add("cache");
        assertThat(p.update("three").getMessage()).contains("busy");
        p.busy.clear();
        p.free = TwoAreas.IMAGE + AreaUpdate.MARGIN - 1;
        assertThat(p.update("three").why).isEqualTo(AreaFailure.Why.ROOM);
        p.free = TwoAreas.IMAGE + AreaUpdate.MARGIN;
        assertThat(p.starts()).isEqualTo("two");
        assertThat(p.update("three")).isNull();
    }

    @Test
    void noRoomInSuper() throws Exception {
        TwoAreas p = projector();
        byte[] sup = p.partition("super");
        for (long at : Lp.slotOffsets(Lp.geometry(sup), 0)) {
            Lp.Metadata m = Lp.parse(sup, (int) at, 65536);
            for (long at0 : new long[] {8192, 26624}) m.parts.add(SuperHead.part("other" + at0, "main", at0, 8));
            byte[] made = Arrays.copyOf(Lp.serialize(m), 65536);
            System.arraycopy(made, 0, sup, (int) at, made.length);
        }
        p.partition("super", sup);
        assertThat(p.update("two").why).isEqualTo(AreaFailure.Why.ROOM);
    }

    @Test
    void theUserStopsIt() throws Exception {
        TwoAreas p = projector();
        p.stopped = true;
        assertThat(p.update("two").why).isEqualTo(AreaFailure.Why.STOPPED);
        assertThat(p.starts()).isEqualTo("one");
        // or does not want it when it is finished
        p.stopped = false;
        assertThat(p.undo()).isNull();
        assertThat(p.update("two")).isNull();
        assertThat(p.starts()).isEqualTo("two");
        assertThat(p.undo()).isNull();
        assertThat(p.starts()).isEqualTo("one");
        assertThat(p.update("two")).isNull();
        p.boot();
        assertWithMessage("it runs already").that(p.undo().why).isEqualTo(AreaFailure.Why.STATE);
        assertThat(p.starts()).isEqualTo("two");
    }

    @Test
    void theGuard() throws Exception {
        Lp.Geometry g = Lp.geometry(SuperHead.of(TwoAreas.table(), 2, 65536, 4096));
        long[] starts = Lp.slotOffsets(g, 0), before = Lp.slotOffsets(g, 1);
        AreaGuard guard = new AreaGuard(g, List.of(new Sectors(2048, 16)));
        assertThat(guard.why("super", 2048 * 512, 8192)).isNull();
        assertThat(guard.why("super", 2048 * 512 + 4096, 4096)).isNull();
        for (long[] no : new long[][] {{2048 * 512, 8193}, {2048 * 512 - 1, 10}, {2064 * 512, 1}, {starts[0], 65536}, {before[0], 65536}, {0, 4096}, {-1, 5}, {2048 * 512, 0}})
            assertWithMessage(Arrays.toString(no)).that(guard.why("super", no[0], no[1])).isNotNull();
        assertThat(guard.why("misc", AreaNote.OFFSET, 512)).isNotNull();
        guard.stage = AreaGuard.Stage.BEFORE;
        assertThat(guard.why("super", 2048 * 512, 8192)).isNotNull();
        for (long at : before) assertThat(guard.why("super", at, 65536)).isNull();
        for (long at : starts) assertThat(guard.why("super", at, 65536)).isNotNull();
        assertThat(guard.why("misc", AreaNote.OFFSET, 512)).isNull();
        for (long[] no : new long[][] {{0, 512}, {AreaNote.OFFSET, 1024}, {48 << 10, 64}}) assertThat(guard.why("misc", no[0], no[1])).isNotNull();
        guard.stage = AreaGuard.Stage.SWITCH;
        for (long at : starts) {
            assertThat(guard.why("super", at, 65536)).isNull();
            assertThat(guard.why("super", at, 512)).isNotNull();
        }
        for (String no : List.of("cache", "vendor", "boot", "recovery", "MBOOT", "userdata", "dtbo", "system")) assertThat(guard.why(no, 0, 512)).isEqualTo(no + " is never written");
    }

    @Test
    void theOrder() throws Exception {
        AreaOrder o = new AreaOrder("/data/x.zip", 8192, "ab".repeat(32), "build 1", "cache");
        assertThat(AreaOrder.read(o.bytes())).isEqualTo(o);
        String said = new String(o.bytes());
        for (String[] wrong : new String[][] {{"/data", "data"}, {"8192", "8193"}, {"8192", "0"}, {"8192", "99999999999"}, {"abab", "xyab"}, {"build 1", ""}, {"=cache", "=../cache"}, {"size=", "sizes="}, {"size=8192\n", "size=8192\nsize=4096\n"}})
            assertWithMessage(wrong[1]).that(assertThrows(AreaFailure.class, () -> AreaOrder.read(said.replace(wrong[0], wrong[1]).getBytes())).why).isEqualTo(AreaFailure.Why.STATE);
    }

    @Test
    void theNote() {
        AreaNote n = new AreaNote(AreaNote.TRY, 2, "ab".repeat(32), "cd".repeat(32));
        assertThat(n.bytes()).hasLength(512);
        assertThat(AreaNote.read(n.bytes())).isEqualTo(n);
        AreaNote first = AreaNote.first(new byte[1], new byte[2]);
        assertThat(AreaNote.read(first.bytes())).isEqualTo(new AreaNote(AreaNote.FIRST, 0, Bin.hex(Bin.sha256(new byte[1])), Bin.hex(Bin.sha256(new byte[2]))));
        assertThat(first.open() && n.open()).isTrue();
        assertThat(new AreaNote(AreaNote.KEPT, 0, n.next(), n.before()).open()).isFalse();
        assertThat(AreaNote.read(new byte[512])).isNull();
        String said = new String(n.bytes());
        for (String[] wrong : new String[][] {{" 1 try", " 2 try"}, {"try", "fly"}, {" 2 ", " x "}, {"abab", "xyab"}, {"cd".repeat(32), "ab".repeat(32)}, {"end", ""}, {"end", "end end"}})
            assertWithMessage(wrong[1]).that(AreaNote.read(said.replace(wrong[0], wrong[1]).getBytes())).isNull();
    }

    /** The root side as init starts it: the order out of its file, and every end in properties. */
    @Test
    void theRootSide() throws Exception {
        TwoAreas p = projector();
        Files.write(p.root.resolve("order"), p.order("two").bytes());
        p.props.put(AreaMain.REQUEST, "update");
        assertThat(AreaMain.run(p, "update", "/order")).isEqualTo(0);
        assertThat(p.prop(AreaMain.STATE) + p.prop(AreaMain.PERCENT) + p.prop(AreaMain.WHY) + p.prop(AreaMain.REQUEST)).isEqualTo("done100");
        assertThat(p.starts()).isEqualTo("two");
        assertThat(AreaMain.run(p, "undo")).isEqualTo(0);
        assertThat(p.prop(AreaMain.STATE)).isEqualTo("undone");
        assertThat(p.starts()).isEqualTo("one");
        p.props.put(AreaMain.STOP, "1");
        assertThat(AreaMain.run(p, "update", "/order")).isEqualTo(1);
        assertThat(p.prop(AreaMain.STATE) + " " + p.prop(AreaMain.WHY)).isEqualTo("failed stopped");
        assertThat(AreaMain.run(p, "update", "/none")).isEqualTo(1);
        assertThat(p.prop(AreaMain.WHY)).isEqualTo("state");
        for (String[] no : new String[][] {{}, {""}, {"update"}, {"undo", "/order"}}) assertThat(AreaMain.run(p, no)).isEqualTo(1);
        assertThat(p.starts()).isEqualTo("one");
    }
}
