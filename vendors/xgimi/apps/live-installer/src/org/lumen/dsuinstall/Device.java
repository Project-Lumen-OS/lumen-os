// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.io.IOException;
import java.util.List;

import org.lumen.areas.Board;

/**
 * Everything the installer needs from the projector beside what {@link Board} has. {@link AndroidDevice} is the real one (root, Lumen running
 * from DSU); the host tests use a fake one built over plain files (test/FakeDevice.java), so every step of the
 * engine runs on a computer exactly as written.
 */
public interface Device extends Board {
    /** writes a sysfs switch (/sys/block/mmcblk0boot1/force_ro), the only file write outside /data of the engine */
    void writeSys(String path, String value) throws IOException;

    /**
     * Ends one file of an update of the stock that was only begun, as libsnapshot does it: the state in /metadata/ota becomes empty, which is
     * its None, a status file of a snapshot and the table of the old partitions are deleted. No other file, whoever asks.
     */
    void endUpdateFile(String path) throws IOException;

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

    /** Mount the file system image inside a file (an APEX payload) read-only; returns the directory. */
    String mountImageRo(String file, long offset, long size, String label) throws IOException;

    /** The bytes that are free on the file system of {@link #workDir}, which is the /data of the trial. */
    long workFree();

    /**
     * on: every byte of the file system mounted there goes to the disk, its journal too, and no write gets through until it is let go
     * (fsfreeze). Only then the partition itself says where a file lies.
     */
    void hold(String mountPoint, boolean on) throws IOException;

    /** gsi_tool &lt;args&gt;: rc and output */
    Result gsiTool(String... args);

    BootHal hal();

    /** setprop sys.powerctl &lt;reason&gt; */
    void reboot(String reason);

    /** The vendor boot HAL: AIDL android.hardware.boot.IBootControl/default or HIDL boot@1.x through bootctl. */
    interface BootHal {
        /** "aidl", "bootctl" or "none" */
        String kind();

        boolean setActive(int slot);

        boolean setUnbootable(int slot);
    }
}
