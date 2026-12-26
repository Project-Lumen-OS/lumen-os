// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.lumen.dsuinstall.Installs.checkOk;
import static org.lumen.dsuinstall.Installs.dir;
import static org.lumen.dsuinstall.Installs.hb;
import static org.lumen.dsuinstall.Installs.run;
import static org.lumen.dsuinstall.Updates.*;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

/** Device-mapper over dmctl: the kernel says what is there, and an answer that nobody understands is never a yes. */
@ExtendWith(FreshFolder.class)
final class DmCtlTest {
    /** the HB fake with stale system_a-cow + vendor_a-cow of a finished update (state None, nothing else left) */
    static Scenario stale() throws Exception {
        Scenario s = hb();
        s.addCow("system_a-cow", "vendor_a-cow");
        s.put("/metadata/ota/state", new byte[0]);
        return s;
    }

    /** dmctl over a fake /sys/block: getpath answers from sysfs unless forced, delete removes dm-N unless told otherwise */
    static final class FakeDmctl implements DmCtl.Exec {
        final File sys;
        final List<String> calls = new ArrayList<>();
        Integer getpathRc;
        String getpathOut;
        int deleteFailures;
        boolean deleteKeeps, deleteRenames, deleteRecreates;

        FakeDmctl(File sys) { this.sys = sys; }

        void add(String node, String name) throws IOException {
            File d = new File(sys, node + "/dm");
            d.mkdirs();
            Files.write(new File(d, "name").toPath(), (name + "\n").getBytes(StandardCharsets.US_ASCII));
        }

        String find(String name) {
            String[] all = sys.list();
            if (all != null)
                for (String n : all) {
                    try {
                        if (new String(Files.readAllBytes(new File(sys, n + "/dm/name").toPath()), StandardCharsets.US_ASCII).trim().equals(name)) return n;
                    } catch (IOException ignored) {
                    }
                }
            return null;
        }

        @Override public Device.Result run(long seconds, String... cmd) {
            calls.add(cmd[1] + " " + cmd[2]);
            String node = find(cmd[2]);
            if ("getpath".equals(cmd[1])) {
                if (getpathRc != null) return new Device.Result(getpathRc, getpathOut);
                return node == null ? new Device.Result(234, "Could not query path of device \"" + cmd[2] + "\".") : new Device.Result(0, "/dev/block/" + node + "\n");
            }
            if (deleteFailures > 0) { deleteFailures--; return new Device.Result(234, "Failed to delete device: Device or resource busy"); }
            try {
                if (node != null && deleteRecreates) { StockFiles.wipeTree(new File(sys, node)); add(node.replace("dm-", "dm-1"), cmd[2]); }
                else if (node != null && deleteRenames) add(node, "other_device");
                else if (node != null && !deleteKeeps) StockFiles.wipeTree(new File(sys, node));
            } catch (IOException e) {
                return new Device.Result(1, e.getMessage());
            }
            return new Device.Result(0, "");
        }
    }

    /** dmctl cannot tell for one cleared COW: the dry run and the install stop there, nothing written */
    @Test
    void anAnswerThatNobodyKnowsStopsTheInstall() throws Exception {
        Scenario s = stale();
        String id = checkOk(s);
        s.d.dmctlBroken.add("vendor_a-cow");
        Map<String, String> before = s.snapshot();
        byte[] sup0 = s.superBytes();
        assertWithMessage("dry rc").that(run(s, "dry", id)).isEqualTo(1);
        String rep = new String(Files.readAllBytes(new File(s.d.workDir(), "report.txt").toPath()), StandardCharsets.UTF_8);
        assertWithMessage("dry report " + rep).that(rep.contains("FAILED at leftover: cannot tell whether /dev/block/mapper/vendor_a-cow can be unmapped (dmctl getpath vendor_a-cow did not run (rc 127))")).isTrue();
        s.d.events.clear();
        assertWithMessage("install rc").that(run(s, "install", id)).isEqualTo(1);
        assertWithMessage("events " + s.d.events).that(s.d.events.contains("dmRemove cannot tell vendor_a-cow")).isTrue();
        assertWithMessage("wrote: " + s.d.events).that(s.d.events.stream().noneMatch(e -> e.startsWith("hal ") || e.startsWith("write-open") || e.startsWith("dmCreate"))).isTrue();
        assertWithMessage("partitions").that(s.snapshot()).isEqualTo(before);
        assertWithMessage("super").that(Arrays.equals(s.superBytes(), sup0)).isTrue();
        assertWithMessage("state").that(s.d.prop("sys.lumen.dsu.state")).isEqualTo("failed_stock_safe");
    }

