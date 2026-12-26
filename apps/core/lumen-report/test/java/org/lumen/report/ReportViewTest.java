// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.report;

import static com.google.common.truth.Truth.assertWithMessage;

import java.util.Arrays;
import java.util.Collections;

import org.junit.jupiter.api.Test;

/** The report screen: its states, actions, the first focus, BACK, the bar and the last report. */
final class ReportViewTest {
    private static void check(boolean ok, String what) {
        assertWithMessage(what).that(ok).isTrue();
    }

    /** The report screen A (ReportView): screens, actions, the first focus, BACK, the bar and the last report. */
    @Test void everyState() {
        ReportView v = ReportView.of(ReportState.IDLE, false);
        check(v.screen == ReportView.Screen.START, "idle shows the start screen");
        check(v.focus == ReportView.Action.SEND, "the focus starts on Send report");
        check(v.actions.equals(java.util.Arrays.asList(ReportView.Action.SEND, ReportView.Action.NOTE,
                ReportView.Action.DETAILS, ReportView.Action.CLOSE)), "start: send, what happened, what is in it, close");
        check(v.back() == ReportView.Back.LEAVE, "back on start leaves");
        ReportView d = ReportView.of(ReportState.IDLE, true);
        check(d.screen == ReportView.Screen.DETAILS && d.focus == ReportView.Action.BACK
                && d.actions.equals(java.util.Collections.singletonList(ReportView.Action.BACK)), "details: only Back, focused");
        check(d.back() == ReportView.Back.START, "back on details returns to start");
        check(ReportView.returnFocus(ReportView.Screen.DETAILS) == ReportView.Action.DETAILS, "back from details lands on its row");
        check(ReportView.returnFocus(ReportView.Screen.DONE) == ReportView.Action.SEND, "back from the code lands on Send");
        for (ReportState st : new ReportState[] {ReportState.COLLECTING, ReportState.UPLOADING}) {
            ReportView p = ReportView.of(st, true);
            check(p.screen == ReportView.Screen.PROGRESS && p.focus == ReportView.Action.CANCEL, st + ": progress, Cancel focused");
            check(p.back() == ReportView.Back.CANCEL, st + ": back stops the report");
        }
        ReportView done = ReportView.of(ReportState.DONE, false);
        check(done.screen == ReportView.Screen.DONE && done.focus == ReportView.Action.DONE, "done: the code and Done");
        check(done.back() == ReportView.Back.START, "back on the code returns to start");
        ReportView q = ReportView.of(ReportState.QUEUED, false);
        check(q.screen == ReportView.Screen.QUEUED && q.focus == ReportView.Action.CLOSE, "offline: queued, Close");
        ReportView f = ReportView.of(ReportState.FAILED, false);
        check(f.screen == ReportView.Screen.FAILED && f.focus == ReportView.Action.RETRY
                && f.actions.equals(java.util.Arrays.asList(ReportView.Action.RETRY, ReportView.Action.CLOSE)), "failed: Try again first, Close");
        check(ReportView.of(null, false).screen == ReportView.Screen.START, "no state is the start screen");
        check(ReportView.progress(ReportState.COLLECTING, 1, 9, 0, 0) == 0f, "collecting step 1 starts empty");
        check(Math.abs(ReportView.progress(ReportState.COLLECTING, 9, 9, 0, 0) - 0.7f * 8 / 9) < 1e-6, "collecting fills 70 %");
        check(ReportView.progress(ReportState.COLLECTING, 20, 9, 0, 0) < 0.7f, "a step past the end stays below sending");
        check(ReportView.progress(ReportState.UPLOADING, 0, 0, 0, 100) == 0.7f, "sending starts at 70 %");
        check(Math.abs(ReportView.progress(ReportState.UPLOADING, 0, 0, 50, 100) - 0.85f) < 1e-6, "sending half way");
        check(ReportView.progress(ReportState.UPLOADING, 0, 0, 500, 100) == 1f, "sent never beyond full");
        check(ReportView.progress(ReportState.DONE, 3, 9, 1, 1) == 0f, "no bar outside a running report");
        check(ReportView.step(0, 9) == 1 && ReportView.step(12, 9) == 9 && ReportView.step(3, 0) == 1, "shown step 1..n");
        // a page that stands at step 3 looks stuck: the helper's wait, its system log and the kept starts are own steps
        check(ReportView.STEP_HELPER < ReportView.STEP_SYSTEM_LOG && ReportView.STEP_SYSTEM_LOG < ReportView.STEP_KEPT_STARTS
                && ReportView.STEP_KEPT_STARTS < ReportView.STEP_KERNEL && ReportView.STEP_ZIP == ReportView.STEPS,
                "the log helper, the system log and the kept starts are three steps, in order, the zip the last");
        int[] order = {ReportView.STEP_PERSONAL, ReportView.STEP_PROPS, ReportView.STEP_HELPER, ReportView.STEP_SYSTEM_LOG,
                ReportView.STEP_KEPT_STARTS, ReportView.STEP_KERNEL, ReportView.STEP_PREVIOUS_BOOT, ReportView.STEP_SECTIONS,
                ReportView.STEP_DROPBOX, ReportView.STEP_EXITS, ReportView.STEP_ZIP};
        boolean ascending = true;
        for (int i = 0; i < order.length; i++) ascending &= order[i] == i + 1;
        check(ascending && order.length == ReportView.STEPS, "every step once, 1..STEPS");
        check(!ReportView.newerIsAuto("LR-AAAA", 5, "LR-BBBB", 4), "the newer manual report is named");
        check(ReportView.newerIsAuto("LR-AAAA", 5, "LR-BBBB", 6), "the newer automatic report is named");
        check(ReportView.newerIsAuto(null, 0, "LR-BBBB", 6), "only an automatic one");
        check(!ReportView.newerIsAuto("LR-AAAA", 5, null, 9), "an automatic time without a code is none");
    }
}
