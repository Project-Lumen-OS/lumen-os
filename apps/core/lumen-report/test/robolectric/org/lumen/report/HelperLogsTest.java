// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.report;

import static com.google.common.truth.Truth.assertThat;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/** What the image's root helpers write down themselves is in the report, whole. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public final class HelperLogsTest {
    /** As lumen_hdmirx.sh and lumen_edid.sh write them. */
    private static final String PORTS = "asked at 812 s of uptime, nothing comes on port 0, k3x9-4-look0\n"
            + "port 0: 5 V 1, clock unstable, EDID HDMI 2.0, 256 bytes, md5 696382aeac139f0c2972f7b638a27b5d\n"
            + "port 1: 5 V 0, clock unstable, no EDID\nu8EARCSupportMode 2\n";
    private static final String EDID = "12 refused: model 'G0000' has no EDID bridge\n";

    @Rule public final TemporaryFolder image = new TemporaryFolder();

    private Map<String, String> report() {
        ReportDraft draft = new ReportDraft(image.getRoot(), true, new ReportDraft.Progress() {
            @Override public void onStep(int step, int total) { }

            @Override public boolean isCanceled() { return false; }

            @Override public void setProcess(Process p) { }
        });
        ReportCollector.helperLogs(new ReportLogs(draft, Set.of(), List.of()), image.getRoot());
        Map<String, String> out = new TreeMap<>();
        for (ReportZip.Part p : draft.parts(ReportZip.Part.text("summary.txt", ""))) out.put(p.name, new String(p.bytes, StandardCharsets.UTF_8));
        out.remove("summary.txt");
        return out;
    }

    private void writes(String path, String text) throws Exception {
        File f = new File(image.getRoot(), path);
        assertThat(f.getParentFile().mkdirs()).isTrue();
        Files.writeString(f.toPath(), text);
    }

    @Test public void theyAreInTheReportAsTheyAre() throws Exception {
        assertThat(report()).isEmpty();                                        // an image without them
        writes("/dev/lumen_hdmirx/ports.txt", PORTS);
        writes("/dev/lumen_edid/log.txt", EDID);
        assertThat(report()).containsExactly("helpers/lumen_edid.txt", EDID, "helpers/lumen_hdmirx.txt", PORTS);
    }
}
