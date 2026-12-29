// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.lumen.areas.Bin;
import org.lumen.areas.Blk;
import org.lumen.areas.Lp;
import org.lumen.areas.Sectors;

/**
 * A fake projector over plain files under one temp dir, for the host tests:
 * dev/block/by-name/* are files, super is a (sparse) file, device-mapper devices are views over super extents
 * (created by "first-stage init" for the running table, and by dmCreate), mounts return prepared directories,
 * the boot HAL edits the A/B block in the fake misc exactly as AOSP libboot_control does.
 */
final class FakeDevice implements Device {
    final File root;
    final Map<String, String> props = new java.util.concurrent.ConcurrentHashMap<>();   // the heartbeat has a thread of its own
    final Map<String, List<Sectors>> dm = new LinkedHashMap<>();
    final Map<String, Boolean> dmRo = new HashMap<>();
    final Map<String, String> mountDirs = new HashMap<>();      // device name -> prepared dir
    final Map<String, String> running = new HashMap<>();        // device name -> where the running system mounts it
    /** device names a mount refuses as busy although runningMountOf does not name them (held under another layer) */
    final java.util.Set<String> busy = new java.util.HashSet<>();
    final Map<String, List<String>> stacks = new HashMap<>();   // mount point -> dm names under it (top first)
    final Map<String, String> mountPoints = new HashMap<>();    // mount point -> its folder in the fake
    final Map<String, String> payloadDirs = new HashMap<>();    // sha256 of a payload -> prepared dir
    /** everything that happened, in its order: what was said, done and written, and the properties the app follows (SequenceTest) */
    final List<String> journal = java.util.Collections.synchronizedList(new ArrayList<>());
    final List<String> gsiCalls = noted("gsi_tool "), log = noted("said "), events = noted("");

    /** a list whose every new line goes into the journal too */
    private List<String> noted(String what) {
        return new ArrayList<String>() {
            @Override public boolean add(String s) { journal.add(what + s); return super.add(s); }
        };
    }

    List<String> stack = new ArrayList<>();
    boolean failSetActive, noopSetActive, failUnbootable;
    /**
     * zeroPriorityOnly: setUnbootable zeroes the priority and leaves tries (not AOSP). badActivate: the first setActive
     * also marks the target successful (a bad switch). lieSetActive: the first setActive switches but answers "no".
     * noWayBack: after the first setActive every HAL call fails without a change (no way back to stock).
     * noopWayBack: after the first setActive every HAL call answers "yes" and changes nothing (a lying way back).
     * throwOnGsiWipe: gsi_tool wipe throws (an error after the verified slot switch). refuseGsiWipe: it ends with 1. lieUnbootable: setUnbootable
     * answers "yes" and changes nothing.
     */
    boolean zeroPriorityOnly, badActivate, lieSetActive, noWayBack, noopWayBack, throwOnGsiWipe, refuseGsiWipe, lieUnbootable;
    int setActiveCalls;
    String halKind = "bootctl";
    int mounted;

    /**
     * Links the fake resolves (realPath): the eMMC boot areas behind their by-name names and the eMMC card behind
     * /sys/block/mmcblk0/device, as on the units (by-name.txt of the G0130, G0148, G0082, G0111 dumps). A test may
     * point one elsewhere.
     */
    final Map<String, String> links = new HashMap<>();

    FakeDevice(File root) {
        this.root = root;
        links.put("/dev/block/by-name/rom_emmc_boot_a", "/dev/block/mmcblk0boot0");
        links.put("/dev/block/by-name/rom_emmc_boot_b", "/dev/block/mmcblk0boot1");
        links.put("/sys/block/mmcblk0/device", "/sys/devices/platform/mtk-msdc.0/mmc_host/mmc0/mmc0:0001");
    }

    @Override public String realPath(String path) { return links.getOrDefault(path, path); }

