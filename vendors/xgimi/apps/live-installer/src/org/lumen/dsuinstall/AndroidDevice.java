// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * The real projector: Lumen OS running as the DSU, this code running as root (init service lumen_dsu_install,
 * app_process with the APK on its class path; see image/lumen_dsu_install.sh). Pure Java plus the tools of the
 * image: getprop/setprop, dmctl, mount/umount, losetup (toybox), gsi_tool, service (AIDL boot HAL) or bootctl
 * (HIDL boot@1.x, the HB). No android.* class: the same file compiles on a computer.
 */
public final class AndroidDevice implements Device {
    static final String HAL = "android.hardware.boot.IBootControl/default";
    final String work;
    final List<String> mounts = new ArrayList<>(), loops = new ArrayList<>(), dms = new ArrayList<>();
    final File logFile;
    final DmCtl dmctl = new DmCtl(AndroidDevice::exec, new File("/sys/block"), AndroidDevice::sleep);

    public AndroidDevice(String workDir) {
        work = workDir;
        File w = new File(workDir);
        if (!w.isDirectory()) w.mkdirs();
        w.setReadable(true, false);
        w.setExecutable(true, false);
        logFile = new File(w, "log.txt");
    }

    static Result exec(long seconds, String... cmd) {
        try {
            Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
            p.getOutputStream().close();
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            Thread t = new Thread(() -> {
                try (InputStream in = p.getInputStream()) {
                    byte[] b = new byte[8192];
                    for (int k; (k = in.read(b)) > 0; ) synchronized (o) { if (o.size() < (1 << 20)) o.write(b, 0, k); }
                } catch (IOException e) {
                    // the program ended: what it said until then counts
                }
            });
            t.start();
            if (!p.waitFor(seconds, TimeUnit.SECONDS)) {
                p.destroy();
                t.join(1000);
                return new Result(124, "timeout: " + String.join(" ", cmd));
            }
            t.join(2000);
            synchronized (o) { return new Result(p.exitValue(), new String(o.toByteArray(), StandardCharsets.UTF_8)); }
        } catch (IOException | InterruptedException e) {
            return new Result(127, e.getMessage());
        }
    }

    @Override public String prop(String key) { return exec(5, "/system/bin/getprop", key).out.trim(); }

    /** a refused value (too long, denied) is logged to app_process.log; the caller reads back what it relies on */
    @Override public void setProp(String key, String value) {
        Result r = exec(5, "/system/bin/setprop", key, value);
        if (r.rc != 0) System.err.println("setprop " + key + " refused (" + r.rc + "): " + r.out.trim());
    }

    @Override public String byName(String name) { return "/dev/block/by-name/" + name; }

    @Override public String mapper(String name) { return "/dev/block/mapper/" + name; }

    @Override public boolean exists(String path) { return new File(path).exists(); }

    @Override public byte[] readFile(String path) throws IOException { return Files.readAllBytes(new File(path).toPath()); }

    @Override public String realPath(String path) throws IOException { return new File(path).getCanonicalPath(); }

    @Override public void writeSys(String path, String value) throws IOException {
        if (!path.startsWith("/sys/")) throw new IOException(path + " is no sysfs file");
        try (FileOutputStream o = new FileOutputStream(path)) {
            o.write(value.getBytes(StandardCharsets.US_ASCII));
        }
    }

    @Override public void endUpdateFile(String path) throws IOException {
        if (!Snapshots.endable(path)) throw new IOException(path + " is no file of an update");
        if (!path.equals(Snapshots.STATE)) { Files.deleteIfExists(new File(path).toPath()); return; }
        try (FileOutputStream o = new FileOutputStream(path)) {
            o.getFD().sync();
        }
    }

    @Override public long size(String path) throws IOException {
        File f = new File(path).getCanonicalFile();
        File sys = new File("/sys/class/block/" + f.getName() + "/size");
        if (f.getPath().startsWith("/dev/block/") && sys.isFile()) {
            String s = new String(Files.readAllBytes(sys.toPath()), StandardCharsets.US_ASCII).trim();
            return Long.parseLong(s) * 512L;
        }
        return f.length();
    }

