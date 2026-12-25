// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.lumen.dsuinstall.Installs.checkOk;
import static org.lumen.dsuinstall.Installs.failing;
import static org.lumen.dsuinstall.Installs.install;
import static org.lumen.dsuinstall.Installs.plan;
import static org.lumen.dsuinstall.Installs.refused;
import static org.lumen.dsuinstall.Installs.run;
import static org.lumen.dsuinstall.Installs.untouched;
import static org.lumen.dsuinstall.Installs.x50At;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Map;
import java.util.TreeSet;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

/** The X50 family: product and system_ext of the stock stay, and the eye protection has to be on. */
@ExtendWith(FreshFolder.class)
final class X50Test {
    /** 16 MiB for the files, all three partitions of the stock shared, and the stock vbmeta only after the switch */
    @Test
    void theCheckOfTheX50() throws Exception {
        for (String m : new String[] {"G0111", "G0100"}) {
            Scenario s = x50At(m, "1.2.66");
            Map<String, String> before = s.snapshot();
            byte[] sup = s.superBytes();
            String id = checkOk(s);
            assertWithMessage("plan id").that(id.length()).isEqualTo(64);
            assertWithMessage("model").that(s.d.prop("sys.lumen.dsu.model")).isEqualTo(m);
            assertWithMessage("stock").that(s.d.prop("sys.lumen.dsu.stock")).isEqualTo("1.2.66");
            assertWithMessage("gate").that(s.d.prop("sys.lumen.dsu.gate")).isEqualTo("live");
            assertWithMessage("live").that(s.d.prop("sys.lumen.dsu.live")).isEqualTo("1");
            Engine.Plan p = plan(s);
            assertWithMessage("copied").that(p.copy.toString()).isEqualTo("[optee, owl, satf, vbmeta_system, xgimiconfig]");
            assertWithMessage("equal (the first stage: both areas hold the vendor's file)").that(p.same.toString()).isEqualTo("[boot, bootdata, dtbo, mboot, tvconfig, tvservice, rom_emmc_boot]");
            assertWithMessage("blobs 16 MiB").that(p.lp.placed.get("lumen_blobs_b").bytes()).isEqualTo(16L << 20);
            assertWithMessage("shared").that(p.lp.shared.toString()).isEqualTo("[vendor_b, product_b, system_ext_b]");
            assertWithMessage("hal").that(p.halKind).isEqualTo("aidl");
            assertWithMessage("vbmeta_a with flags 3 in the plan").that(p.vbmetaStockNew != null && Avb.flags(p.vbmetaStockNew) == 3).isTrue();
            Engine.Check vb = p.checks.stream().filter(c -> c.id.equals("vbmeta")).findFirst().orElse(null);
            assertWithMessage("vbmeta line " + vb).that(vb != null && vb.level == Engine.OK && vb.text.contains("only after the slot switch")).isTrue();
            assertWithMessage("no owner line any more").that(p.checks.stream().noneMatch(c -> c.id.equals("owner"))).isTrue();
            assertWithMessage("eye line").that(p.checks.stream().anyMatch(c -> c.id.equals("eye") && c.level == Engine.OK)).isTrue();
            assertWithMessage("product line").that(p.checks.stream().anyMatch(c -> c.id.equals("product") && c.level == Engine.OK)).isTrue();
            assertWithMessage("config line").that(p.checks.stream().anyMatch(c -> c.id.equals("config") && c.level == Engine.OK && c.text.contains(m))).isTrue();
            assertWithMessage("partitions").that(s.snapshot()).isEqualTo(before);
            assertWithMessage("super").that(Arrays.equals(sup, s.superBytes())).isTrue();
            untouched(s);
        }
    }

