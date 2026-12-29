// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.areas;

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
 * The real projector for code that runs as root under app_process. Pure Java plus the tools of the image: getprop/setprop, dmctl, mount/umount, blockdev.
 * No android.* class: the same file compiles on a computer.
 */
public class RootBoard implements Board {
    protected final String work;
    protected final List<String> mounts = new ArrayList<>(), dms = new ArrayList<>();
    private final File logFile;

    public RootBoard(String workDir) {
        work = workDir;
        File w = new File(workDir);
        if (!w.isDirectory()) w.mkdirs();
        w.setReadable(true, false);
        w.setExecutable(true, false);
        logFile = new File(w, "log.txt");
    }

    public static Result exec(long seconds, String... cmd) {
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

    @Override public String dmCreate(String name, List<Sectors> extents, boolean readOnly) throws IOException { return dmLinear(name, "super", extents, readOnly); }

    /** the same over the pieces of any partition */
    protected String dmLinear(String name, String partition, List<Sectors> extents, boolean readOnly) throws IOException {
        exec(10, "/system/bin/dmctl", "delete", name);
        List<String> c = new ArrayList<>();
        Collections.addAll(c, "/system/bin/dmctl", "create", name);
        if (readOnly) c.add("-ro");
        long at = 0;
        String from = byName(partition);
        for (Sectors e : extents) {
            Collections.addAll(c, "linear", Long.toString(at), Long.toString(e.count()), from, Long.toString(e.start()));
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

    @Override public String mountRo(String device, String label) throws IOException {
        File dir = new File(work, "mnt/" + label);
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("cannot create " + dir);
        Result r = exec(20, "/system/bin/mount", "-t", "erofs", "-o", "ro", device, dir.getPath());
        if (r.rc != 0) r = exec(20, "/system/bin/mount", "-t", "ext4", "-o", "ro,noload", device, dir.getPath());
        if (r.rc != 0) throw new IOException("cannot mount " + device + " read-only: " + r.out.trim());
        mounts.add(dir.getPath());
        return dir.getPath();
    }

    @Override public void unmountAll() {
        for (int i = mounts.size() - 1; i >= 0; i--) exec(20, "/system/bin/umount", mounts.get(i));
        mounts.clear();
    }

    @Override public String workDir() { return work; }

    @Override public long free(String mountPoint) { return new File(mountPoint).getUsableSpace(); }

    @Override public void forget(String device) throws IOException { must("/system/bin/blockdev", "--flushbufs", device); }

    protected static void must(String... cmd) throws IOException {
        Result r = exec(60, cmd);
        if (r.rc != 0) throw new IOException(String.join(" ", cmd) + " (" + r.rc + "): " + r.out.trim());
    }

    @Override public File file(String path) { return new File(path); }

    @Override public void sync() { exec(60, "/system/bin/sync"); }

    @Override public synchronized void log(String line) {
        try (FileOutputStream o = new FileOutputStream(logFile, true)) {
            o.write((line + "\n").getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            // the log is for the reader only: the installation goes on without it
        }
        logFile.setReadable(true, false);
    }

    protected static void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException e) {
            // nobody interrupts it: it has to come to its end
        }
    }
}
