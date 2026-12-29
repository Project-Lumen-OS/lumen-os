// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.lumen.areas.RootBoard;

/**
 * The real projector: Lumen OS running as the DSU, this code running as root (init service lumen_dsu_install,
 * app_process with the APK on its class path; see image/lumen_dsu_install.sh). Pure Java plus the tools of the
 * image: getprop/setprop, dmctl, mount/umount, losetup (toybox), gsi_tool, service (AIDL boot HAL) or bootctl
 * (HIDL boot@1.x, the HB). No android.* class: the same file compiles on a computer.
 */
public final class AndroidDevice extends RootBoard implements Device {
    static final String HAL = "android.hardware.boot.IBootControl/default";
    final List<String> loops = new ArrayList<>();
    final DmCtl dmctl = new DmCtl(AndroidDevice::exec, new File("/sys/block"), AndroidDevice::sleep);

    public AndroidDevice(String workDir) { super(workDir); }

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

    @Override public String mountImageRo(String file, long offset, long size, String label) throws IOException {
        Result r = exec(20, "/system/bin/losetup", "-f", "-s", "-r", "-o", Long.toString(offset), "-S", Long.toString(size), file);
        String loop = r.out.trim();
        if (r.rc != 0 || !loop.startsWith("/dev/")) throw new IOException("losetup " + file + ": " + loop);
        loops.add(loop);
        return mountRo(loop, label);
    }

    @Override public void unmountAll() {
        super.unmountAll();
        for (String l : loops) exec(10, "/system/bin/losetup", "-d", l);
        loops.clear();
        for (String n : new ArrayList<>(dms)) if (n.startsWith("lumen_dsu_ro_")) dmDelete(n);
    }

    @Override public long workFree() { return new File(work).getUsableSpace(); }

    @Override public void hold(String mountPoint, boolean on) throws IOException { must("/system/bin/toybox", "fsfreeze", on ? "-f" : "-u", mountPoint); }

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

    @Override public void reboot(String reason) { setProp("sys.powerctl", reason); }

}