    /** the dry run names slot b, super, misc, the stock vbmeta and the boot HAL, and nothing else */
    @Test
    void theDryRunNamesEveryWrite() throws Exception {
        for (String m : new String[] {"G0111", "G0100"}) {
            Scenario s = x50At(m, "1.2.66");
            String id = checkOk(s);
            Map<String, String> before = s.snapshot();
            byte[] sup = s.superBytes();
            assertWithMessage("" + s.d.log).that(run(s, "dry", id)).isEqualTo(0);
            assertWithMessage("state").that(s.d.prop("sys.lumen.dsu.state")).isEqualTo("dry_done");
            assertWithMessage("partitions").that(s.snapshot()).isEqualTo(before);
            assertWithMessage("super").that(Arrays.equals(sup, s.superBytes())).isTrue();
            untouched(s);
            TreeSet<String> targets = new TreeSet<>();
            for (String l : s.d.log) {
                if (!l.startsWith("WOULD: ")) continue;
                assertWithMessage("a copy not from slot a into slot b: " + l).that(!l.startsWith("WOULD: copy ") || l.matches("WOULD: copy (\\w+)_a -> \\1_b .*")).isTrue();
                assertWithMessage("a WOULD line writing vbmeta_system_a: " + l).that(!l.contains("of vbmeta_system_a") && !l.contains("-> vbmeta_system_a")).isTrue();
                assertWithMessage("a WOULD line on the stock vbmeta: " + l).that(!l.contains("vbmeta_a") || l.startsWith("WOULD: write vbmeta_a")).isTrue();
                int k = l.indexOf(" of /dev/block/by-name/");
                if (k > 0) targets.add(l.substring(k + 23, l.length() - 1));
                if (l.startsWith("WOULD: copy ")) targets.add(l.substring(l.indexOf(" -> ") + 4, l.indexOf(" (")));
                if (l.startsWith("WOULD: dm-linear ")) targets.add("super");
                if (l.startsWith("WOULD: zero the first 4 KiB of ")) targets.add(l.substring(31));
                if (l.startsWith("WOULD: boot HAL ")) assertWithMessage("a boot HAL call on the stock slot: " + l).that(l.contains("(1)") && !l.contains("(0)")).isTrue();
            }
            assertWithMessage("partitions the dry run would write").that(targets.toString()).isEqualTo("[misc, optee_b, owl_b, satf_b, super, vbmeta_a, vbmeta_b, vbmeta_system_b, xgimiconfig_b]");
            for (String x : targets) assertWithMessage("a write on the stock slot: " + x).that(!x.endsWith("_a") || x.equals("vbmeta_a")).isTrue();
        }
    }

    /** a real install on every model of the family, the stock slot byte for byte the same but the flags of its vbmeta */
    @Test
    void theInstallOfTheX50Family() throws Exception {
        for (String[] f : Installs.X50_FAMILY) assertThat(install(x50At(f[0], "1.3.38")).lp.shared).containsExactly("vendor_b", "product_b", "system_ext_b");
    }

    /** real install on the fake G0111 with Google services yes: the checked add-on in lumen_gapps_addon_b */
    @Test
    void theInstallWithGoogleServices() throws Exception {
        Scenario s = x50At("G0111", "1.2.66");
        GoogleKit.yes(s);
        Engine.Plan p = install(s);
        assertWithMessage("google on").that(p.google.on && p.gappsFile != null).isTrue();
    }

    @Test
    void theEyeProtectionIsOn() throws Exception {
        for (String v : new String[] {"1.2.64", "1.3.38"}) {
            Scenario s = x50At("G0111", v);
            s.d.props.put(Engine.EYE_PROP, "1");
            run(s, "check", null);
            String rep = new String(Files.readAllBytes(new File(s.d.workDir(), "report.txt").toPath()), StandardCharsets.UTF_8);
            assertWithMessage(v + ": " + rep).that(rep.contains("0\teye\teye protection (stock switch) is on")).isTrue();
        }
    }

    @Test
    void theRefusalNamesTheKeyOfTheEyeProtection() throws Exception {
        for (String v : new String[] {"1.2.64", "1.3.38"}) {
            Scenario s = x50At("G0111", v);
            s.d.props.put(Engine.EYE_PROP, "0");
            refused(s, "eye", "gear key > Eye protection (any mode)");
        }
    }

