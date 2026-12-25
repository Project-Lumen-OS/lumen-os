// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.fwcopy;

import static com.google.common.truth.Truth.assertWithMessage;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;

/**
 * A projector in memory: the partitions of both halves, the files of the running vendor, the two boot areas of its eMMC and its boot record. It
 * writes down in order what is done to them, and it can have the faults of a real one: a bad read or write, a source that changes, a loss of power.
 */
final class Projector implements Blocks, BootAreas, Halves, Journal {
    static final int HEAD = FwCopy.HEAD, BIG = FwCopy.CHUNK + 2 * HEAD, SMALL = 2 * HEAD, AREA = 5 * HEAD;
    static final byte[] WRITER = "the post-install step of this stock".getBytes(StandardCharsets.US_ASCII);
    /** A first stage as short as a test wants it. The projector itself writes into two ranges of it. */
    static final PostWrite STAGE = new PostWrite("rom_emmc_boot", "/vendor/bin/rom_emmc_boot.bin", "/vendor/bin/postinst_mtk", FwModel.list(sha(WRITER)), "mmcblk0boot0", "mmcblk0boot1",
            new long[] {0x1100, 0x1200}, new long[] {0x2400, 0x2500});
    static final int STAGE_BYTES = 3 * HEAD + 300;
    private static final List<String> STOCK = FwModel.list("boot,dtbo,mboot,optee,system,vbmeta,xgimiconfig"), PAIRS = FwModel.list("boot,dtbo,mboot,optee,rom_emmc_boot,vbmeta,xgimiconfig");
    static final FwModel MODEL = new FwModel("test", STOCK, PAIRS, FwModel.list(""), "test", FwModel.list("mboot"), FwModel.list("xgimiconfig"), STAGE);
    /** One that never lets its MBoot be written, as the Z9X HB once was. */
    static final FwModel KEEPS_MBOOT = new FwModel("test", STOCK, PAIRS, FwModel.list("mboot"), "test", FwModel.list(""), FwModel.list(""));

    /** The power goes in the middle of a write. What was written stays. */
    static final class PowerCut extends RuntimeException { }

    final FwModel model;
    /** The running half and the other one. */
    final String s, t;
    final Map<String, byte[]> parts = new TreeMap<>(), files = new TreeMap<>();
    final List<String> events = new ArrayList<>(), lines = new ArrayList<>(), progress = new ArrayList<>();
    /** Every state that was written into the journal. */
    final List<String> states = new ArrayList<>();
    /** How often a partition was read from its beginning. */
    final Map<String, Integer> reads = new TreeMap<>();

    /** The partition with a bad read, with a bad write, with a write that lands wrong. */
    String badRead, badWrite, wrongWrite;
    /** The partition that changes while its body is copied. */
    String changes;
    /** The bytes that are written before the power goes, -1: it stays. */
    long powerFor = -1;
    boolean refusesRecord, badJournal, staysLocked, cannotLock, staysOpen, noExtCsd;
    int extCsd;
    final Map<String, String> links = new TreeMap<>();
    private final Map<String, Boolean> open = new TreeMap<>();
    String journal;
    FwCopy copy;

    /** Its other half differs in these partitions. */
    Projector(FwModel model, String running, String... different) {
        this.model = model;
        s = running;
        t = running.equals("_a") ? "_b" : "_a";
        for (String name : model.pairs) {
            PostWrite post = FwSet.of(model, null).post(name);
            boolean differs = Arrays.asList(different).contains(name);
            if (post == null) {
                byte[] b = bytes(name, name.equals("boot") ? BIG : SMALL);
                parts.put(name + s, b);
                parts.put(name + t, differs ? bytes("another " + name, b.length) : b.clone());
            } else {
                byte[] f = bytes(name, post == STAGE ? STAGE_BYTES : (int) post.deviceWritten.get(post.deviceWritten.size() - 1)[1] + 3000);
                files.put(post.file, f);
                files.put(post.writer, WRITER);
                parts.put(name + s, area(post, f, 1));
                parts.put(name + t, area(post, differs ? bytes("another " + name, f.length) : f, 2));
            }
        }
        for (String one : new String[] {"misc", "super", "xgimicri", "persist"}) parts.put(one, bytes(one, HEAD));
        links.put("rom_emmc_boot_a", "mmcblk0boot0");
        links.put("rom_emmc_boot_b", "mmcblk0boot1");
        extCsd = running.equals("_a") ? 0x08 : 0x10;
        starts();
    }

    private static byte[] bytes(String name, int n) {
        byte[] b = new byte[n];
        new Random(name.hashCode()).nextBytes(b);
        b[0] = 1;
        return b;
    }

    /** A boot area as the stock leaves it: the file, one byte that the projector has written itself, and zeros. */
    private static byte[] area(PostWrite post, byte[] file, int own) {
        byte[] a = Arrays.copyOf(file, Math.max(AREA, file.length + HEAD));
        a[(int) post.deviceWritten.get(0)[0]] ^= (byte) own;
        return a;
    }

    static String sha(byte[] b) { return FwPlan.hex(FwPlan.sha256().digest(b)); }

