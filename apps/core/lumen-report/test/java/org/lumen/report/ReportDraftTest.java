// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.report;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

/** A report while it is written: no text goes in as it came, and a cancel ends it at the next step. */
final class ReportDraftTest {
    private boolean canceled;
    private final List<String> steps = new ArrayList<>();
    private final ReportDraft r = new ReportDraft(new File("."), true, new ReportDraft.Progress() {
        @Override public void onStep(int step, int total) { steps.add(step + "/" + total); }

        @Override public boolean isCanceled() { return canceled; }

        @Override public void setProcess(Process p) { }
    });

    @Test
    void everyTextPassesTheScrubber() {
        r.scrubber.addLiteral("Living room", "device-name");
        r.text("settings.txt", "device_name = Living room");
        r.text("hdmi.txt", "nothing");
        List<ReportZip.Part> all = r.parts(ReportZip.Part.text("summary.txt", "s"));
        assertThat(all.stream().map(p -> p.name)).containsExactly("summary.txt", "settings.txt", "hdmi.txt").inOrder();
        assertThat(new String(all.get(1).bytes, StandardCharsets.UTF_8)).doesNotContain("Living room");
        r.drop("settings.txt");                              // the files of a late log helper take the place of the app's own
        assertThat(r.parts(all.get(0)).stream().map(p -> p.name)).containsExactly("summary.txt", "hdmi.txt").inOrder();
    }

    @Test
    void aCancelEndsItAtTheNextStep() throws Exception {
        r.step(1);
        canceled = true;
        assertThrows(CanceledException.class, () -> r.step(2));
        assertThat(steps).containsExactly("1/" + ReportView.STEPS);
    }
}