    /** sysfs writes land in the fake's files and the events (force_ro of a boot area) */
    @Override public void writeSys(String path, String value) throws IOException {
        if (!path.startsWith("/sys/")) throw new IOException(path + " is no sysfs file");
        events.add("sys " + path + " " + value);
        f(path).getParentFile().mkdirs();
        Files.write(f(path).toPath(), value.getBytes(java.nio.charset.StandardCharsets.US_ASCII));
    }

    /** a file of an update that the disk keeps, as an I/O error does */
    String keepsUpdateFile;

    @Override public void endUpdateFile(String path) throws IOException {
        events.add("end " + path);
        if (!Snapshots.endable(path)) throw new IOException(path + " is no file of an update");
        if (path.equals(keepsUpdateFile)) throw new IOException(path + ": I/O error");
        if (path.equals(Snapshots.STATE)) Files.write(f(path).toPath(), new byte[0]);
        else Files.deleteIfExists(f(path).toPath());
    }

    File f(String abs) { return new File(root, abs.startsWith("/") ? abs.substring(1) : abs); }

    @Override public String prop(String key) { return props.getOrDefault(key, ""); }

    /** properties whose every setprop fails (a denied property) */
    final java.util.Set<String> refuseProps = new java.util.HashSet<>();

    /** as Android: a value over PROP_VALUE_MAX bytes outside ro.* is refused and the old value stays (an event) */
    @Override public void setProp(String key, String value) {
        if (refuseProps.contains(key)
                || !key.startsWith("ro.") && value.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > PROP_VALUE_MAX) {
            events.add("setprop refused " + key);
            return;
        }
        props.put(key, value);
        if (key.matches("sys\\.lumen\\.dsu\\.(step|state|fail|plan|live|fwcopy|fwcopy_plan)")) journal.add(key.substring(14) + "=" + value);
        if (onProp != null) onProp.accept(key, value);
    }

    /** called after every accepted setprop (a test sees the device at the moment a property changes) */
    java.util.function.BiConsumer<String, String> onProp;

    @Override public String byName(String name) { return "/dev/block/by-name/" + name; }

    @Override public String mapper(String name) { return "/dev/block/mapper/" + name; }

    String dmName(String path) { return path.startsWith("/dev/block/mapper/") ? path.substring(18) : null; }

    /** paths exists() denies (a getattr denial) while the listing of their folder still names them */
    final java.util.Set<String> statDenied = new java.util.HashSet<>();
    /** paths list() leaves out (the file came after the folder was listed) while exists() sees them */
    final java.util.Set<String> unlisted = new java.util.HashSet<>();

    @Override public boolean exists(String path) {
        if (statDenied.contains(path)) return false;
        String n = dmName(path);
        if (n != null && dm.containsKey(n)) return true;
        return f(path).exists();
    }

    @Override public byte[] readFile(String path) throws IOException { return Files.readAllBytes(f(path).toPath()); }

    @Override public long size(String path) throws IOException {
        String n = dmName(path);
        if (n != null && dm.containsKey(n)) {
            long s = 0;
            for (Sectors e : dm.get(n)) s += e.bytes();
            return s;
        }
        if (!f(path).exists()) throw new IOException("no " + path);
        return f(path).length();
    }

    @Override public Blk open(String path, boolean write) throws IOException {
        String n = dmName(path);
        if (n != null && dm.containsKey(n)) {
            if (write && dmRo.getOrDefault(n, true)) throw new IOException("dm device " + n + " is read-only");
            if (write) events.add("write-open dm " + n);
            return new DmBlk(new Raf(byName("super"), write), dm.get(n));
        }
        if (!f(path).exists()) throw new IOException("no " + path);
        String node = new File(realPath(path)).getName();
        if (write && node.matches("mmcblk\\d+boot\\d")) {
            // the kernel keeps an eMMC boot area read-only while its force_ro is 1 (EPERM on the write)
            File ro = f("/sys/block/" + node + "/force_ro");
            if (!ro.isFile() || !new String(Files.readAllBytes(ro.toPath()), java.nio.charset.StandardCharsets.US_ASCII).trim().equals("0"))
                throw new IOException(path + ": Operation not permitted (" + node + " force_ro is not 0)");
        }
        if (write) events.add("write-open " + path);
        return new Raf(path, write);
    }

