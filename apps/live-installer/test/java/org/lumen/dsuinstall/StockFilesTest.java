// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.lumen.dsuinstall.Installs.checkOk;
import static org.lumen.dsuinstall.Installs.dir;
import static org.lumen.dsuinstall.Installs.failing;
import static org.lumen.dsuinstall.Installs.hb;
import static org.lumen.dsuinstall.Installs.plan;
import static org.lumen.dsuinstall.Installs.refused;
import static org.lumen.dsuinstall.Installs.run;
import static org.lumen.dsuinstall.Installs.x50;
import static org.lumen.dsuinstall.Installs.z9x;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

/** Where the files of the stock are read while the trial runs on parts of the same stock, and that they are never those of the trial. */
@ExtendWith(FreshFolder.class)
final class StockFilesTest {
    /** a busy vendor_a that is not the running /vendor still refuses with the kernel's error */
    @Test
    void aBusyVendorThatIsNotTheRunningOneIsAnError() throws Exception {
        Scenario s = x50();
        String dir = s.d.running.remove("vendor_a");
        s.d.mountDirs.remove("vendor_a");
        s.d.running.put("vendor_a_other", dir);
        refused(s, "blobs", "nothing to mount");
    }

    /** the stock vendor_a is the running /vendor: read there, never mounted again */
    @Test
    void theRunningVendorIsReadWhereItIs() throws Exception {
        Scenario s = hb();
        checkOk(s);
        assertWithMessage("vendor_a mounted again: " + s.d.events).that(s.d.events.stream().noneMatch(e -> e.equals("mount vendor_a"))).isTrue();
        assertWithMessage("no log line: " + s.d.log).that(s.d.log.stream().anyMatch(l -> l.contains("vendor_a is the running"))).isTrue();
        assertWithMessage("blobs not ok").that(plan(s).checks.stream().anyMatch(c -> c.id.equals("blobs") && c.level == Engine.OK)).isTrue();
    }

    /** vendor_a held under a dm-verity layer at /vendor and the mount refused as busy: read from /vendor */
    @Test
    void theRunningVendorUnderVerityIsReadWhereItIs() throws Exception {
        Scenario s = hb();
        String dir = s.d.running.remove("vendor_a");
        s.d.busy.add("vendor_a");
        s.d.stacks.put("/vendor", Arrays.asList("vendor-verity", "vendor_a"));
        s.d.mountPoints.put("/vendor", dir);
        checkOk(s);
        assertWithMessage("vendor_a mounted: " + s.d.events).that(s.d.events.stream().noneMatch(e -> e.equals("mount vendor_a"))).isTrue();
        assertWithMessage("no log line: " + s.d.log).that(s.d.log.stream().anyMatch(l -> l.contains("busy and stacked under the running /vendor"))).isTrue();
        String id = checkOk(s);
        assertWithMessage("dry run rc").that(run(s, "dry", id)).isEqualTo(0);
        assertWithMessage("dry state").that(s.d.prop("sys.lumen.dsu.state")).isEqualTo("dry_done");
    }

    /** busy, but /vendor is another partition: the error of the kernel stands */
    @Test
    void aVendorUnderAnotherPartitionIsAnError() throws Exception {
        Scenario s = hb();
        String dir = s.d.running.remove("vendor_a");
        s.d.busy.add("vendor_a");
        s.d.stacks.put("/vendor", Arrays.asList("vendor-verity", "vendor_b"));
        s.d.mountPoints.put("/vendor", dir);
        refused(s, "blobs", "Device or resource busy");
    }

    /** the VNDK blob comes from the stock flattened APEX, never the running GSI's */
    @Test
    void theLibraryComesFromTheStockAndNotFromTheTrial() throws Exception {
        Scenario s = hb();
        Engine.Plan p = plan(s);
        assertWithMessage("plan").that(failing(p)).isNull();
        int i = p.blobs.rels.indexOf("lib/hb_vndk33/libstagefright_foundation.so");
        assertWithMessage("no VNDK blob").that(i >= 0).isTrue();
        assertWithMessage("the GSI copy was collected").that(Arrays.equals(p.blobs.data.get(i), s.gsiFoundation)).isFalse();
        assertWithMessage("source " + p.blobs.sources.get(i)).that(p.blobs.sources.get(i).startsWith("/apex/com.android.vndk.v33/")).isTrue();
        assertWithMessage("no flattened log: " + s.d.log).that(s.d.log.stream().anyMatch(l -> l.contains("the flattened") && l.contains("com.android.vndk.current"))).isTrue();
    }

