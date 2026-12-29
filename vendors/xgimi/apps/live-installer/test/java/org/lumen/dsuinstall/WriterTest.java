// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.lumen.dsuinstall.Installs.failing;
import static org.lumen.dsuinstall.Installs.hb;
import static org.lumen.dsuinstall.Installs.line;
import static org.lumen.dsuinstall.Installs.z9x;
import static org.lumen.dsuinstall.StockSet.sha;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.function.Executable;
import org.lumen.areas.Bin;
import org.lumen.areas.Sectors;

/** Each write on its own: over the planned space only, with what was meant, brought to the disk and read back. */
@ExtendWith(FreshFolder.class)
final class WriterTest {
    private static final String SYSTEM = "lumen_dsu_system", GAPPS = "lumen_dsu_gapps";

    private Scenario s;
    private Plan p;
    private Writer w, dry;
    private final List<String> lines = new ArrayList<>();
    private final List<Long> progress = new ArrayList<>();

    private void on(Scenario projector) {
        s = projector;
        Engine e = new Engine(s.d, new Engine.Listener() {
            @Override public void step(String id, int n, int total) { }

            @Override public void progress(long done, long total) { progress.add(done * 1000 / total); }

            @Override public void line(String text) { lines.add(text); }
        });
        p = e.check();
        assertThat(failing(p)).isNull();
        w = new Writer(e.d, e.l, true, new WriteGuard(e.d, p));
        dry = new Writer(e.d, e.l, false, new WriteGuard(e.d, p));
        lines.clear();
        progress.clear();
        s.d.events.clear();
    }

    private static Engine.Failure fails(String step, String why, Executable x) {
        Engine.Failure f = assertThrows(Engine.Failure.class, x);
        assertThat(f.step + ": " + f.getMessage()).isEqualTo(step + ": " + why);
        return f;
    }

    /** the storage keeps other bytes than it was given, without a word */
    private static byte[] spoiled(String path, long off, byte[] data) {
        byte[] x = data.clone();
        x[x.length - 1] ^= 1;
        return x;
    }

    private byte[] placed(String partition, int n) throws Exception {
        long at = p.lp.placed.get(partition).offsetBytes();
        return Arrays.copyOfRange(s.superBytes(), (int) at, (int) at + n);
    }

    @Test
    void aPieceIsWrittenAndReadBack() throws Exception {
        on(hb());
        byte[] was = s.read("vbmeta_b");
        dry.put(s.d.byName("vbmeta_b"), 0, p.vbmetaNew, "vbmeta_b");
        assertThat(s.read("vbmeta_b")).isEqualTo(was);
        w.put(s.d.byName("vbmeta_b"), 0, p.vbmetaNew, "vbmeta_b");
        assertThat(s.read("vbmeta_b")).isEqualTo(p.vbmetaNew);
        assertThat(lines).containsExactly("WOULD: write vbmeta_b (" + p.vbmetaNew.length + " bytes at 0 of /dev/block/by-name/vbmeta_b)", "written: vbmeta_b").inOrder();
        s.d.storage = WriterTest::spoiled;
        assertThat(fails("write", "vbmeta_b: read-back differs", () -> w.put(s.d.byName("vbmeta_b"), 0, p.vbmetaNew, "vbmeta_b")).stockSafe).isFalse();
        assertThat(lines).hasSize(2);
    }

