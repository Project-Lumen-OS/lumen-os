// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.lumen.dsuinstall.Installs.checkOk;
import static org.lumen.dsuinstall.Installs.hb;
import static org.lumen.dsuinstall.Installs.hbRev;
import static org.lumen.dsuinstall.Installs.install;
import static org.lumen.dsuinstall.Installs.line;
import static org.lumen.dsuinstall.Installs.plan;
import static org.lumen.dsuinstall.Installs.refused;
import static org.lumen.dsuinstall.Installs.report;
import static org.lumen.dsuinstall.Installs.run;
import static org.lumen.dsuinstall.Installs.untouched;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

/** The table of the stock versions decides alone whether a projector is written. */
@ExtendWith(FreshFolder.class)
final class RevisionInstallTest {
    @AfterEach
    void theShippedTable() { Revisions.rows = Revisions.TABLE; }

    /** the G0148 on 6.17.12 for trials only, as no stock of the HB line is now */
    private static void g0148Dry() {
        List<Revisions.Row> dry = new ArrayList<>();
        for (Revisions.Row r : Revisions.TABLE)
            dry.add(!r.model.equals("G0148") || !r.version.equals("6.17.12") ? r
                    : new Revisions.Row(r.profile, r.model, r.label, r.version, RevisionVerdict.DRY, r.product, r.blobsSet, "test: check and dry run only"));
        Revisions.rows = dry;
    }

    /** every model and stock of the HB line, and the sentence of the check about it: open, for trials only, or refused with nothing written */
    @Test
    void everyStockOfTheHbLineHasItsAnswer() throws Exception {
        for (String m : Revisions.models("hb"))
            for (String v : new String[] {"6.16.24", "6.17.12", "6.17.18", "6.18.3", ""}) {
                Revisions.Row row = Revisions.lookup("hb", m, v);
                String who = m + " on stock " + (v.isEmpty() ? "of unknown version" : v);
                Scenario s = hbRev(m, v);
                boolean refused = row.verdict == RevisionVerdict.REFUSE, live = row.verdict == RevisionVerdict.LIVE;
                assertWithMessage(who).that(run(s, "check", null)).isEqualTo(refused ? 1 : 0);
                assertWithMessage(who).that(s.d.prop("sys.lumen.dsu.state") + " " + s.d.prop("sys.lumen.dsu.gate") + " " + s.d.prop("sys.lumen.dsu.live"))
                        .isEqualTo(refused ? "blocked refuse 0" : live ? "ready live 1" : "ready dry 0");
                assertWithMessage(who).that(s.d.prop("sys.lumen.dsu.model") + "|" + s.d.prop("sys.lumen.dsu.stock")).isEqualTo(m + "|" + v);
                assertWithMessage(who).that(report(s)).contains((refused ? "2" : live ? "0" : "3") + "\trevision\t" + who + ":");
                if (!refused) continue;
                assertWithMessage(who).that(s.d.prop("sys.lumen.dsu.plan")).isEmpty();
                refused(s, "revision", who + ":");
                for (String cmd : new String[] {"dry", "install"}) assertWithMessage(who + " " + cmd).that(run(s, cmd, "0".repeat(64))).isEqualTo(1);
                untouched(s);
            }
    }

    private static String told(Scenario s) {
        run(s, "check", null);
        return s.d.prop("sys.lumen.dsu.live") + " " + s.d.prop("sys.lumen.dsu.gate");
    }

    /** the yes of an earlier check never stays behind: not for a row that is for trials only, not for a refused stock, not for a check that stops */
    @Test
    void anEarlierYesIsForgotten() throws Exception {
        Scenario s = hbRev("G0148", "6.17.12");
        assertThat(told(s)).isEqualTo("1 live");
        g0148Dry();
        assertThat(told(s)).isEqualTo("0 dry");
        Revisions.rows = Revisions.TABLE;
        assertThat(told(s)).isEqualTo("1 live");
        s.d.props.put("ro.vendor.build.version.incremental", "v9.9.9");
        assertThat(told(s)).isEqualTo("0 refuse");
        s.d.props.put("ro.vendor.build.version.incremental", "v6.17.12");
        assertThat(told(s)).isEqualTo("1 live");
        s.d.props.put("ro.lumen.dsu_install", "0");
        assertThat(told(s)).isEqualTo("0 live");
        assertThat(s.d.prop("sys.lumen.dsu.plan")).isEmpty();
    }

    /** the audio policy of 6.17.12 and 6.17.18 has its own original in the list; the one of another firmware is refused */
    @Test
    void theOtherStockHasItsOwnAudioPolicy() throws Exception {
        for (String version : new String[] {"6.17.12", "6.17.18"}) {
            Scenario s = hbRev("G0130", version);
            assertWithMessage(version).that(line(plan(s), "blobs").level).isEqualTo(Check.OK);
            Files.write(new File(s.vendorDir, "etc/audio_policy_configuration.xml").toPath(), "<another firmware/>\n".getBytes(StandardCharsets.US_ASCII));
            refused(s, "blobs", "hb_audio_policy_configuration.xml");
        }
    }

