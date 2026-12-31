// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.report;

import static com.google.common.truth.Truth.assertThat;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.junit.jupiter.api.Test;

/** What the parts of the app say in every report: as it is at that moment, through the scrubber, and one that fails takes nothing from the others. */
final class ReportTextsTest {
    private final String[] now = {"nothing yet"};

    private static ReportDraft report() {
        ReportDraft r = new ReportDraft(new File("."), false, new ReportDraft.Progress() {
            @Override public void onStep(int step, int total) { }

            @Override public boolean isCanceled() { return false; }

            @Override public void setProcess(Process p) { }
        });
        r.scrubber.addLiteral("Living room", "device-name");
        ReportTexts.into(r);
        return r;
    }

    private static String text(ReportDraft r, String file) {
        List<ReportZip.Part> all = r.parts(ReportZip.Part.text("summary.txt", ""));
        for (ReportZip.Part p : all) if (p.name.equals(file)) return new String(p.bytes, StandardCharsets.UTF_8);
        return null;
    }

    @Test
    void eachReportAsksThemAnew() {
        ReportTexts.add("broken.txt", () -> { throw new IllegalStateException("no"); });
        ReportTexts.add("heat.txt", () -> now[0]);
        assertThat(text(report(), "heat.txt")).isEqualTo("nothing yet");
        now[0] = "HOT in the Living room";
        ReportDraft r = report();
        assertThat(text(r, "heat.txt")).startsWith("HOT in the ");
        assertThat(text(r, "heat.txt")).doesNotContain("Living room");
        assertThat(text(r, "broken.txt")).isNull();
        assertThat(r.notes()).contains("broken.txt: failed (IllegalStateException)");
    }
}
