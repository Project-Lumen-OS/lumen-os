// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

/**
 * Host check of {@link Shown} (sh test/run.sh): while an install job runs, the states it passes through before
 * update_engine starts (the last check, the download's end, an offer a newer build put back) are shown as the install,
 * never as a new offer with its buttons (a tester's X50, 2026-12-01: \"Install now / Later\" came back for 10 s after the
 * download, then the install started by itself). Without a running job every state shows as it is.
 */
public final class ShownTest {
    private static int fails, runs;

    private static void eq(String what, Object want, Object got) {
        runs++;
        if (!want.equals(got)) {
            fails++;
            System.out.println("FAIL " + what + ": want " + want + ", got " + got);
        }
    }

    public static void main(String[] a) {
        for (UpdateState s : UpdateState.values()) {
            eq("no install job: " + s + " as it is", s, Shown.of(s, false));
            eq("no install job: " + s + " not preparing", false, Shown.preparing(s, false));
        }
        UpdateState[] prep = {UpdateState.DOWNLOADED, UpdateState.CHECKING, UpdateState.AVAILABLE};
        for (UpdateState s : prep) {
            eq("install job, " + s + ": preparing", true, Shown.preparing(s, true));
            eq("install job, " + s + ": shown as the install", UpdateState.INSTALLING, Shown.of(s, true));
        }
        // the job's own screens, its end and the states no install passes through stay as they are
        UpdateState[] own = {UpdateState.IDLE, UpdateState.DOWNLOADING, UpdateState.PAUSED, UpdateState.INSTALLING,
                UpdateState.READY, UpdateState.ERROR};
        for (UpdateState s : own) {
            eq("install job, " + s + ": not preparing", false, Shown.preparing(s, true));
            eq("install job, " + s + ": as it is", s, Shown.of(s, true));
        }
        runs++;
        if (prep.length + own.length != UpdateState.values().length) {
            fails++;
            System.out.println("FAIL a new UpdateState needs its place in Shown here");
        }
        System.out.println(fails == 0 ? "shown tests passed=" + runs + " failed=0" : "shown tests failed=" + fails);
        if (fails != 0) System.exit(1);
    }
}
