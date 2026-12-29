// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.lumen.dsuinstall.Installs.checkOk;
import static org.lumen.dsuinstall.Installs.failing;
import static org.lumen.dsuinstall.Installs.hb;
import static org.lumen.dsuinstall.Installs.install;
import static org.lumen.dsuinstall.Installs.line;
import static org.lumen.dsuinstall.Installs.plan;
import static org.lumen.dsuinstall.Installs.refused;
import static org.lumen.dsuinstall.Installs.run;
import static org.lumen.dsuinstall.Installs.untouched;
import static org.lumen.dsuinstall.Installs.x50;
import static org.lumen.dsuinstall.Installs.z9x;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.PrintStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.lumen.areas.Bin;
import org.lumen.areas.Lp;
import org.lumen.areas.SuperHead;

/** What the check refuses, with nothing written. */
@ExtendWith(FreshFolder.class)
final class RefusalTest {
    /** X50 without the eye-protection drawer in the stock slot (need=eye: all or nothing) */
    @Test
    void theEyeProtectionFilesAreNeeded() throws Exception {
        Scenario s = x50();
        Files.delete(new File(s.root, "stock/system/system/bin/nativeui").toPath());
        refused(s, "blobs", "nativeui");
    }

    /** an RS30 (G0155) on a stock version without a row */
    @Test
    void aStockVersionWithoutARow() throws Exception {
        Scenario s = hb(); s.d.props.put("ro.boot.xgimi.modelname", "G0155"); refused(s, "revision", "is not supported (install on: 1.2.28, ");
    }

    /** fwcopy (read only, any system): the MBoot in the set and in the dry run, vbmeta left out, nothing written */
    @Test
    void theCopyAloneOnlyReads() throws Exception {
        Scenario s = hb();
        byte[] b = s.read("mboot_b");
        b[7] ^= 1;
        s.put(s.d.byName("mboot_b"), b);
        Map<String, String> before = s.snapshot();
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        assertWithMessage("rc").that(RootMain.run(s.d, "fwcopy", null, "", new PrintStream(bo))).isEqualTo(0);
        String out = bo.toString();
        assertWithMessage(out).that(out.contains("SET\tvbmeta\tLEFT_OUT") && out.contains("SET\tmboot\tCOPY") && out.contains("FW\tboot\tsame") && out.contains("FW\tmboot\tcopy")
                && out.contains("WOULD: copy mboot_a -> mboot_b") && out.contains("dry run: dry run: ") && !out.contains("differs-kept")).isTrue();
        assertWithMessage("written").that(s.snapshot()).isEqualTo(before);
        untouched(s);
    }

    /** a codec file of another firmware */
    @Test
    void aFileOfAnotherFirmware() throws Exception {
        Scenario s = hb();
        Files.write(new File(s.root, "stock/system/system/lib/libcodec2_soft_common.so").toPath(), "other".getBytes());
        refused(s, "blobs", "libcodec2_soft_common.so");
    }

    /** no VNDK APEX in the stock slot */
    @Test
    void noLibrariesOfTheVendorInTheStock() throws Exception {
        Scenario s = hb();
        s.deleteStockVndk();
        refused(s, "blobs", "libstagefright_foundation");
        String why = failing(plan(s));
        assertWithMessage("the GSI copy was looked at: " + why).that(why.contains("no stock APEX named com.android.vndk.v33") && !why.contains("has sha256")).isTrue();
    }

    /** install with a stale plan id writes nothing */
    @Test
    void aProjectorThatChangedSinceThePlan() throws Exception {
        Scenario s = hb();
        String id = checkOk(s);
        s.put(s.d.byName("optee_a"), s.random(1 << 20));   // the projector changed after the user saw the plan
        Map<String, String> before = s.snapshot();
        assertWithMessage("rc").that(run(s, "install", id)).isEqualTo(1);
        assertWithMessage("written").that(s.snapshot()).isEqualTo(before);
        untouched(s);
    }

    /** the client of the boot HAL is that of the projector */
    @Test
    void theBootHalOfAnotherProjector() throws Exception {
        for (Scenario s : new Scenario[] {hb(), z9x(), x50()}) {
            String own = s.d.halKind;
            s.d.halKind = own.equals("aidl") ? "bootctl" : "aidl";
            refused(s, "hal", own);
            s.d.halKind = "none";
            refused(s, "hal", own);
        }
    }

    private interface Change { void on(Scenario s) throws Exception; }

    /** the check refuses this projector with these words, the app has words of its own for it (FreshFolder), and nothing is written */
    private static void refuses(String id, String why, Change c) throws Exception {
        Scenario s = hb();
        c.on(s);
        Map<String, String> before = s.snapshot();
        refused(s, id, why);
        assertWithMessage(id + ": " + why).that(run(s, "check", null)).isEqualTo(1);
        assertThat(s.d.prop("sys.lumen.dsu.state") + s.d.prop("sys.lumen.dsu.plan")).isEqualTo("blocked");
        assertThat(run(s, "install", "0".repeat(64))).isEqualTo(1);
        assertThat(s.snapshot()).isEqualTo(before);
        untouched(s);
    }