    /** the running system goes into the planned space, piece by piece, and the device over that space is gone at the end */
    @Test
    void theSystemIsCopied() throws Exception {
        on(hb());
        byte[] img = Files.readAllBytes(s.system.toPath());
        Sectors at = p.lp.placed.get("system_b");
        dry.viaDm(SYSTEM, at, p.sourcePath, img.length, sha(img, img.length), null);
        assertThat(s.d.events).isEmpty();
        assertThat(lines).containsExactly("WOULD: dm-linear lumen_dsu_system = super sectors " + at.start() + "+" + at.count() + ", write " + Bin.mib(img.length) + " MiB");
        w.viaDm(SYSTEM, at, p.sourcePath, img.length, sha(img, img.length), null);
        assertThat(placed("system_b", img.length)).isEqualTo(img);
        assertThat(s.d.events).containsExactly("dmCreate lumen_dsu_system rw", "write-open dm lumen_dsu_system", "dmDelete lumen_dsu_system").inOrder();
        assertThat(lines.get(1)).isEqualTo("written: lumen_dsu_system (" + Bin.mib(img.length) + " MiB at sector " + at.start() + ")");
        assertThat(progress.size()).isGreaterThan(1);
        assertThat(progress).isInStrictOrder();
        assertThat(progress.get(progress.size() - 1)).isEqualTo(1000);
    }

    /** what stops the copy of the system: the source is another one now, the storage keeps something else, the device has another size */
    @Test
    void theCopyOfTheSystemIsChecked() throws Exception {
        on(hb());
        byte[] img = Files.readAllBytes(s.system.toPath());
        Sectors at = p.lp.placed.get("system_b");
        fails("plan", "lumen_dsu_system: " + (at.bytes() + 1) + " bytes do not fit the planned " + at.bytes(), () -> w.viaDm(SYSTEM, at, p.sourcePath, at.bytes() + 1, "", null));
        fails("system", "the running image changed while copying", () -> w.viaDm(SYSTEM, at, p.sourcePath, img.length, sha(img, img.length - 1), null));
        assertThat(s.d.events).contains("dmDelete lumen_dsu_system");
        s.d.storage = WriterTest::spoiled;
        assertThat(fails(SYSTEM, "read-back differs", () -> w.viaDm(SYSTEM, at, p.sourcePath, img.length, sha(img, img.length), null)).stockSafe).isTrue();
        assertThat(s.d.dm).doesNotContainKey(SYSTEM);
        // a whole partition fits exactly
        s.d.storage = (path, off, data) -> data;
        byte[] all = s.random((int) at.bytes());
        w.viaDm(SYSTEM, at, null, all.length, sha(all, all.length), all);
        assertThat(placed("system_b", all.length)).isEqualTo(all);
        assertThat(assertThrows(Engine.Failure.class, () -> w.viaDm(SYSTEM, at, null, 0, sha(all, 0), new byte[0]))).hasMessageThat().contains("odd write");
    }