    /** the check report is whole on disk when the state turns final (live 1.3.38 trial: the app read no report) */
    @Test
    void theReportIsThereBeforeTheStateIsFinal() throws Exception {
        for (String[] c : new String[][] {{"1.3.38", "0", "blocked", "2\teye\t"}, {"1.2.64", "1", "ready", "0\teye\t"}}) {
            Scenario s = x50At("G0111", c[0]);
            s.d.props.put(Engine.EYE_PROP, c[1]);
            File rep = new File(s.d.workDir(), "report.txt");
            Files.write(rep.toPath(), "0\told\ta report of an earlier run\n".getBytes(StandardCharsets.UTF_8));
            String[] seen = {null};
            s.d.onProp = (k, v) -> {
                if (k.equals("sys.lumen.dsu.state") && !v.equals("checking")) {
                    try { seen[0] = v + "|" + new String(Files.readAllBytes(rep.toPath()), StandardCharsets.UTF_8); }
                    catch (Exception e) { seen[0] = v + "|" + e; }
                }
            };
            run(s, "check", null);
            assertWithMessage(c[0] + ": final state " + seen[0]).that(seen[0] != null && seen[0].startsWith(c[2] + "|")).isTrue();
            assertWithMessage(c[0] + ": the report at the final state lacks the check lines: " + seen[0].substring(0, Math.min(200, seen[0].length()))).that(seen[0].contains("\n" + c[3]) && seen[0].contains("\nPART\t")).isTrue();
            assertWithMessage(c[0] + ": the app would read the report of an earlier run").that(seen[0].contains("earlier run")).isFalse();
            assertWithMessage(c[0] + ": a .part file left behind").that(new File(rep.getPath() + ".part").exists()).isFalse();
            if (c[2].equals("ready")) {
                String id = s.d.prop("sys.lumen.dsu.plan");
                seen[0] = null;
                assertWithMessage("dry rc").that(run(s, "dry", id)).isEqualTo(0);
                assertWithMessage("dry: report at dry_done " + seen[0]).that(seen[0] != null && seen[0].startsWith("dry_done|") && seen[0].contains("WOULD: ")).isTrue();
            }
        }
    }

    /** an image with the updater (channel x50-test) installs: vbmeta_a of stock opens after the switch */
    @Test
    void anImageWithAnUpdaterOpensTheStockVbmeta() throws Exception {
        Scenario s = x50At("G0111", "1.2.66");
        s.d.props.put("ro.lumen.ota.manifest_url", "https://github.com/Project-Lumen-OS/lumen-os/releases/download/x50/update-x50-test.json");
        String id = checkOk(s);
        Engine.Plan p = plan(s);
        assertWithMessage("plan id").that(p.id).isEqualTo(id);
        assertWithMessage("vbmeta_a with flags 3 in the plan").that(p.vbmetaStockNew != null && Avb.flags(p.vbmetaStockNew) == 3).isTrue();
        assertWithMessage("no channel line").that(p.checks.stream().noneMatch(c -> c.id.equals("channel"))).isTrue();
        install(s);
    }

    /** the Ultra Max plan equals the Ultra plan but the model, product and image (one firmware build) */
    @Test
    void thePlanNamesTheModel() throws Exception {
        Engine.Plan u = plan(x50At("G0111", "1.2.64")), m = plan(x50At("G0100", "1.2.64"));
        assertWithMessage("Ultra plan").that(failing(u)).isNull();
        assertWithMessage("Ultra Max plan").that(failing(m)).isNull();
        assertWithMessage("same writes").that(m.copy + " " + m.same + " " + m.lp.shared + " " + m.lp.dropped + " " + (m.vbmetaStockNew == null)).isEqualTo(u.copy + " " + u.same + " " + u.lp.shared + " " + u.lp.dropped + " " + (u.vbmetaStockNew == null));
        assertWithMessage("the plan id names the model").that(u.id.equals(m.id)).isFalse();
    }
}
