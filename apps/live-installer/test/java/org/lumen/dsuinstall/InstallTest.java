// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.lumen.dsuinstall.Installs.checkOk;
import static org.lumen.dsuinstall.Installs.failing;
import static org.lumen.dsuinstall.Installs.hb;
import static org.lumen.dsuinstall.Installs.hbRev;
import static org.lumen.dsuinstall.Installs.install;
import static org.lumen.dsuinstall.Installs.plan;
import static org.lumen.dsuinstall.Installs.run;
import static org.lumen.dsuinstall.Installs.scenario;
import static org.lumen.dsuinstall.Installs.untouched;
import static org.lumen.dsuinstall.Installs.z9x;
import static org.lumen.dsuinstall.Installs.z9xAt;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.lumen.privacy.Choice;

/** An install on the HB from the check to the restart, and what the check and the dry run leave alone. */
@ExtendWith(FreshFolder.class)
final class InstallTest {
    /** the check writes nothing, and tells the app what it has found */
    @Test
    void theCheckWritesNothing() throws Exception {
        for (Scenario s : new Scenario[] {hb(), z9x()}) {
            Map<String, String> before = s.snapshot();
            byte[] sup = s.superBytes();
            String id = checkOk(s);
            assertThat(id).hasLength(64);
            assertThat(s.d.prop("sys.lumen.dsu.state") + " " + s.d.prop("sys.lumen.dsu.live")).isEqualTo("ready 1");
            assertThat(s.d.prop("sys.lumen.dsu.model") + " " + s.d.prop("sys.lumen.dsu.stock")).isEqualTo(s.z9x() ? "G0082 6.15.58" : "G0130 6.16.24");
            assertWithMessage("partitions").that(s.snapshot()).isEqualTo(before);
            assertWithMessage("super").that(Arrays.equals(sup, s.superBytes())).isTrue();
            untouched(s);
        }
    }

    /** dry run with the plan id writes nothing and ends dry_done */
    @Test
    void theDryRunWritesNothing() throws Exception {
        Scenario s = hb();
        String id = checkOk(s);
        Map<String, String> before = s.snapshot();
        byte[] sup = s.superBytes();
        assertWithMessage("rc").that(run(s, "dry", id)).isEqualTo(0);
        assertWithMessage("state").that(s.d.prop("sys.lumen.dsu.state")).isEqualTo("dry_done");
        assertWithMessage("by-name partitions").that(s.snapshot()).isEqualTo(before);
        assertWithMessage("super changed").that(Arrays.equals(sup, s.superBytes())).isTrue();
        untouched(s);
        assertWithMessage("gsi calls " + s.d.gsiCalls).that(s.d.gsiCalls.equals(Arrays.asList("status", "status"))).isTrue();
        assertThat(Installs.report(s)).endsWith("DRY RUN DONE: nothing was written\n");
        // what it would do is told in the order of the install, with whether the copy was allowed
        String told = Installs.report(s);
        int at = 0;
        for (String l : new String[] {"allowed by the user", "WOULD: boot HAL setSlotAsUnbootable(1)", "WOULD: back up super_metadata.bin", "WOULD: write vbmeta_b", "WOULD: dm-linear lumen_dsu_system",
                "WOULD: dm-linear lumen_dsu_blobs", "Google services: not chosen", "WOULD: write LP metadata slot 1 (primary)", "WOULD: write misc: recovery --wipe_data request",
                "WOULD: boot HAL setActiveBootSlot(1)", "WOULD: write vbmeta_a", "WOULD: gsi_tool wipe"}) {
            assertWithMessage(l).that(told.indexOf(l, at)).isAtLeast(at);
            at = told.indexOf(l, at);
        }
        assertThat(told).doesNotContain("written: ");
        s.d.props.put(Engine.FW_CONSENT, "");
        assertThat(run(s, "dry", id)).isEqualTo(0);
        assertThat(Installs.report(s)).contains("not allowed yet, a real install stops here");
    }

