// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Which mount point of the running system is backed by a block device, directly or through device-mapper layers.
 * Live HB (beta3 trial, G0130 6.16.24): the stock vendor_a is the running /vendor through a dm-verity device (the
 * stock vbmeta verifies), so the canonical path of /dev/block/mapper/vendor_a never appears in /proc/mounts while
 * the kernel refuses a second mount of it as busy. Devices are compared by major:minor (sysfs
 * /sys/class/block/NAME/dev), the stack by the slaves of each layer. root is "/" on the projector and a fake tree
 * (proc/mounts, sys/class/block, dev/block with links) in the host tests.
 */
final class Mounts {
    final File root;

    Mounts(File root) { this.root = root; }

    File at(String abs) { return new File(root, abs.startsWith("/") ? abs.substring(1) : abs); }

    /** The kernel name of a device node after links (dm-3, mmcblk0p20), or null. */
    String kname(String devPath) {
        try {
            File c = at(devPath).getCanonicalFile();
            return c.exists() ? c.getName() : null;
        } catch (IOException e) {
            return null;
        }
    }

    /** major:minor of a kernel block device name, or null. */
    String majMin(String kname) {
        File f = new File(at("/sys/class/block/" + kname), "dev");
        try {
            String s = new String(Files.readAllBytes(f.toPath()), StandardCharsets.US_ASCII).trim();
            return s.matches("[0-9]+:[0-9]+") ? s : null;
        } catch (IOException e) {
            return null;
        }
    }

    /** major:minor of the device and of every device under it (the slaves of each layer, at most 8 deep). */
    Set<String> stack(String kname) {
        Set<String> out = new LinkedHashSet<>();
        add(kname, 0, out);
        return out;
    }

    private void add(String kname, int depth, Set<String> out) {
        if (depth > 8) return;
        String mm = majMin(kname);
        if (mm == null || !out.add(mm)) return;
        String[] sl = new File(at("/sys/class/block/" + kname), "slaves").list();
        if (sl != null) for (String s : sl) add(s, depth + 1, out);
    }

    /**
     * The mount point (the shortest, outside skipPrefix) whose source device is this device or stacks it, or null.
     */
    String mountOf(String device, String skipPrefix) throws IOException {
        String kn = kname(device);
        String want = kn == null ? null : majMin(kn);
        if (want == null) return null;
        String best = null;
        for (String line : new String(Files.readAllBytes(at("/proc/mounts").toPath()), StandardCharsets.UTF_8).split("\n")) {
            String[] f = line.split(" ");
            if (f.length < 3 || !f[0].startsWith("/dev/")) continue;
            if (skipPrefix != null && f[1].startsWith(skipPrefix)) continue;
            String k = kname(f[0]);
            if (k == null || !stack(k).contains(want)) continue;
            if (best == null || f[1].length() < best.length()) best = f[1];
        }
        return best;
    }
}
