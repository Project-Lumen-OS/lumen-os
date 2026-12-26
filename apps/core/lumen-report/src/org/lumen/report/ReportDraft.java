// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.report;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * A report while it is written: the files that go into it, a note about every section, the scrubber that every line passes, and the
 * user's Cancel. The sections add to it; {@link ReportCollector} makes the zip of it.
 */
final class ReportDraft {
    interface Progress {
        void onStep(int step, int total);

        boolean isCanceled();

        /** The running child process (logcat / getprop) so that a cancel can destroy it at once; null = none. */
        void setProcess(Process p);
    }

    final File dir;
    /** the user asked for it, else a crash or a stop did ({@link ReportKind}) */
    final boolean manual;
    final Scrubber scrubber = new Scrubber();
    private final List<ReportZip.Part> parts = new ArrayList<>();
    private final StringBuilder notes = new StringBuilder();
    private final Progress progress;

    ReportDraft(File dir, boolean manual, Progress progress) {
        this.dir = dir;
        this.manual = manual;
        this.progress = progress;
    }

    void step(int n) throws CanceledException {
        stopIfCanceled();
        progress.onStep(n, ReportView.STEPS);
    }

    boolean canceled() { return progress.isCanceled(); }

    void stopIfCanceled() throws CanceledException { if (canceled()) throw new CanceledException(); }

    /** The running child process, so that a cancel can destroy it at once; null = none. */
    void process(Process p) { progress.setProcess(p); }

    /** A line about a section for summary.txt. */
    void note(String s) { notes.append(s).append('\n'); }

    String notes() { return notes.toString(); }

    /** A section of text; it passes the scrubber here. */
    void text(String name, String text) { parts.add(ReportZip.Part.text(name, scrubber.scrubText(text))); }

    /** A section whose lines have passed the scrubber already. */
    void add(ReportZip.Part p) { parts.add(p); }

    void drop(String name) { parts.removeIf(p -> p.name.equals(name)); }

    /** What goes into the zip, {@code first} in front. */
    List<ReportZip.Part> parts(ReportZip.Part first) {
        List<ReportZip.Part> all = new ArrayList<>();
        all.add(first);
        all.addAll(parts);
        return all;
    }
}
