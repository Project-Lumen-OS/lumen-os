// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu.sound;

import org.lumen.menu.FeatureId;

/**
 * The sound output rows read again on their own (a tester: eARC on, the sound on the soundbar, the output page still
 * "Auto, speaker" until he left it): the re-read times after eARC and output changes.
 */
public final class OutputRefreshTest {
    private static int bad;

    private static void ok(String what, boolean c) {
        System.out.println((c ? "ok   " : "FAIL ") + what);
        if (!c) bad++;
    }

    private static boolean rising(long[] t) {
        for (int i = 1; i < t.length; i++) if (t[i] <= t[i - 1]) return false;
        return t.length > 0;
    }

    public static void main(String[] a) {
        long[] earc = OutputRefresh.after(FeatureId.SOUND_EARC);
        ok("eARC: re-reads in rising order", rising(earc));
        ok("eARC: the first within 2 s", earc[0] <= 2_000);
        ok("eARC: the last past the 22 s of three ARC renegotiations", earc[earc.length - 1] >= 22_000);
        ok("eARC: no gap over 10 s", gaps(earc) <= 10_000);
        long[] out = OutputRefresh.after(FeatureId.SOUND_OUTPUT);
        ok("output: re-reads in rising order, within 2 s first", rising(out) && out[0] <= 2_000);
        ok("other rows: no re-read", OutputRefresh.after(FeatureId.SOUND_FORMAT).length == 0
                && OutputRefresh.after(FeatureId.PICTURE_MODE).length == 0);
        earc[0] = 99;
        ok("the table cannot be changed by a caller", OutputRefresh.after(FeatureId.SOUND_EARC)[0] != 99);
        ok("watch: with the output row", OutputRefresh.watch(true, false));
        ok("watch: with the eARC row", OutputRefresh.watch(false, true));
        ok("watch: not without both", !OutputRefresh.watch(false, false));
        ok("calm: short", OutputRefresh.CALM_MS > 0 && OutputRefresh.CALM_MS <= 500);
        if (bad > 0) { System.out.println("FAIL OutputRefreshTest: " + bad); System.exit(1); }
        System.out.println("ok   OutputRefreshTest");
    }

    private static long gaps(long[] t) {
        long g = t[0];
        for (int i = 1; i < t.length; i++) g = Math.max(g, t[i] - t[i - 1]);
        return g;
    }
}