    /** no stock VNDK APEX and the stock /system/system_ext link leads into the running GSI: never read there */
    @Test
    void aLinkNeverLeadsIntoTheTrial() throws Exception {
        Scenario s = hb();
        s.deleteStockVndk();
        String why = failing(plan(s));
        // not found (since the live Z9X 2026-11-11 the line names why: no stock APEX of that name), never a GSI copy
        // read and refused by its sha256
        assertWithMessage("why: " + why).that(why != null && why.contains("libstagefright_foundation") && why.contains("no stock APEX named com.android.vndk.v33")
                && !why.contains("has sha256")).isTrue();
    }

    /** an absolute link in the stock image is a stock path again (/system/system_ext is the stock system_ext_a) */
    @Test
    void anAbsoluteLinkIsAPathOfTheStock() throws Exception {
        Scenario s = hb();
        s.deleteStockVndk();
        File link = new File(s.root, "stock/system/system/system_ext");
        Files.delete(link.toPath());
        Files.createSymbolicLink(link.toPath(), new File("/system_ext").toPath());
        File flat = new File(s.root, "stock/system_ext/apex/com.android.vndk.current");   // stock system_ext_a
        new File(flat, "lib").mkdirs();
        Files.write(new File(flat, "apex_manifest.pb").toPath(), Scenario.manifestPb("com.android.vndk.v33"));
        Files.write(new File(flat, "lib/libstagefright_foundation.so").toPath(),
                s.files.get("lib/hb_vndk33/libstagefright_foundation.so"));
        assertWithMessage("plan from the stock system_ext_a through the link").that(failing(plan(s))).isNull();
    }

    /** the running system holding a stock system partition is not read there (only /vendor, /odm are) */
    @Test
    void theSystemOfTheTrialIsNeverReadForTheStock() throws Exception {
        Scenario s = hb();
        s.d.running.put("system_a", new File(s.root, "running").getPath());
        String why = failing(plan(s));
        assertWithMessage("why: " + why).that(why != null && why.contains("busy")).isTrue();
    }

    /** a mount error other than busy is never answered with the running /vendor */
    @Test
    void onlyABusyVendorIsReadWhereItRuns() throws Exception {
        Scenario s = hb();
        String dir = s.d.running.remove("vendor_a");
        s.d.mountDirs.remove("vendor_a");
        s.d.stacks.put("/vendor", Arrays.asList("vendor-verity", "vendor_a"));
        s.d.mountPoints.put("/vendor", dir);
        refused(s, "blobs", "nothing to mount");
    }

    /** a made-up /sys, /dev and /proc with these devices, each over the one after it when {@code over} */
    private static Mounts mounts(boolean over, int... dms) throws Exception {
        File r = dir();
        new File(r, "dev/block/mapper").mkdirs();
        new File(r, "proc").mkdirs();
        for (int i = 0; i < dms.length; i++) {
            File k = new File(r, "sys/class/block/dm-" + dms[i]);
            new File(k, "slaves").mkdirs();
            Files.write(new File(k, "dev").toPath(), ("253:" + dms[i] + "\n").getBytes(StandardCharsets.US_ASCII));
            Files.write(new File(r, "dev/block/dm-" + dms[i]).toPath(), new byte[0]);
            if (over && i + 1 < dms.length) new File(k, "slaves/dm-" + dms[i + 1]).mkdirs();
        }
        return new Mounts(r);
    }

    private static String mountOf(Mounts m, String device, String table) throws Exception {
        Files.write(m.at("/proc/mounts").toPath(), (table + "\n").getBytes(StandardCharsets.US_ASCII));
        return m.mountOf(device, "/data/lumen_dsu");
    }