    /** the HB and the Z9X: the differing files of XGIMI and the parts of Lumen OS are written, and nothing else changes */
    @Test
    void onlyThePlannedWritesAreDone() throws Exception {
        assertThat(install(hb()).copy).containsExactly("armfw", "optee", "vbmeta_system", "xgimiconfig");
        Engine.Plan p = install(z9x());
        assertThat(p.copy).containsExactly("optee", "owl", "satf", "vbmeta_system", "xgimiconfig");
        assertThat(p.same).containsExactly("boot", "bootdata", "dtbo", "mboot", "tvconfig", "tvservice", "rom_emmc_boot");
        // an earlier install from a computer had opened slot b
        assertThat(p.vbmetaFlagsTarget).isEqualTo(3);
    }

    /** two versions of the stock on every model of the HB line, each with its product, its folder and its own audio policy */
    @Test
    void everyOpenStockOfTheHbLine() throws Exception {
        int n = 0;
        for (Revisions.Row r : Revisions.TABLE)
            if (r.profile.equals("hb") && r.verdict == RevisionVerdict.LIVE) {
                install(hbRev(r.model, r.version));
                n++;
            }
        assertThat(n).isAtLeast(4);
    }

    /** the answer about statistics goes to 48 KiB in misc, where the new system reads it before anything is sent; without an answer nothing is written there */
    @Test
    void theStatisticsChoiceGoesToItsOwnPlace() throws Exception {
        for (String v : new String[] {"0", "1", "", "2", "yes"}) {
            Scenario s = hb();
            byte[] was = s.read("misc");
            if (!v.isEmpty()) s.d.props.put(Engine.STATS_CHOICE, v);
            install(s);
            boolean choice = v.equals("0") || v.equals("1");
            byte[] want = choice ? Choice.miscBlock(v.equals("1")) : Arrays.copyOfRange(was, Choice.MISC_OFFSET, Choice.MISC_OFFSET + Choice.MISC_SIZE);
            byte[] block = Arrays.copyOfRange(s.read("misc"), Choice.MISC_OFFSET, Choice.MISC_OFFSET + Choice.MISC_SIZE);
            assertWithMessage("choice '" + v + "'").that(block).isEqualTo(want);
            if (choice) assertThat(Choice.read(block)).isEqualTo(v.equals("1"));
        }
    }

    /** probe outside a DSU try: read-only, warns, no plan id, nothing installable */
    @Test
    void aProbeOutsideOfATrialInstallsNothing() throws Exception {
        Scenario s = hb();
        s.d.props.put("ro.gsid.image_running", "0");
        Map<String, String> before = s.snapshot();
        byte[] sup = s.superBytes();
        assertWithMessage("probe rc").that(run(s, "probe", null)).isEqualTo(0);
        Engine.Plan p = new Engine(s.d, null).check(true);
        assertWithMessage("probe plan id").that(p.id).isNull();
        assertWithMessage("no probe warning").that(p.checks.stream().anyMatch(c -> c.id.equals("dsu") && c.level == Engine.WARN)).isTrue();
        assertWithMessage("install after probe").that(run(s, "install", "0".repeat(64))).isEqualTo(1);
        assertWithMessage("partitions").that(s.snapshot()).isEqualTo(before);
        assertWithMessage("super").that(Arrays.equals(sup, s.superBytes())).isTrue();
    }

    /** the slot that runs is Lumen OS itself: the files of the stock come from its own partition, and its Google services are not carried over */
    @Test
    void theStockSlotMayAlreadyBeLumenOs() throws Exception {
        Engine.Plan p = install(scenario("hb", true));
        for (String from : p.blobs.sources) assertThat(from).contains("lumen_blobs partition");
        assertThat(p.lp.dropped).contains("lumen_gapps_addon_b");
        assertThat(p.lp.placed).containsKey("lumen_blobs_b");
    }