    /** what a bad storage does to a write: other bytes, an error, or the bytes as they are. The path is that of the partition */
    interface Storage { byte[] written(String path, long off, byte[] data) throws IOException; }

    Storage storage = (path, off, data) -> data;

    /**
     * A block device that knows what was written and not brought to the disk: closed like that, it says so in the events. It does not
     * wait for the disk itself, for a test loses no power.
     */
    private final class Raf implements Blk {
        final Blk.Raf file;
        final String path;
        boolean dirty;

        Raf(String path, boolean write) throws IOException { file = new Blk.Raf(f(path).getPath(), write, 0); this.path = path; }

        @Override public long size() throws IOException { return file.size(); }

        @Override public void readFully(long off, byte[] b, int o, int n) throws IOException { file.readFully(off, b, o, n); }

        @Override public void write(long off, byte[] b, int o, int n) throws IOException {
            dirty = true;
            journal.add("write " + path + " " + off + "+" + n + " " + Bin.hex(Bin.sha256(java.util.Arrays.copyOfRange(b, o, o + n))).substring(0, 8));
            file.write(off, storage.written(path, off, java.util.Arrays.copyOfRange(b, o, o + n)), 0, n);
        }

        @Override public void sync() { dirty = false; }

        @Override public void close() throws IOException {
            if (dirty) events.add("not brought to the disk: " + path);
            file.close();
        }
    }

    /** first-stage init: a read-only dm device for every partition of the running table with extents */
    void firstStage(Lp.Metadata t) {
        for (Lp.Partition p : t.parts) {
            if (p.extents.isEmpty()) continue;
            dm.put(p.name, p.sectors());
            dmRo.put(p.name, true);
        }
    }

    @Override public String dmCreate(String name, List<Sectors> extents, boolean readOnly) throws IOException {
        if (dm.containsKey(name) && !name.startsWith("lumen_dsu")) throw new IOException("dm name in use: " + name);
        long superSectors = f(byName("super")).length() / 512;
        for (Sectors e : extents) if (e.start() < 0 || e.end() > superSectors) throw new IOException("extent outside super");
        dm.put(name, new ArrayList<>(extents));
        dmRo.put(name, readOnly);
        events.add("dmCreate " + name + (readOnly ? " ro" : " rw"));
        return mapper(name);
    }

    @Override public void dmDelete(String name) {
        if (name.startsWith("lumen_dsu") && dm.remove(name) != null) events.add("dmDelete " + name);
    }

    /**
     * dm devices the kernel keeps on DM_DEV_REMOVE (open by someone), the holders /sys reports per dm device, and the
     * names dmctl cannot tell (it did not run, or it disagrees with sysfs): their probe and removal throw
     */
    final java.util.Set<String> dmOpen = new java.util.HashSet<>(), dmctlBroken = new java.util.HashSet<>();
    final Map<String, List<String>> holders = new HashMap<>();

    @Override public boolean dmRemove(String name) throws IOException {
        if (dmctlBroken.contains(name)) { events.add("dmRemove cannot tell " + name); throw new IOException("dmctl getpath " + name + " did not run (rc 127)"); }
        if (!dm.containsKey(name)) return true;
        if (dmOpen.contains(name) || !holders.getOrDefault(name, new ArrayList<>()).isEmpty()) { events.add("dmRemove refused " + name); return false; }
        dm.remove(name);
        events.add("dmRemove " + name);
        return true;
    }

    @Override public String dmProbe(String name) throws IOException {
        events.add("dmProbe " + name);
        if (dmctlBroken.contains(name)) throw new IOException("dmctl getpath " + name + " did not run (rc 127)");
        return dm.containsKey(name) ? "dm-" + new ArrayList<>(dm.keySet()).indexOf(name) : "";
    }

    @Override public List<String> dmHolders(String name) {
        return dm.containsKey(name) ? new ArrayList<>(holders.getOrDefault(name, new ArrayList<>())) : new ArrayList<>();
    }