    /** It starts again, as after a loss of power: the boot areas are closed, and nothing is written down yet. */
    Projector starts() {
        powerFor = -1;
        open.clear();
        events.clear();
        lines.clear();
        copy = new FwCopy(this, this, this, new FwCopy.Log() {
            @Override public void line(String line) { lines.add(line); }
            @Override public void progress(long done, long total) { progress.add(done + "/" + total); }
        }, this);
        return this;
    }

    FwSet set() { return FwSet.of(model, parts.keySet()); }

    FwPlan plan(String... keptAsTheyAre) throws IOException { return copy.plan(set(), s, t, Collections.emptyMap(), Arrays.asList(keptAsTheyAre)); }

    /** The install as the user has allowed it. */
    FwResult installs() throws IOException { return copy.run(plan(), Mode.REAL, true); }

    byte[] stage() { return files.get(STAGE.file); }

    void flip(String partition, int at) { parts.get(partition)[at] ^= 1; }

    void zeroHead(String partition) { Arrays.fill(parts.get(partition), 0, HEAD, (byte) 0); }

    Map<String, String> hashes() {
        Map<String, String> h = new TreeMap<>();
        parts.forEach((name, b) -> h.put(name, sha(b)));
        return h;
    }

    /** The half that runs, and what both halves share, is as it was. */
    void runningHalfIs(Map<String, String> before) {
        Map<String, String> now = hashes();
        before.forEach((name, hash) -> {
            if (!name.endsWith(t)) assertWithMessage(name).that(now.get(name)).isEqualTo(hash);
        });
        for (String e : events) if (e.startsWith("open ")) assertWithMessage("opened for writing").that(e).endsWith(t);
    }

    /** Both halves start the same system: every partition of the set, and the first stage but for what the projector writes itself. */
    void halvesAreTheSame() {
        for (String name : set().compared()) {
            PostWrite post = set().post(name);
            for (String half : new String[] {s, t}) {
                if (post == null) assertWithMessage(name + half).that(sha(parts.get(name + half))).isEqualTo(sha(parts.get(name + s)));
                else assertWithMessage(name + half).that(post.differs(files.get(post.file), parts.get(name + half))).isNull();
            }
        }
    }

    boolean touchedNothing() { return events.isEmpty() && journal == null; }

    // ------------------------------------------------------------------ the partitions
    @Override public boolean exists(String name) { return parts.containsKey(name); }

    @Override public Handle open(String name, boolean write) throws IOException {
        byte[] b = parts.get(name);
        if (b == null) throw new IOException("no " + name);
        if (write && links.containsKey(name) && !open.getOrDefault(links.get(name), false)) throw new IOException(name + ": Operation not permitted");
        if (write) events.add("open " + name);
        return new Handle() {
            @Override public long size() { return b.length; }

            @Override public void read(long off, byte[] to, int o, int n) throws IOException {
                if (name.equals(badRead)) throw new IOException("read error on " + name);
                if (off == 0) reads.merge(name, 1, Integer::sum);
                if (name.equals(changes) && off == HEAD) b[b.length - 5] ^= 1;       // only a copy reads from here
                if (off + n > b.length) throw new IOException("read outside " + name);
                System.arraycopy(b, (int) off, to, o, n);
            }

            @Override public void write(long off, byte[] from, int o, int n) throws IOException {
                if (!write) throw new IOException(name + " is opened to read");
                if (name.equals(badWrite)) throw new IOException("write error on " + name);
                if (off + n > b.length) throw new IOException("write outside " + name);
                events.add("write " + name + " " + off + "+" + n);
                for (int i = 0; i < n; i++) {
                    if (powerFor == 0) throw new PowerCut();
                    if (powerFor > 0) powerFor--;
                    b[(int) off + i] = from[o + i];
                }
                if (name.equals(wrongWrite) && off > 0) b[(int) off] ^= 1;
            }

            @Override public void sync() { events.add("sync " + name); }

            @Override public void close() { }
        };
    }

    // ------------------------------------------------------------------ the boot areas
    @Override public String node(String name) { return links.get(name); }

    @Override public int partitionConfig(String disk) throws IOException {
        if (noExtCsd || !disk.equals("mmcblk0")) throw new IOException("no ext_csd of " + disk);
        return extCsd;
    }

    @Override public boolean readOnly(String node) { return !open.getOrDefault(node, false); }

    @Override public void setReadOnly(String node, boolean readOnly) throws IOException {
        events.add((readOnly ? "lock " : "unlock ") + node);
        if (readOnly && cannotLock) throw new IOException("sysfs");
        if (readOnly ? !staysOpen : !staysLocked) open.put(node, !readOnly);
    }

    @Override public byte[] vendorFile(String path) throws IOException {
        if (!files.containsKey(path)) throw new IOException("no " + path);
        return files.get(path).clone();
    }

    // ------------------------------------------------------------------ the boot record and the journal
    @Override public boolean markUnbootable(int half) {
        events.add("unbootable " + half);
        return !refusesRecord;
    }

    @Override public String read() throws IOException {
        if (badJournal) throw new IOException("no journal");
        return journal;
    }

    @Override public void write(String state) throws IOException {
        if (badJournal) throw new IOException("no journal");
        journal = state;
        states.add(state.split("\n")[1].substring("state=".length()) + state.split("\n")[3].substring("done".length()));
    }
}