    /** dmctl: getpath and sysfs must agree, a dmctl that did not run is never 'removed', delete retried, sysfs decides */
    @Test
    void theKernelDecidesWhatIsUnmapped() throws Exception {
        File sys = dir();
        List<Long> pauses = new ArrayList<>();
        List<String> log = new ArrayList<>();
        FakeDmctl f = new FakeDmctl(sys);
        DmCtl dc = new DmCtl(f, sys, pauses::add);
        // no such device: dmctl says so (rc 234), nothing deleted
        assertWithMessage("absent").that(dc.probe("system_a-cow")).isEqualTo("");
        assertWithMessage("absent removed").that(dc.remove("system_a-cow", log::add)).isTrue();
        assertWithMessage("calls absent").that(f.calls.toString()).isEqualTo("[getpath system_a-cow, getpath system_a-cow]");
        // a mapped one: dm-7, deleted once, gone from sysfs
        f.add("dm-7", "system_a-cow");
        f.add("dm-3", "system_a");
        assertWithMessage("probe").that(dc.probe("system_a-cow")).isEqualTo("dm-7");
        f.calls.clear();
        assertWithMessage("removed").that(dc.remove("system_a-cow", log::add)).isTrue();
        assertWithMessage("calls").that(f.calls.toString()).isEqualTo("[getpath system_a-cow, delete system_a-cow]");
        assertWithMessage("sysfs").that(!new File(sys, "dm-7").exists() && new File(sys, "dm-3").exists()).isTrue();
        assertWithMessage("log " + log).that(log.get(0).equals("dmctl delete system_a-cow (dm-7), try 1: rc 0")).isTrue();
        // dmctl that cannot tell: never read as no device, never as removed
        Object[][] bad = {{127, "dmctl: not found", true}, {124, "timeout", true}, {127, "dmctl: not found", false}, {124, "timeout", false},
                {0, "/dev/block/dm-9", true}, {0, "something else", true}, {1, "/dev/block/dm-8", true}, {0, "/dev/block/dm-3", false},
                {0, "/dev/block/dm-88", true}, {0, "/dev/dm-8", true}};
        for (Object[] b : bad) {
            if ((Boolean) b[2]) f.add("dm-8", "vendor_a-cow"); else StockFiles.wipeTree(new File(sys, "dm-8"));
            f.getpathRc = (Integer) b[0];
            f.getpathOut = (String) b[1];
            f.calls.clear();
            boolean threw = false;
            try { dc.probe("vendor_a-cow"); } catch (IOException e) { threw = true; }
            assertWithMessage("probe " + Arrays.toString(b)).that(threw).isTrue();
            threw = false;
            try { dc.remove("vendor_a-cow", log::add); } catch (IOException e) { threw = true; }
            assertWithMessage("remove " + Arrays.toString(b)).that(threw).isTrue();
            assertWithMessage("deleted " + Arrays.toString(b)).that(f.calls.stream().noneMatch(c -> c.startsWith("delete"))).isTrue();
        }
        f.getpathRc = null;
        // EBUSY twice (a probe holding it for a moment), then gone: three deletes, two pauses of 400 ms
        f.add("dm-8", "vendor_a-cow");
        f.deleteFailures = 2;
        f.calls.clear();
        assertWithMessage("removed after retries").that(dc.remove("vendor_a-cow", log::add)).isTrue();
        assertWithMessage("deletes").that(f.calls.stream().filter(c -> c.startsWith("delete")).count()).isEqualTo(3L);
        assertWithMessage("pauses").that(pauses.toString()).isEqualTo("[400, 400]");
        // the kernel keeps it although dmctl says 0: five deletes, then false
        f.add("dm-8", "vendor_a-cow");
        f.deleteKeeps = true;
        pauses.clear();
        f.calls.clear();
        assertWithMessage("kept device reported removed").that(dc.remove("vendor_a-cow", log::add)).isFalse();
        assertWithMessage("deletes").that(f.calls.stream().filter(c -> c.startsWith("delete")).count()).isEqualTo(5L);
        assertWithMessage("pauses").that(pauses.size()).isEqualTo(4);
        // gone, and its number taken by another device at once: removed
        f.deleteKeeps = false;
        f.deleteRenames = true;
        assertWithMessage("number reused").that(dc.remove("vendor_a-cow", log::add)).isTrue();
        // gone from its node, and the name made again on another one at once: not removed
        f.deleteRenames = false;
        f.add("dm-8", "vendor_a-cow");
        f.deleteRecreates = true;
        assertWithMessage("a name made again on dm-18 read as removed").that(dc.remove("vendor_a-cow", log::add)).isFalse();
        f.deleteRecreates = false;
        // holders by sysfs (dm-N/holders): none, one, the folder unreadable or missing = cannot tell
        StockFiles.wipeTree(sys);
        sys.mkdirs();
        f.add("dm-4", "system_a-cow");
        new File(sys, "dm-4/holders").mkdirs();
        assertWithMessage("no holders").that(dc.holders("system_a-cow").toString()).isEqualTo("[]");
        assertWithMessage("no device").that(dc.holders("vendor_a-cow").toString()).isEqualTo("[]");
        new File(sys, "dm-4/holders/dm-6").mkdirs();
        assertWithMessage("held").that(dc.holders("system_a-cow").toString()).isEqualTo("[dm-6]");
        StockFiles.wipeTree(new File(sys, "dm-4/holders"));
        boolean thr = false;
        try { dc.holders("system_a-cow"); } catch (IOException e) { thr = e.getMessage().endsWith("cannot be read"); }
        assertWithMessage("a holders folder that cannot be read taken as none").that(thr).isTrue();
        StockFiles.wipeTree(new File(sys, "dm-4"));   // dmctl answers from sysfs: the blind probe below must find no device
        // sysfs that cannot be read
        DmCtl blind = new DmCtl(f, new File(sys, "missing"), pauses::add);
        boolean threw = false;
        try { blind.probe("system_a-cow"); } catch (IOException e) { threw = true; }
        assertWithMessage("unreadable sysfs").that(threw).isTrue();
        threw = false;
        try { blind.holders("system_a-cow"); } catch (IOException e) { threw = true; }
        assertWithMessage("unreadable sysfs: holders").that(threw).isTrue();
    }

    /** all of them in one order, whatever order the kernel lists them in */
    @Test
    void theDevicesOverADeviceInOrder() throws Exception {
        File sys = dir();
        FakeDmctl f = new FakeDmctl(sys);
        f.add("dm-4", "system_a-cow");
        List<String> all = new ArrayList<>();
        for (int i = 10; i < 60; i++) { all.add("dm-" + i); new File(sys, "dm-4/holders/dm-" + i).mkdirs(); }
        assertThat(new DmCtl(f, sys, ms -> { }).holders("system_a-cow")).containsExactlyElementsIn(all).inOrder();
    }
}