    private static Change prop(String key, String value) { return s -> s.d.props.put(key, value); }

    private static Change slot(java.util.function.Consumer<Misc.Slot> c) { return s -> s.d.edit(st -> { c.accept(st.slots[0]); st.raw = Misc.encode(st); return st; }); }

    private static Change table(java.util.function.Consumer<Lp.Metadata> c) {
        return s -> {
            Lp.Metadata m = Lp.readSlot(s.head, 0, false);
            c.accept(m);
            Updates.setTable(s, m);
        };
    }

    private static Change bytes(String partition, int at, int... v) {
        return s -> {
            byte[] b = s.read(partition);
            for (int i = 0; i < v.length; i++) b[at + i] = (byte) v[i];
            if (partition.equals("misc")) Bin.put32le(b, Misc.BCAB_OFFSET + 28, Bin.crc32(b, Misc.BCAB_OFFSET, 28));
            s.put(s.d.byName(partition), b);
        };
    }

    /** the projector: which one it is, what runs on it and whether it may be written at all */
    @Test
    void whichProjector() throws Exception {
        refuses("model", "the projector model is unknown", s -> s.d.props.remove("ro.boot.xgimi.modelname"));
        refuses("model", "projector G9999 is not supported by this installer", prop("ro.boot.xgimi.modelname", "G9999"));
        refuses("switch", "turned off in this image", prop("ro.lumen.dsu_install", "0"));
        refuses("dsu", "not running as a DSU try", prop("ro.gsid.image_running", "0"));
        refuses("image", "the running image is not Lumen OS for the", prop("ro.lumen.device", ""));
        refuses("orange", "only an unlocked (orange) projector can take Lumen OS", prop("ro.boot.verifiedbootstate", "green"));
        refuses("ab", "not an A/B projector (slot suffix '')", prop("ro.boot.slot_suffix", ""));
        refuses("ab", "(dynamic partitions false, virtual A/B true)", prop("ro.boot.dynamic_partitions", "false"));
        refuses("ab", "(dynamic partitions true, virtual A/B false)", prop("ro.virtual_ab.enabled", ""));
    }

    /** a projector that the images know and the table of versions does not */
    @Test
    void aProjectorWithoutARow() throws Exception {
        Revisions.rows = java.util.Collections.emptyList();
        try {
            refuses("model", "projector G0130 is not in the support table of the", s -> { });
        } finally {
            Revisions.rows = Revisions.TABLE;
        }
    }

    /** the boot record: the stock slot has to be one that the boot loader goes back to */
    @Test
    void whichBootRecord() throws Exception {
        refuses("misc", "is not a good fallback", slot(a -> a.successful = 0));
        refuses("misc", "is not a good fallback", slot(a -> a.tries = 0));
        refuses("misc", "is not a good fallback", slot(a -> a.priority = 0));
        refuses("misc", "is not a good fallback", slot(a -> a.verityCorrupted = 1));
        refuses("misc", "cannot read the A/B block in misc: bad BCAB magic", bytes("misc", Misc.BCAB_OFFSET + 4, 0));
        refuses("misc", "A/B block names 3 slots", bytes("misc", Misc.BCAB_OFFSET + 9, 3));
        refuses("misc", "cannot read the boot HAL's merge status", bytes("misc", Misc.VAB_OFFSET, 1));
    }

    /** super: a table that can be read, with the running system in it and room beside it */
    @Test
    void whichTable() throws Exception {
        refuses("super", "cannot read the LP metadata of super", bytes("super", Lp.RESERVED, 0));
        refuses("super", "the running table does not parse", bytes("super", (int) Lp.slotOffsets(Lp.geometry(Scenario.hbHead()), 0)[0] + 20, 1, 2, 3));
        refuses("stock", "the stock slot has no system_a in its table", table(m -> m.parts.removeIf(p -> p.name.equals("system_a"))));
        refuses("stock", "the stock slot has no system_a in its table", table(m -> m.find("system_a").extents.clear()));
        refuses("vbmeta", "system_a of stock: first extent is no linear extent", table(m -> m.find("system_a").extents.get(0).targetSource = 1));
        String needs = "Lumen OS needs system 3 MiB + lumen_blobs 4 MiB";
        refuses("super", needs, table(m -> m.parts.add(SuperHead.part("full", "default", Scenario.STOCK_END, 48 * 2048))));
        refuses("super", needs + ", the space of system_a-cow counted as free", s -> {
            s.put("/metadata/ota/state", new byte[0]);
            table(m -> {
                Lp.Group g = new Lp.Group();
                g.name = "cow";
                m.groups.add(g);
                m.parts.add(SuperHead.part("system_a-cow", "cow", Scenario.STOCK_END, 2048));
                m.parts.add(SuperHead.part("full", "default", Scenario.STOCK_END + 2048, 47 * 2048));
            }).on(s);
        });
        refuses("super", " + Google services ", s -> { GoogleKit.kit(s, true); s.d.props.put(Google.PROP, "on"); table(m -> m.parts.add(SuperHead.part("full", "default", Scenario.STOCK_END, 48 * 2048))).on(s); });
    }

