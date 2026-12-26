// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.xgimi.audio;

import static com.google.common.truth.Truth.assertWithMessage;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.Test;

/** Which vendor path a media route plays on, and what a change of it sends and waits for. */
final class MediaPathTest {
    private static List<Integer> l(Integer... p) { return Arrays.asList(p); }

    @Test
    void theVendorPathOfARoute() {
        int S = MediaPath.SPEAKER, A = MediaPath.ARC, B = MediaPath.BT, W = MediaPath.WIRED, U = MediaPath.USB;
        assertWithMessage("stock wires")
                .that(S + " " + A + " " + B + " " + W + " " + U + " " + MediaPath.NONE).isEqualTo("0 2 3 4 6 -1");
        // the tester's case: headphones and the soundbar in the route, in both heap orders
        assertWithMessage("bt before arc").that(MediaPath.heard(l(B, A))).isEqualTo(B);
        assertWithMessage("the optical route alone is path 1")
                .that(MediaPath.heard(l(MediaPath.OPTICAL))).isEqualTo(MediaPath.OPTICAL);
        assertWithMessage("the attached optical jack never beats the speaker")
                .that(MediaPath.heard(l(MediaPath.OPTICAL, MediaPath.SPEAKER))).isEqualTo(MediaPath.SPEAKER);
        assertWithMessage("optical is the stock path 1").that(MediaPath.OPTICAL).isEqualTo(1);
        assertWithMessage("optical and ARC carry the digital format, the speaker does not")
                .that(MediaPath.digital(MediaPath.OPTICAL)
                && MediaPath.digital(A) && !MediaPath.digital(MediaPath.SPEAKER) && !MediaPath.digital(B)).isTrue();
        assertWithMessage("a switch to the optical jack waits the stock 1 s")
                .that(MediaPath.switchDelayMs(MediaPath.SPEAKER, MediaPath.OPTICAL))
                .isEqualTo(MediaPath.STOCK_SWITCH_MS);
        assertWithMessage("and back from it")
                .that(MediaPath.switchDelayMs(MediaPath.OPTICAL, MediaPath.SPEAKER))
                .isEqualTo(MediaPath.STOCK_SWITCH_MS);
        assertWithMessage("arc first in the list, bt still wins").that(MediaPath.heard(l(A, B))).isEqualTo(B);
        assertWithMessage("bt with spdif skipped and arc").that(MediaPath.heard(l(MediaPath.NONE, A, B))).isEqualTo(B);
        assertWithMessage("wired over arc").that(MediaPath.heard(l(A, W))).isEqualTo(W);
        assertWithMessage("usb over arc").that(MediaPath.heard(l(A, U))).isEqualTo(U);
        assertWithMessage("bt over wired").that(MediaPath.heard(l(W, B))).isEqualTo(B);
        assertWithMessage("bt over usb").that(MediaPath.heard(l(U, B))).isEqualTo(B);
        assertWithMessage("wired over usb").that(MediaPath.heard(l(U, W))).isEqualTo(W);
        assertWithMessage("arc over the speaker (no System Audio: {speaker, arc})")
                .that(MediaPath.heard(l(S, A))).isEqualTo(A);
        assertWithMessage("speaker alone").that(MediaPath.heard(l(S))).isEqualTo(S);
        assertWithMessage("speaker and a skipped spdif").that(MediaPath.heard(l(S, MediaPath.NONE))).isEqualTo(S);
        assertWithMessage("nothing known").that(MediaPath.heard(l(MediaPath.NONE))).isEqualTo(MediaPath.NONE);
        assertWithMessage("empty").that(MediaPath.heard(Collections.emptyList())).isEqualTo(MediaPath.NONE);
        assertWithMessage("an unknown wire is no path").that(MediaPath.heard(l(5, 7, 100))).isEqualTo(MediaPath.NONE);

        assertWithMessage("switch start on every change")
                .that(MediaPath.switchStart(S, B) && MediaPath.switchStart(B, S) && MediaPath.switchStart(S, A))
                .isTrue();
        assertWithMessage("no switch start without a path").that(MediaPath.switchStart(A, MediaPath.NONE)).isFalse();
        assertWithMessage("no switch start for the first report or the same path")
                .that(!MediaPath.switchStart(MediaPath.NONE, S)
                && !MediaPath.switchStart(B, B) && !MediaPath.switchStart(B, MediaPath.NONE)).isTrue();
        assertWithMessage("1 s around ARC (stock 50 x 20 ms)").that(MediaPath.switchDelayMs(S, A)).isEqualTo(1000L);
        assertWithMessage("1 s away from ARC").that(MediaPath.switchDelayMs(A, B)).isEqualTo(1000L);
        assertWithMessage("300 ms otherwise (1.0.6)").that(MediaPath.switchDelayMs(B, S)).isEqualTo(300L);
        assertWithMessage("300 ms for the first report")
                .that(MediaPath.switchDelayMs(MediaPath.NONE, A)).isEqualTo(300L);
        assertWithMessage("safety end after the 1 s wait and the 1.5 s check")
                .that(MediaPath.SWITCH_END_SAFETY_MS > MediaPath.STOCK_SWITCH_MS + 1500L).isTrue();
        assertWithMessage("switch start value (Msrv mutes every TV path)").that(MediaPath.SWITCHING).isEqualTo(100);
    }
}
