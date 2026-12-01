// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

/** Host check of the update screen in Lumen OS Live: a check and its answer for every state, never a job screen. */
public final class LiveScreenTest {
    private static int fails, runs;

    private static void eq(UpdateState s, LiveScreen want) {
        runs++;
        LiveScreen got = LiveScreen.of(s);
        if (got != want) {
            fails++;
            System.out.println("FAIL " + s + ": want " + want + ", got " + got);
        }
    }

    public static void main(String[] a) {
        eq(UpdateState.IDLE, LiveScreen.CURRENT);
        eq(UpdateState.CHECKING, LiveScreen.CHECKING);
        eq(UpdateState.AVAILABLE, LiveScreen.NEWER);
        // an offer the installed system had paused or downloaded is still only news in Lumen OS Live
        eq(UpdateState.PAUSED, LiveScreen.NEWER);
        eq(UpdateState.DOWNLOADED, LiveScreen.NEWER);
        // only an update job reaches these; in Lumen OS Live none runs, so they show the running version
        eq(UpdateState.DOWNLOADING, LiveScreen.CURRENT);
        eq(UpdateState.INSTALLING, LiveScreen.CURRENT);
        eq(UpdateState.READY, LiveScreen.CURRENT);
        eq(UpdateState.ERROR, LiveScreen.ERROR);
        runs++;
        if (UpdateState.values().length != 9) {
            fails++;
            System.out.println("FAIL a new UpdateState needs its Lumen OS Live screen here");
        }
        System.out.println(fails == 0 ? "live screen tests passed=" + runs + " failed=0" : "live screen tests failed=" + fails);
        if (fails != 0) System.exit(1);
    }
}