    /** the running system is what gets copied: it has to be found, in whole blocks */
    @Test
    void whichSystem() throws Exception {
        refuses("source", "cannot find the device of the running system ([])", s -> s.d.stack = new ArrayList<>());
        refuses("source", "cannot find the device of the running system ([vendor_a])", s -> s.d.stack = new ArrayList<>(Arrays.asList("vendor_a")));
        refuses("source", "odd size of the running image", s -> Files.write(s.system.toPath(), new byte[512], java.nio.file.StandardOpenOption.APPEND));
    }

    /** the partitions of both slots: all there, of the same sizes, with a vbmeta that is one */
    @Test
    void whichPartitions() throws Exception {
        refuses("slots", "optee exists in one slot only", s -> Files.delete(s.d.f(s.d.byName("optee_b")).toPath()));
        refuses("slots", "optee_a and optee_b differ in size", s -> s.put(s.d.byName("optee_b"), s.random(4096)));
        // a file of the running slot that an earlier copy has left unfinished, and one that is no partition at all
        refuses("slots", "optee_a of the running half starts with 4 KiB of zeros", bytes("optee_a", 0, new int[4096]));
        refuses("slots", "optee: 4608 bytes is no whole number of 4 KiB blocks", s -> { for (String n : new String[] {"optee_a", "optee_b"}) s.put(s.d.byName(n), s.random(4608)); });
        refuses("vbmeta", "vbmeta_a / vbmeta_b missing or of different size", s -> s.put(s.d.byName("vbmeta_b"), s.random(4096)));
        refuses("vbmeta", "vbmeta_a / vbmeta_b missing or of different size", s -> Files.delete(s.d.f(s.d.byName("vbmeta_b")).toPath()));
        refuses("vbmeta", "vbmeta_a has no AVB header", bytes("vbmeta_a", 0, 'X'));
    }

    /** Google services are only offered with a list that the image can hold, and only the listed files go in */
    @Test
    void whichGoogleServices() throws Exception {
        refuses("google", "the Google services package is not downloaded yet", s -> { GoogleKit.kit(s, false); s.d.props.put(Google.PROP, "on"); });
        refuses("google", "no update channel for Google services", s -> {
            GoogleKit.kit(s, true);
            s.d.props.put(Google.PROP, "on");
            s.d.props.put("ro.lumen.ota.manifest_url", "https://example.org/update.json");
        });
        // the package is the listed one, and one file in it is not
        refuses("google", "Google services: ", s -> {
            Google.Zip z = GoogleKit.kit(s, true);
            byte[] list = Files.readAllBytes(s.d.f(Google.ALLOW).toPath());
            int last = list.length - 1;
            while (list[last - 1] != '\n') last--;
            list[last] = (byte) (list[last] == '0' ? '1' : '0');
            s.put(Google.ALLOW, list);
            s.d.props.put(Google.PROP, "on");
            assertThat(z.name).isNotEmpty();
        });
    }

    /** the lines of a check that passes, which the screen shows one by one */
    @Test
    void whatACheckSays() throws Exception {
        Scenario s = hb();
        assertThat(run(s, "check", null)).isEqualTo(0);
        List<String> ids = new ArrayList<>();
        for (Check c : plan(s).checks) ids.add(c.level + " " + c.id);
        assertThat(ids).containsExactly("0 model", "0 revision", "0 product", "0 config", "0 dsu", "0 image", "0 orange", "0 ab", "0 misc", "0 ota", "0 super", "0 leftover",
                "0 source", "0 slots", "0 vbmeta", "0 blobs", "0 hal", "0 gsi", "0 google", "3 power", "3 stick", "3 erase");
        assertThat(line(plan(s), "google").text).isEqualTo("Google services: no");
        assertThat(line(plan(s), "dsu").text).startsWith("Lumen OS runs as a DSU try");
        s.d.props.put("ro.lumen.gms", "1");
        assertThat(line(plan(s), "google").text).isEqualTo("Google services: inside this image");
        // no hash tree in the image: said, and the copy is still compared
        Scenario plain = hb();
        byte[] img = Files.readAllBytes(plain.system.toPath());
        Files.write(plain.system.toPath(), Arrays.copyOf(img, 2 << 20));
        assertThat(line(plan(plain), "source").text).endsWith("no AVB hash tree: the copy is checked by sha256 only");
        assertThat(line(plan(plain), "source").level).isEqualTo(Check.WARN);
        assertThat(install(plain).hashtree).isNull();
    }
}