    /** the same for the file with the Google services, which has to be the one of the check */
    @Test
    void theFileWithGoogleIsCopied() throws Exception {
        Scenario z = z9x();
        GoogleKit.yes(z);
        on(z);
        Sectors at = p.lp.placed.get(Google.PART + "_b");
        byte[] x = s.random((int) Math.min(at.bytes(), 3 << 19));
        File f = new File(s.root, "file");
        Files.write(f.toPath(), x);
        dry.viaDmFile(GAPPS, at, f, x.length, sha(x, x.length));
        assertThat(s.d.events).isEmpty();
        assertThat(lines).containsExactly("WOULD: dm-linear lumen_dsu_gapps = super sectors " + at.start() + "+" + at.count() + ", write " + Bin.mib(x.length) + " MiB");
        w.viaDmFile(GAPPS, at, f, x.length, sha(x, x.length));
        assertThat(placed(Google.PART + "_b", x.length)).isEqualTo(x);
        assertThat(s.d.events).containsExactly("dmCreate lumen_dsu_gapps rw", "write-open dm lumen_dsu_gapps", "dmDelete lumen_dsu_gapps").inOrder();
        assertThat(lines.get(1)).isEqualTo("written: lumen_dsu_gapps (" + Bin.mib(x.length) + " MiB at sector " + at.start() + ")");
        assertThat(progress.get(progress.size() - 1)).isEqualTo(1000);
        fails("plan", "lumen_dsu_gapps: no planned extent", () -> w.viaDmFile(GAPPS, null, f, x.length, ""));
        fails("plan", "lumen_dsu_gapps: " + (at.bytes() + 1) + " bytes do not fit the planned " + at.bytes(), () -> w.viaDmFile(GAPPS, at, f, at.bytes() + 1, ""));
        fails("google", "lumen_dsu_gapps: the add-on image has " + x.length + " bytes, planned " + (x.length - 1), () -> w.viaDmFile(GAPPS, at, f, x.length - 1, ""));
        fails("google", "the add-on image changed after the check", () -> w.viaDmFile(GAPPS, at, f, x.length, sha(x, x.length - 1)));
        s.d.storage = WriterTest::spoiled;
        fails(GAPPS, "read-back differs", () -> w.viaDmFile(GAPPS, at, f, x.length, sha(x, x.length)));
        assertThat(s.d.dm).doesNotContainKey(GAPPS);
        Files.write(f.toPath(), new byte[0]);
        assertThat(assertThrows(Engine.Failure.class, () -> w.viaDmFile(GAPPS, at, f, 0, sha(x, 0)))).hasMessageThat().contains("odd write");
        s.d.storage = (path, off, data) -> data;
        byte[] all = s.random((int) at.bytes());
        Files.write(f.toPath(), all);
        w.viaDmFile(GAPPS, at, f, all.length, sha(all, all.length));
        assertThat(placed(Google.PART + "_b", all.length)).isEqualTo(all);
        // more than one piece, and the last one not a whole one
        byte[] pieces = s.random((3 << 19) + 77);
        Files.write(f.toPath(), pieces);
        w.viaDmFile(SYSTEM, p.lp.placed.get("system_b"), f, pieces.length, sha(pieces, pieces.length));
        assertThat(placed("system_b", pieces.length)).isEqualTo(pieces);
    }

    /** what the new table says is where the data is, or the install stops before the switch */
    @Test
    void theDataIsReadThroughTheNewTable() throws Exception {
        on(hb());
        byte[] img = Files.readAllBytes(s.system.toPath());
        w.viaDm(SYSTEM, p.lp.placed.get("system_b"), p.sourcePath, img.length, sha(img, img.length), null);
        s.d.events.clear();
        w.checkThroughTable(p.lp.table, "system_b", img.length, sha(img, img.length));
        assertThat(s.d.events).containsExactly("dmCreate lumen_dsu_check ro", "dmDelete lumen_dsu_check").inOrder();
        assertThat(lines.get(lines.size() - 1)).isEqualTo("checked through the new table: system_b");
        fails("table", "odm_b missing from the new table", () -> w.checkThroughTable(p.lp.table, "odm_b", 4096, ""));
        fails("table", "vendor_b through the new table differs", () -> w.checkThroughTable(p.lp.table, "vendor_b", 4096, sha(img, 4096)));
        assertThat(s.d.dm).doesNotContainKey("lumen_dsu_check");
    }

    /** what was in slot b is kept beside the trial, for a person who has to look at it */
    @Test
    void theBackups() throws Exception {
        on(hb());
        byte[] x = s.random((2 << 20) + 777);
        s.put(s.d.byName("optee_b"), x);
        File f = new File(s.root, "optee_b.img");
        dry.savePartition(s.d.byName("optee_b"), f);
        dry.saveFile(f, x);
        assertThat(f.exists()).isFalse();
        assertThat(lines).containsExactly("WOULD: back up optee_b.img", "WOULD: back up optee_b.img");
        w.savePartition(s.d.byName("optee_b"), f);
        assertThat(Files.readAllBytes(f.toPath())).isEqualTo(x);
        w.saveFile(f, new byte[] {1, 2, 3});
        assertThat(Files.readAllBytes(f.toPath())).isEqualTo(new byte[] {1, 2, 3});
        // a backup that cannot be brought to the disk is none: /dev/null has no disk
        File nowhere = new File("/dev/null");
        assertThrows(IOException.class, () -> w.saveFile(nowhere, x));
        assertThrows(IOException.class, () -> w.savePartition(s.d.byName("optee_b"), nowhere));
    }
}