    /** directories a list() cannot read (a denial): it throws, like AndroidDevice */
    final java.util.Set<String> unreadable = new java.util.HashSet<>();

    @Override public List<String> list(String dir) throws IOException {
        List<String> out = new ArrayList<>();
        if (unreadable.contains(dir.replaceAll("/+$", ""))) throw new IOException(dir + " cannot be read");
        String[] n = f(dir).list();
        if (n != null) for (String x : n) if (!unlisted.contains(dir.replaceAll("/+$", "") + "/" + x)) out.add(x);
        java.util.Collections.sort(out);
        return out;
    }

    @Override public List<String> dmStackOf(String mountPoint) {
        if ("/".equals(mountPoint)) return stack;
        return stacks.containsKey(mountPoint) ? stacks.get(mountPoint) : new ArrayList<>();
    }

    @Override public String mountPointPath(String mountPoint) { return mountPoints.get(mountPoint); }

    @Override public String runningMountOf(String device) {
        return running.get(device.substring(device.lastIndexOf('/') + 1));
    }

    @Override public String mountRo(String device, String label) throws IOException {
        String n = device.substring(device.lastIndexOf('/') + 1);
        if (running.containsKey(n) || busy.contains(n)) {   // the kernel: a mounted (or held) device is not mounted again
            throw new IOException("cannot mount " + device + " read-only: mount " + device + " -> " + label + ": Device or resource busy");
        }
        String dir = mountDirs.get(n);
        if (dir == null) throw new IOException("fake: nothing to mount for " + device);
        mounted++;
        events.add("mount " + n);
        return dir;
    }

    @Override public String mountImageRo(String file, long offset, long size, String label) throws IOException {
        byte[] b = new byte[(int) size];
        try (RandomAccessFile r = new RandomAccessFile(file, "r")) {
            r.seek(offset);
            r.readFully(b);
        }
        String dir = payloadDirs.get(Bin.hex(Bin.sha256(b)));
        if (dir == null) throw new IOException("fake: the payload at " + offset + "+" + size + " of " + file + " is not a known image");
        mounted++;
        events.add("mount-image " + label);
        return dir;
    }

    @Override public void unmountAll() { mounted = 0; }

    /**
     * Android's RandomAccessFile.length() is fstat's st_size, 0 for a block device (live Z9X 2026-11-13, beta4 read
     * tvconfig_b as "no ext4 filesystem"). A by-name node handed out as a File behaves like that here (it is /dev/null),
     * so no reader can take a partition's size or bytes from java.io.File: they come from size() and open().
     */
    @Override public File file(String path) { return path.startsWith("/dev/block/") ? new File("/dev/null") : f(path); }

    @Override public String workDir() {
        File w = f("/data/lumen_dsu");
        w.mkdirs();
        return w.getPath();
    }

    long workFree = 7L << 30;

    @Override public long workFree() { return workFree; }

    /** the free bytes of a file system that the running system has mounted */
    final Map<String, Long> free = new HashMap<>();

    @Override public long free(String mountPoint) { return free.getOrDefault(mountPoint, 0L); }

    /** what the disk holds of a mounted file system once it is held (OneHalf) */
    interface Held { void toDisk() throws IOException; }

    final Map<String, Held> held = new HashMap<>();
    /** the mounts whose writers wait */
    final java.util.Set<String> waiting = new java.util.HashSet<>();

    @Override public void hold(String mountPoint, boolean on) throws IOException {
        events.add((on ? "hold " : "let go ") + mountPoint);
        if (!on) { waiting.remove(mountPoint); return; }
        waiting.add(mountPoint);
        held.get(mountPoint).toDisk();
    }

    @Override public void forget(String device) { events.add("forget " + device); }

    @Override public Result gsiTool(String... args) {
        gsiCalls.add(String.join(" ", args));
        if (throwOnGsiWipe && args.length > 0 && "wipe".equals(args[0])) throw new IllegalStateException("gsi_tool wipe crashed");
        if (refuseGsiWipe && args.length > 0 && "wipe".equals(args[0])) return new Result(1, "gsid does not answer");
        return new Result(0, "running");
    }