    /** an install for good on 6.17.18 writes the projector as one on 6.17.12 does */
    @Test
    void theLaterBuildIsInstalledLikeTheOneBefore() throws Exception {
        for (String model : Revisions.models("hb")) assertWithMessage(model).that(install(hbRev(model, "6.17.18")).id).isNotEmpty();
    }

    /** the same projector with the same plan: for trials only it is never written, open it is */
    @Test
    void theRowIsTheOnlySwitch() throws Exception {
        Scenario s = hbRev("G0148", "6.17.12");
        g0148Dry();
        String id = checkOk(s);
        Map<String, String> before = s.snapshot();
        assertThat(run(s, "dry", id)).isEqualTo(0);
        assertThat(run(s, "install", id)).isEqualTo(1);
        assertThat(report(s)).contains("G0148 on stock 6.17.12 is not cleared");
        assertThat(s.d.prop("sys.lumen.dsu.state")).isEqualTo("failed_stock_safe");
        assertThat(s.snapshot()).isEqualTo(before);
        untouched(s);
        Revisions.rows = Revisions.TABLE;
        assertThat(install(s).id).isEqualTo(id);
    }

    /** a stock product that is not the row's (cross-flash) fails the check */
    @Test
    void aStockOfAnotherProductIsRefused() throws Exception {
        Scenario s = hb();
        s.d.props.put("ro.vendor.xgimi.product.name", "Product_dapengfhm");
        refused(s, "product", "expected Product_dapengse");
    }

    /** an empty stock product only warns (LIVE stays LIVE) */
    @Test
    void anUnknownProductIsOnlyAWarning() throws Exception {
        Scenario s = hb();
        s.d.props.remove("ro.vendor.xgimi.product.name");
        checkOk(s);
        assertWithMessage("live").that(s.d.prop("sys.lumen.dsu.live")).isEqualTo("1");
        assertWithMessage("product warning").that(plan(s).checks.stream().anyMatch(c -> c.id.equals("product") && c.level == Check.WARN)).isTrue();
    }

    /** the stock vendor without the model's config folder fails; no xgimiconfig at all only warns */
    @Test
    void theStockHasToHaveTheFolderOfTheModel() throws Exception {
        Scenario s = hb();
        Files.delete(s.d.f(Profile.XGIMICONFIG + "/G0130/system.ini").toPath());
        refused(s, "config", "no config folder for the G0130");
        Scenario n = hb();
        StockFiles.wipeTree(n.d.f(Profile.XGIMICONFIG));
        checkOk(n);
        assertWithMessage("live without a readable xgimiconfig").that(n.d.prop("sys.lumen.dsu.live")).isEqualTo("1");
        assertWithMessage("config warning").that(plan(n).checks.stream().anyMatch(c -> c.id.equals("config") && c.level == Check.WARN)).isTrue();
    }

    /** a REFUSE row says why; dry run refused */
    @Test
    void aRefusedRowSaysWhy() throws Exception {
        Revisions.rows = Arrays.asList(
                new Revisions.Row("hb", "G0130", "XGIMI Z9X HB", "6.16.24", RevisionVerdict.REFUSE, null, null, "test: refused revision"),
                new Revisions.Row("hb", "G0130", "XGIMI Z9X HB", "6.17.12", RevisionVerdict.LIVE, "Product_dapengse", null, null));
        Scenario s = hb();
        refused(s, "revision", "G0130 on stock 6.16.24: test: refused revision");
        assertWithMessage("check rc").that(run(s, "check", null)).isEqualTo(1);
        assertWithMessage("gate").that(s.d.prop("sys.lumen.dsu.gate")).isEqualTo("refuse");
        assertWithMessage("dry rc").that(run(s, "dry", "0".repeat(64))).isEqualTo(1);
    }

    /** the blobs-set quirk of a row refuses an image whose allow-list is another set */
    @Test
    void aRowMayAskForAnotherSetOfFiles() throws Exception {
        Revisions.rows = Arrays.asList(new Revisions.Row("hb", "G0130", "XGIMI Z9X HB", "6.16.24", RevisionVerdict.LIVE, "Product_dapengse", "hb-v61712-x", null));
        refused(hb(), "blobs", "needs set hb-v61712-x");
        Revisions.rows = Revisions.TABLE;
        Scenario s = hb();
        checkOk(s);
        assertWithMessage("live with the matching set hb-v61624-a").that(s.d.prop("sys.lumen.dsu.live")).isEqualTo("1");
    }
}
