// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu.sound;

import static com.google.common.truth.Truth.assertWithMessage;

import org.junit.jupiter.api.Test;
import org.lumen.menu.FeatureId;

/** When the rows of the sound output are read again by themselves: eARC was on, the sound on the soundbar, and the page said "Auto, speaker" until the user left it. */
final class OutputRefreshTest {
    private static boolean rising(long[] t) {
        for (int i = 1; i < t.length; i++) if (t[i] <= t[i - 1]) return false;
        return t.length > 0;
    }

    @Test void theRowsAreReadAgainAfterAChange() {
        long[] earc = OutputRefresh.after(FeatureId.SOUND_EARC);
        assertWithMessage("eARC: re-reads in rising order").that(rising(earc)).isTrue();
        assertWithMessage("eARC: the first within 2 s").that(earc[0] <= 2_000).isTrue();
        assertWithMessage("eARC: the last past the 22 s of three ARC renegotiations").that(earc[earc.length - 1] >= 22_000).isTrue();
        assertWithMessage("eARC: no gap over 10 s").that(gaps(earc) <= 10_000).isTrue();
        long[] out = OutputRefresh.after(FeatureId.SOUND_OUTPUT);
        assertWithMessage("output: re-reads in rising order, within 2 s first").that(rising(out) && out[0] <= 2_000).isTrue();
        assertWithMessage("other rows: no re-read")
                .that(OutputRefresh.after(FeatureId.SOUND_FORMAT).length == 0 && OutputRefresh.after(FeatureId.PICTURE_MODE).length == 0).isTrue();
        earc[0] = 99;
        assertWithMessage("the table cannot be changed by a caller").that(OutputRefresh.after(FeatureId.SOUND_EARC)[0] != 99).isTrue();
    }

    @Test void onlyAPageWithTheseRowsIsWatched() {
        assertWithMessage("watch: with the output row").that(OutputRefresh.watch(true, false)).isTrue();
        assertWithMessage("watch: with the eARC row").that(OutputRefresh.watch(false, true)).isTrue();
        assertWithMessage("watch: not without both").that(OutputRefresh.watch(false, false)).isFalse();
        assertWithMessage("calm: short").that(OutputRefresh.CALM_MS > 0 && OutputRefresh.CALM_MS <= 500).isTrue();
    }

    private static long gaps(long[] t) {
        long g = t[0];
        for (int i = 1; i < t.length; i++) g = Math.max(g, t[i] - t[i - 1]);
        return g;
    }
}