    /** the blobs partition is a tar the image's lumen_blobs.sh reads (MANIFEST + files) */
    @Test
    void theFilesOfTheStockSystemAreATar() throws Exception {
        Scenario s = hb();
        Engine.Plan p = plan(s);
        File out = new File(s.root, "lumen_blobs.img");
        Files.write(out.toPath(), p.blobsImage);
        Process pr = new ProcessBuilder("tar", "-tf", out.getPath()).redirectErrorStream(true).start();
        String list = new String(pr.getInputStream().readAllBytes(), StandardCharsets.US_ASCII);
        pr.waitFor();
        assertWithMessage("MANIFEST first: " + list).that(list.startsWith("MANIFEST\n")).isTrue();
        for (String r : s.files.keySet()) assertWithMessage(r + " missing: " + list).that(list.contains(r + "\n")).isTrue();
        File x = new File(s.root, "x");
        x.mkdirs();
        Process px = new ProcessBuilder("tar", "-xf", out.getPath()).directory(x).redirectErrorStream(true).start();
        px.getInputStream().readAllBytes();
        assertWithMessage("tar -x").that(px.waitFor()).isEqualTo(0);
        for (Map.Entry<String, byte[]> e : s.files.entrySet())
            assertWithMessage(e.getKey() + " content").that(Arrays.equals(Files.readAllBytes(new File(x, e.getKey()).toPath()), e.getValue())).isTrue();
        String man = new String(Files.readAllBytes(new File(x, "MANIFEST").toPath()), StandardCharsets.US_ASCII);
        assertWithMessage("manifest set: " + man).that(man.startsWith("set=hb-v61624-a\n")).isTrue();
    }

    /** real install on the fake Z9X 6.15.58, Google services yes: the checked add-on in lumen_gapps_addon_b */
    @Test
    void theInstallWithGoogleServices() throws Exception {
        Scenario s = z9x();
        GoogleKit.yes(s);
        Engine.Plan p = install(s);
        assertWithMessage("google on").that(p.google.on && p.gappsFile != null).isTrue();
        assertThat(Installs.line(p, "google").text).startsWith("Google services: yes, " + GoogleKit.FILES.size() + " files of MindTheGapps-test-arm-ATV.zip checked, add-on ");
        assertThat(Installs.line(new Engine(s.d, null).check(true), "google").text).startsWith("Google services: yes (the add-on is built at check time");
        assertWithMessage("published choice").that(s.d.prop(Google.PLAN_PROP)).isEqualTo("on");
    }

    /** real install when the stock table has no _b entries at all */
    @Test
    void theInstallWithoutEntriesOfTheOtherSlot() throws Exception {
        install(scenario("z9xnob", false));
    }

    /** stock 6.15.19: check and dry run; a real install is refused with nothing written */
    @Test
    void aStockForTrialsOnlyIsNeverWritten() throws Exception {
        Scenario s = z9xAt("6.15.19");
        Engine.Plan p = plan(s);
        assertWithMessage("plan").that(failing(p)).isNull();
        assertWithMessage("not published before check").that(s.d.prop("sys.lumen.dsu.live")).isEqualTo("");
        checkOk(s);
        assertWithMessage("not live").that(s.d.prop("sys.lumen.dsu.live")).isEqualTo("0");
        assertWithMessage("gate").that(s.d.prop("sys.lumen.dsu.gate")).isEqualTo("dry");
        Map<String, String> before = s.snapshot();
        byte[] sup = s.superBytes();
        assertWithMessage("real install rc").that(run(s, "install", p.id)).isEqualTo(1);
        assertWithMessage("state").that(s.d.prop("sys.lumen.dsu.state")).isEqualTo("failed_stock_safe");
        assertWithMessage("written").that(s.snapshot()).isEqualTo(before);
        assertWithMessage("super written").that(Arrays.equals(sup, s.superBytes())).isTrue();
        untouched(s);
        assertWithMessage("dry rc").that(run(s, "dry", p.id)).isEqualTo(0);
    }
}
