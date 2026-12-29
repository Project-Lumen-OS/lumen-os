// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.areas;

import java.io.File;
import java.io.IOException;
import java.util.List;

/**
 * What the root side of an installation or an update needs of the projector. {@link RootBoard} is the real one, the host tests have made-up ones over plain
 * files, so every step runs on a computer exactly as written.
 */
public interface Board {
    /** getprop */
    String prop(String key);

    /**
     * The longest value Android keeps for a property outside ro.* (bionic PROP_VALUE_MAX 92 with the end byte):
     * setprop refuses a longer one and the property keeps its old value.
     */
    int PROP_VALUE_MAX = 91;

    /** setprop, for the progress the app shows; a value over PROP_VALUE_MAX is refused, as on Android */
    void setProp(String key, String value);

    /** /dev/block/by-name/&lt;name&gt; (a path; may not exist) */
    String byName(String name);

    /** /dev/block/mapper/&lt;name&gt; */
    String mapper(String name);

    boolean exists(String path);

    /** a whole (small) file of the running system, e.g. /system/etc/lumen/blobs_allow.txt */
    byte[] readFile(String path) throws IOException;

    /** the path with every link resolved (/dev/block/by-name/rom_emmc_boot_b -> /dev/block/mmcblk0boot1) */
    String realPath(String path) throws IOException;

    /** size in bytes of a block device (sysfs) or file */
    long size(String path) throws IOException;

    Blk open(String path, boolean write) throws IOException;

    /** Map a dm-linear device over these pieces of super, one after the other. Returns its path. */
    String dmCreate(String name, List<Sectors> extents, boolean readOnly) throws IOException;

    void dmDelete(String name);

    /** Mount a block device read-only (erofs or ext4) at a fresh private directory; returns that directory. */
    String mountRo(String device, String label) throws IOException;

    void unmountAll();

    /** A file of the running system as a java.io.File (big, streamed). */
    File file(String path);

    /** A private work directory on the running /data. */
    String workDir();

    /** The bytes that are free on the file system mounted there. */
    long free(String mountPoint);

    /** Whatever the kernel remembers of a block device is read from the disk again. */
    void forget(String device) throws IOException;

    void sync();

    void log(String line);

    /** What a program of Android has answered. */
    final class Result {
        public final int rc;
        public final String out;

        public Result(int rc, String out) { this.rc = rc; this.out = out == null ? "" : out; }
    }
}
