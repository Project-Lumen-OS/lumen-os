// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.io.IOException;
import java.util.List;

/**
 * Everything the installer needs from the projector. {@link AndroidDevice} is the real one (root, Lumen running
 * from DSU); the host tests use a fake one built over plain files (test/FakeDevice.java), so every step of the
 * engine runs on a computer exactly as written.
 */
public interface Device {
    /** getprop */
    String prop(String key);

    /**
     * The longest value Android keeps for a property outside ro.* (bionic PROP_VALUE_MAX 92 with the end byte):
     * setprop refuses a longer one and the property keeps its old value.
     */
    int PROP_VALUE_MAX = 91;

    /** setprop, for the progress the app shows (sys.lumen.dsu.*); a value over PROP_VALUE_MAX is refused, as on Android */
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

    /** writes a sysfs switch (/sys/block/mmcblk0boot1/force_ro), the only file write outside /data of the engine */
    void writeSys(String path, String value) throws IOException;

    /**
     * Ends one file of an update of the stock that was only begun, as libsnapshot does it: the state in /metadata/ota becomes empty, which is
     * its None, a status file of a snapshot and the table of the old partitions are deleted. No other file, whoever asks.
     */
    void endUpdateFile(String path) throws IOException;

    /** size in bytes of a block device (sysfs) or file */
    long size(String path) throws IOException;

    Blk open(String path, boolean write) throws IOException;

    /** Map a dm-linear device over these pieces of super, one after the other. Returns its path. */
    String dmCreate(String name, List<Sectors> extents, boolean readOnly) throws IOException;

    void dmDelete(String name);

    /**
     * libsnapshot DeleteDeviceIfExists for a stale COW partition of the stock table that first stage mapped: remove the
     * device-mapper device {@code name} when it exists. True when it no longer exists afterwards (removed, or never
     * there); false when the kernel kept it (open, or a layer above it), and then its space must not be used.
     * IOException when it cannot be told (dmctl did not run, or it and sysfs disagree): never read as removed.
     */
    boolean dmRemove(String name) throws IOException;

    /**
     * The read-only half of {@link #dmRemove}: the dm-N node of the device-mapper device {@code name}, "" when there is
     * none, with dmctl and sysfs agreeing (the dry run proves with it that the install could remove it).
     */
    String dmProbe(String name) throws IOException;

    /**
     * What holds the device-mapper device {@code name} as a lower layer (/sys/block/dm-N/holders); empty when unmapped.
     * IOException when its holders cannot be read (never read as none).
     */
    List<String> dmHolders(String name) throws IOException;

    /**
     * The names in a directory of the running system (e.g. /metadata/ota/snapshots); empty when it is missing,
     * IOException when it is there and cannot be read (never read as empty).
     */
    List<String> list(String dir) throws IOException;

    /** The device-mapper names stacked under the block device mounted at mountPoint (top first). */
    List<String> dmStackOf(String mountPoint) throws IOException;

    /**
     * Where the running system has this very block device mounted (the same device node after resolving links, e.g.
     * /dev/block/mapper/vendor_a = /dev/block/dm-N mounted at /vendor while Lumen runs from DSU), or null. A second
     * mount of a mounted device fails with "Device or resource busy".
     */
    String runningMountOf(String device) throws IOException;

    /** Where a mount point of the running system is read (the mount point itself; the fake's folder in the host tests). */
    String mountPointPath(String mountPoint);

    /** Mount a block device read-only (erofs or ext4) at a fresh private directory; returns that directory. */
    String mountRo(String device, String label) throws IOException;

    /** Mount the file system image inside a file (an APEX payload) read-only; returns the directory. */
    String mountImageRo(String file, long offset, long size, String label) throws IOException;

    void unmountAll();

    /** A file of the running system as a java.io.File (the Google services zip the app downloaded; big, streamed). */
    java.io.File file(String path);

    /** A private work directory on the DSU's own /data (lost with the wipe; nothing there must survive). */
    String workDir();

    /** The bytes that are free on the file system of {@link #workDir}, which is the /data of the trial. */
    long workFree();

    /** The bytes that are free on the file system mounted there. */
    long free(String mountPoint);

    /**
     * on: every byte of the file system mounted there goes to the disk, its journal too, and no write gets through until it is let go
     * (fsfreeze). Only then the partition itself says where a file lies.
     */
    void hold(String mountPoint, boolean on) throws IOException;

    /** Whatever the kernel remembers of a block device is read from the disk again. */
    void forget(String device) throws IOException;

    /** gsi_tool &lt;args&gt;: rc and output */
    Result gsiTool(String... args);

    BootHal hal();

    void sync();

    /** setprop sys.powerctl &lt;reason&gt; */
    void reboot(String reason);

    void log(String line);

    final class Result {
        public final int rc;
        public final String out;

        public Result(int rc, String out) { this.rc = rc; this.out = out == null ? "" : out; }
    }

    /** The vendor boot HAL: AIDL android.hardware.boot.IBootControl/default or HIDL boot@1.x through bootctl. */
    interface BootHal {
        /** "aidl", "bootctl" or "none" */
        String kind();

        boolean setActive(int slot);

        boolean setUnbootable(int slot);
    }
}
