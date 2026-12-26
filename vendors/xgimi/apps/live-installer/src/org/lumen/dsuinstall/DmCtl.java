// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

/**
 * A device-mapper device of the running system by name, looked up and removed with dmctl and judged by sysfs
 * (/sys/block/dm-N/dm/name), never by dmctl's exit code alone: dmctl answers "no such device" and "could not ask"
 * (binary missing, timeout, a denial) both with a non-zero code. {@link #remove} is libsnapshot's
 * DeleteDeviceIfExists with a short retry, for a device a probe holds open for a moment.
 */
final class DmCtl {
    interface Exec { Device.Result run(long seconds, String... cmd); }

    interface Pause { void ms(long ms); }

    static final String DMCTL = "/system/bin/dmctl";
    /** exit codes of AndroidDevice.exec: the command timed out, or could not be started */
    static final int RC_TIMEOUT = 124, RC_NOT_RUN = 127;
    /** removal attempts and the pause between them (libsnapshot's DeleteDeviceIfExists waits up to 2 s) */
    static final int TRIES = 5;
    static final long PAUSE_MS = 400;

    private final Exec exec;
    private final File sysBlock;
    private final Pause pause;

    DmCtl(Exec exec, File sysBlock, Pause pause) {
        this.exec = exec;
        this.sysBlock = sysBlock;
        this.pause = pause;
    }

    /** dm-N of the device called name in sysfs, null when there is none; IOException when sysfs cannot be read */
    String node(String name) throws IOException {
        String[] all = sysBlock.list();
        if (all == null) throw new IOException(sysBlock + " cannot be read");
        for (String n : all) if (n.startsWith("dm-") && name.equals(dmName(n))) return n;
        return null;
    }

    private String dmName(String node) throws IOException {
        File f = new File(sysBlock, node + "/dm/name");
        if (!new File(sysBlock, node).exists()) return null;
        try {
            return new String(Files.readAllBytes(f.toPath()), StandardCharsets.US_ASCII).trim();
        } catch (IOException e) {
            if (!new File(sysBlock, node).exists()) return null;   // removed while read
            throw new IOException(f + " cannot be read: " + e.getMessage());
        }
    }

    /** the devices stacked on the device called name (sysfs dm-N/holders), empty when there is none; IOException when sysfs cannot be read */
    List<String> holders(String name) throws IOException {
        List<String> out = new ArrayList<>();
        String node = node(name);
        if (node == null) return out;
        File hd = new File(sysBlock, node + "/holders");
        String[] h = hd.list();
        if (h == null) throw new IOException(hd + " cannot be read");
        Collections.addAll(out, h);
        Collections.sort(out);
        return out;
    }

    /**
     * dm-N of the device called name ("" when there is none), with `dmctl getpath` agreeing with sysfs: the read-only
     * proof that dmctl runs and names the same device. IOException when dmctl did not run, or the two disagree.
     */
    String probe(String name) throws IOException {
        String node = node(name);
        Device.Result r = exec.run(10, DMCTL, "getpath", name);
        String out = r.out.trim();
        if (r.rc == RC_TIMEOUT || r.rc == RC_NOT_RUN) throw new IOException("dmctl getpath " + name + " did not run (rc " + r.rc + "): " + out);
        if (node == null) {
            if (r.rc == 0) throw new IOException("dmctl getpath " + name + " says " + out + " but sysfs has no such device");
            return "";
        }
        if (r.rc != 0 || !out.equals("/dev/block/" + node))
            throw new IOException("dmctl getpath " + name + " says '" + out + "' (rc " + r.rc + ") but sysfs has /dev/block/" + node);
        return node;
    }

    /**
     * Remove the device called name: true when none is left (removed now, or never there), false when the kernel
     * still keeps it after {@link #TRIES} attempts (open, or a layer above it). The dm-N of the first lookup must be
     * gone from sysfs or carry another name, and no other device may carry the name.
     */
    boolean remove(String name, Consumer<String> log) throws IOException {
        String node = probe(name);
        if (node.isEmpty()) return true;
        for (int i = 1; i <= TRIES; i++) {
            Device.Result r = exec.run(10, DMCTL, "delete", name);
            log.accept("dmctl delete " + name + " (" + node + "), try " + i + ": rc " + r.rc + (r.out.trim().isEmpty() ? "" : " " + r.out.trim()));
            if (!name.equals(dmName(node)) && node(name) == null) return true;
            if (i < TRIES) pause.ms(PAUSE_MS);
        }
        return false;
    }
}