    @Override public Blk open(String path, boolean write) throws IOException { return new Blk.Raf(path, write, size(path)); }

    @Override public String dmCreate(String name, List<Sectors> extents, boolean readOnly) throws IOException {
        exec(10, "/system/bin/dmctl", "delete", name);
        List<String> c = new ArrayList<>();
        Collections.addAll(c, "/system/bin/dmctl", "create", name);
        if (readOnly) c.add("-ro");
        long at = 0;
        String sup = byName("super");
        for (Sectors e : extents) {
            Collections.addAll(c, "linear", Long.toString(at), Long.toString(e.count()), sup, Long.toString(e.start()));
            at += e.count();
        }
        Result r = exec(20, c.toArray(new String[0]));
        if (r.rc != 0) throw new IOException("dmctl create " + name + ": " + r.out.trim());
        dms.add(name);
        String path = mapper(name);
        for (int i = 0; i < 50 && !exists(path); i++) sleep(100);
        if (!exists(path)) {
            Result g = exec(10, "/system/bin/dmctl", "getpath", name);
            String p = g.out.trim();
            if (g.rc == 0 && p.startsWith("/dev/block/") && exists(p)) return p;
            throw new IOException("no device node for " + name);
        }
        return path;
    }

    @Override public void dmDelete(String name) {
        exec(10, "/system/bin/dmctl", "delete", name);
        dms.remove(name);
    }

    @Override public boolean dmRemove(String name) throws IOException { return dmctl.remove(name, this::log); }

    @Override public String dmProbe(String name) throws IOException { return dmctl.probe(name); }

    @Override public List<String> dmHolders(String name) throws IOException { return dmctl.holders(name); }

    @Override public List<String> list(String dir) throws IOException {
        File f = new File(dir);
        List<String> out = new ArrayList<>();
        if (!f.exists()) return out;
        String[] n = f.list();
        if (n == null) throw new IOException(dir + " cannot be read");
        Collections.addAll(out, n);
        Collections.sort(out);
        return out;
    }

    @Override public List<String> dmStackOf(String mountPoint) throws IOException {
        String dev = null;
        for (String line : new String(Files.readAllBytes(new File("/proc/mounts").toPath()), StandardCharsets.UTF_8).split("\n")) {
            String[] f = line.split(" ");
            if (f.length > 2 && f[1].equals(mountPoint)) dev = f[0];
        }
        List<String> out = new ArrayList<>();
        if (dev == null) return out;
        String n = new File(dev).getCanonicalFile().getName();
        for (int depth = 0; depth < 8 && n.startsWith("dm-"); depth++) {
            File nm = new File("/sys/block/" + n + "/dm/name");
            if (!nm.isFile()) break;
            out.add(new String(Files.readAllBytes(nm.toPath()), StandardCharsets.US_ASCII).trim());
            String[] sl = new File("/sys/block/" + n + "/slaves").list();
            String next = null;
            if (sl != null) for (String s : sl) if (s.startsWith("dm-")) next = s;
            if (next == null) break;
            n = next;
        }
        return out;
    }

    @Override public String runningMountOf(String device) throws IOException {
        // by major:minor and through device-mapper layers (live HB: /vendor = dm-verity over the stock vendor_a)
        return new Mounts(new File("/")).mountOf(device, work);
    }

    @Override public String mountPointPath(String mountPoint) { return mountPoint; }

    @Override public String mountRo(String device, String label) throws IOException {
        File dir = new File(work, "mnt/" + label);
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("cannot create " + dir);
        Result r = exec(20, "/system/bin/mount", "-t", "erofs", "-o", "ro", device, dir.getPath());
        if (r.rc != 0) r = exec(20, "/system/bin/mount", "-t", "ext4", "-o", "ro,noload", device, dir.getPath());
        if (r.rc != 0) throw new IOException("cannot mount " + device + " read-only: " + r.out.trim());
        mounts.add(dir.getPath());
        return dir.getPath();
    }