    @Override public BootHal hal() {
        return new BootHal() {
            @Override public String kind() { return halKind; }

            @Override public boolean setActive(int slot) {
                events.add("hal setActive " + slot);
                int n = setActiveCalls++;
                if (failSetActive) return false;
                if (noopSetActive) return true;
                if (noWayBack && n > 0) return false;
                if (noopWayBack && n > 0) return true;
                if (badActivate && n == 0)
                    return edit(st -> { Misc.Bcab x = Misc.afterSetActive(st, slot, cur()); x.slots[slot].successful = 1; x.raw = Misc.encode(x); return x; });
                if (lieSetActive && n == 0) { edit(st -> Misc.afterSetActive(st, slot, cur())); return false; }
                return edit(st -> Misc.afterSetActive(st, slot, cur()));
            }

            @Override public boolean setUnbootable(int slot) {
                events.add("hal setUnbootable " + slot);
                if (lieUnbootable) return true;
                if (failUnbootable || (noWayBack && setActiveCalls > 0)) return false;
                if (noopWayBack && setActiveCalls > 0) return true;
                // AOSP libboot_control SetSlotAsUnbootable: tries 0 and successful 0, the priority stays (the HB HAL)
                return edit(st -> {
                    st.slots[slot].tries = 0; st.slots[slot].successful = 0;
                    if (zeroPriorityOnly) { st.slots[slot].tries = 3; st.slots[slot].priority = 0; }
                    st.raw = Misc.encode(st);
                    return st;
                });
            }
        };
    }

    int cur() { return "_b".equals(prop("ro.boot.slot_suffix")) ? 1 : 0; }

    interface Edit { Misc.Bcab apply(Misc.Bcab st); }

    boolean edit(Edit e) {
        try (RandomAccessFile r = new RandomAccessFile(f(byName("misc")), "rw")) {
            byte[] b = new byte[32];
            r.seek(Misc.BCAB_OFFSET);
            r.readFully(b);
            Misc.Bcab n = e.apply(Misc.decode(b));
            r.seek(Misc.BCAB_OFFSET);
            r.write(Misc.encode(n));
            return true;
        } catch (IOException x) {
            return false;
        }
    }

    @Override public void sync() {}

    @Override public void reboot(String reason) { events.add("reboot " + reason); }

    @Override public void log(String line) { log.add(line); }

    /** A dm-linear view over super. */
    static final class DmBlk implements Blk {
        final Blk sup;
        final List<Sectors> ex;
        final long size;

        DmBlk(Blk sup, List<Sectors> ex) {
            this.sup = sup; this.ex = ex;
            long s = 0;
            for (Sectors e : ex) s += e.bytes();
            size = s;
        }

        @Override public long size() { return size; }

        interface Op { void run(long superOff, int bufOff, int n) throws IOException; }

        void walk(long off, int n, Op op) throws IOException {
            if (off < 0 || off + n > size) throw new IOException("dm access outside the device: " + off + "+" + n + " > " + size);
            long base = 0;
            int done = 0;
            for (Sectors e : ex) {
                long len = e.bytes();
                long a = Math.max(off + done, base), b = Math.min(off + n, base + len);
                if (a < b) {
                    op.run(e.offsetBytes() + (a - base), (int) (a - off), (int) (b - a));
                    done += (int) (b - a);
                }
                base += len;
            }
        }

        @Override public void readFully(long off, byte[] b, int o, int n) throws IOException { walk(off, n, (so, bo, k) -> sup.readFully(so, b, o + bo, k)); }

        @Override public void write(long off, byte[] b, int o, int n) throws IOException { walk(off, n, (so, bo, k) -> sup.write(so, b, o + bo, k)); }

        @Override public void sync() throws IOException { sup.sync(); }

        @Override public void close() throws IOException { sup.close(); }
    }
}