    /** the stock vendor_a is dm-3; dm-5 is the hash tree over it, dm-9 one more layer, dm-7 something else */
    @Test
    void aDeviceIsFoundUnderItsMountPoint() throws Exception {
        Mounts m = mounts(true, 9, 5, 3);
        File other = m.at("/sys/class/block/dm-7");
        other.mkdirs();
        Files.write(new File(other, "dev").toPath(), "253:7\n".getBytes(StandardCharsets.US_ASCII));
        Files.write(m.at("/dev/block/dm-7").toPath(), new byte[0]);
        Files.createSymbolicLink(m.at("/dev/block/mapper/vendor_a").toPath(), new File("../dm-3").toPath());
        String vendor = "/dev/block/mapper/vendor_a";
        for (String on : new String[] {"/dev/block/dm-3", "/dev/block/dm-5", "/dev/block/dm-9", vendor})
            assertWithMessage(on).that(mountOf(m, vendor, on + " /vendor ext4 ro 0 0")).isEqualTo("/vendor");
        assertThat(mountOf(m, vendor, "/dev/block/dm-7 /odm ext4 ro 0 0\ntmpfs /vendor tmpfs rw 0 0\n/dev/block/dm-88 /vendor ext4 ro 0 0")).isNull();
        // the mount of the installer itself does not count, and of two the shorter one is the partition
        assertThat(mountOf(m, vendor, "/dev/block/dm-3 /data/lumen_dsu/mnt/vendor ext4 ro 0 0")).isNull();
        String deep = "/dev/block/dm-3 /vendor/odm_dlkm ext4 ro 0 0", top = "/dev/block/dm-5 /vendor ext4 ro 0 0";
        assertThat(mountOf(m, vendor, top + "\n" + deep)).isEqualTo("/vendor");
        assertThat(mountOf(m, vendor, deep + "\n" + top)).isEqualTo("/vendor");
        assertThat(mountOf(m, vendor, "/dev/block/dm-3 /vendor ext4")).isEqualTo("/vendor");
        assertThat(mountOf(m, "/dev/block/mapper/nothing", top)).isNull();
        // a device without its number in sysfs, or with something else there
        Files.write(m.at("/sys/class/block/dm-3/dev").toPath(), "no number".getBytes(StandardCharsets.US_ASCII));
        assertThat(mountOf(m, vendor, top)).isNull();
        Files.delete(m.at("/sys/class/block/dm-3/dev").toPath());
        assertThat(mountOf(m, vendor, top)).isNull();
    }

    /** eight layers under the first are followed, and a ring of them ends */
    @Test
    void howDeepADeviceIsLookedFor() throws Exception {
        Mounts m = mounts(true, 0, 1, 2, 3, 4, 5, 6, 7, 8, 9);
        assertThat(m.stack("dm-0")).containsExactly("253:0", "253:1", "253:2", "253:3", "253:4", "253:5", "253:6", "253:7", "253:8").inOrder();
        Mounts ring = mounts(true, 1, 2);
        new File(ring.at("/sys/class/block/dm-2"), "slaves/dm-1").mkdirs();
        assertThat(ring.stack("dm-1")).containsExactly("253:1", "253:2").inOrder();
    }

    /** switched off, or not read yet */
    @Test
    void noInstallWithoutTheEyeProtection() throws Exception {
        for (String[] eye : new String[][] {{"0", "off"}, {null, "not known yet"}}) {
            Scenario s = x50();
            if (eye[0] == null) s.d.props.remove("sys.lumen.eye");
            else s.d.props.put("sys.lumen.eye", eye[0]);
            refused(s, "eye", eye[1]);
            assertWithMessage("plan ok with the eye switch " + eye[1]).that(plan(s).ok()).isFalse();
        }
    }

    /** the GSI's own c2 store is never taken when the stock one is missing */
    @Test
    void theCodecStoreComesFromTheStock() throws Exception {
        Scenario s = z9x();
        Files.delete(new File(s.root, "stock/system_ext/lib/libc2plugin_store.so").toPath());
        refused(s, "blobs", "libc2plugin_store.so");
    }
}