    @Override public String mountImageRo(String file, long offset, long size, String label) throws IOException {
        Result r = exec(20, "/system/bin/losetup", "-f", "-s", "-r", "-o", Long.toString(offset), "-S", Long.toString(size), file);
        String loop = r.out.trim();
        if (r.rc != 0 || !loop.startsWith("/dev/")) throw new IOException("losetup " + file + ": " + loop);
        loops.add(loop);
        return mountRo(loop, label);
    }

    @Override public void unmountAll() {
        for (int i = mounts.size() - 1; i >= 0; i--) exec(20, "/system/bin/umount", mounts.get(i));
        mounts.clear();
        for (String l : loops) exec(10, "/system/bin/losetup", "-d", l);
        loops.clear();
        for (String n : new ArrayList<>(dms)) if (n.startsWith("lumen_dsu_ro_")) dmDelete(n);
    }

    @Override public String workDir() { return work; }

    @Override public long workFree() { return new File(work).getUsableSpace(); }

    @Override public long free(String mountPoint) { return new File(mountPoint).getUsableSpace(); }

    @Override public void hold(String mountPoint, boolean on) throws IOException { must("/system/bin/toybox", "fsfreeze", on ? "-f" : "-u", mountPoint); }

    @Override public void forget(String device) throws IOException { must("/system/bin/blockdev", "--flushbufs", device); }

    private static void must(String... cmd) throws IOException {
        Result r = exec(60, cmd);
        if (r.rc != 0) throw new IOException(String.join(" ", cmd) + " (" + r.rc + "): " + r.out.trim());
    }

    @Override public File file(String path) { return new File(path); }

    @Override public Result gsiTool(String... args) {
        String[] c = new String[args.length + 1];
        c[0] = "/system/bin/gsi_tool";
        System.arraycopy(args, 0, c, 1, args.length);
        return exec(60, c);
    }

    @Override public BootHal hal() {
        return new BootHal() {
            @Override public String kind() {
                Result r = exec(5, "/system/bin/service", "check", HAL);
                if (r.rc == 0 && r.out.contains(": found")) return "aidl";
                return new File("/system/bin/bootctl").canExecute() ? "bootctl" : "none";
            }

            @Override public boolean setActive(int slot) { return call(9, "set-active-boot-slot", slot); }

            @Override public boolean setUnbootable(int slot) { return call(10, "set-slot-as-unbootable", slot); }

            boolean call(int code, String verb, int slot) {
                if ("aidl".equals(kind())) {
                    Result r = exec(5, "/system/bin/service", "call", HAL, Integer.toString(code), "i32", Integer.toString(slot));
                    log("service call " + code + " i32 " + slot + ": " + r.rc + " " + r.out.trim());
                    return r.rc == 0 && aidlVoidOk(r.out);
                }
                Result r = exec(10, "/system/bin/bootctl", verb, Integer.toString(slot));
                log("bootctl " + verb + " " + slot + ": " + r.rc + " " + r.out.trim());
                return r.rc == 0;
            }
        };
    }

    /** `service call` reply of a void AIDL method without exception: one line Result: Parcel(00000000 '....'). */
    static boolean aidlVoidOk(String out) {
        String o = out.trim();
        if (o.contains("\n") || !o.startsWith("Result: Parcel(") || !o.endsWith("')")) return false;
        String[] w = o.substring("Result: Parcel(".length()).trim().split("\\s+");
        return w.length >= 1 && "00000000".equals(w[0]) && (w.length == 2 || "00000000".equals(w[1]) || w[1].startsWith("'"));
    }

    @Override public void sync() { exec(60, "/system/bin/sync"); }

    @Override public void reboot(String reason) { setProp("sys.powerctl", reason); }

    @Override public synchronized void log(String line) {
        try (FileOutputStream o = new FileOutputStream(logFile, true)) {
            o.write((line + "\n").getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            // the log is for the reader only: the installation goes on without it
        }
        logFile.setReadable(true, false);
    }

    static void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException e) {
            // nobody interrupts the installation: it has to come to its end
        }
    }
}
