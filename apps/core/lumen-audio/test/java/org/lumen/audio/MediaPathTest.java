// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.audio;

import static com.google.common.truth.Truth.assertWithMessage;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.Test;

/** Which vendor path a media route plays on (MediaPath), and the stock rule of the choice Auto (AutoPick) with the scenes it replays. */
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
        assertWithMessage("null").that(MediaPath.heard(null)).isEqualTo(MediaPath.NONE);
        assertWithMessage("an unknown wire is no path").that(MediaPath.heard(l(5, 7, 100))).isEqualTo(MediaPath.NONE);

        assertWithMessage("format again on a switch to arc").that(MediaPath.formatAgain(S, A)).isTrue();
        assertWithMessage("format again on a switch away from arc").that(MediaPath.formatAgain(A, B)).isTrue();
        assertWithMessage("no format on the same path").that(!MediaPath.formatAgain(A, A)).isTrue();
        assertWithMessage("no format at the first report of a boot")
                .that(!MediaPath.formatAgain(MediaPath.NONE, A)).isTrue();
        assertWithMessage("no format without a path").that(!MediaPath.formatAgain(A, MediaPath.NONE)).isTrue();
        // a user report 18:23:40: switch start 0 -> 2 sent the format (.167), path 2 not confirmed yet at the ARC connect (.177)
        assertWithMessage("LR-UGGP7P: no second format at the ARC connect after the switch start")
                .that(!MediaPath.formatOnArc(S, true)).isTrue();
        assertWithMessage("ARC connect before the switch start: the switch sends it")
                .that(!MediaPath.formatOnArc(S, false)).isTrue();
        assertWithMessage("ARC back while the media stays on ARC: format once")
                .that(MediaPath.formatOnArc(A, false)).isTrue();
        assertWithMessage("ARC connect, media on ARC, sent since ARC came: nothing")
                .that(!MediaPath.formatOnArc(A, true)).isTrue();
        assertWithMessage("ARC connect, no path confirmed yet: nothing")
                .that(!MediaPath.formatOnArc(MediaPath.NONE, false)).isTrue();
        assertWithMessage("switch start on every change")
                .that(MediaPath.switchStart(S, B) && MediaPath.switchStart(B, S) && MediaPath.switchStart(S, A))
                .isTrue();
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

    /** Stock Auto (libxgimiaudiopolicy lastAccessDevice, egnForceUse, the fallback chain), AutoPick. */
    @Test
    void theStockAutoOutput() {
        int S = MediaPath.SPEAKER, A = MediaPath.ARC, B = MediaPath.BT, W = MediaPath.WIRED, U = MediaPath.USB;
        AutoPick p = new AutoPick();
        assertWithMessage("auto, fresh process: A2DP first").that(p.pick(l(S, A, B))).isEqualTo(B);
        assertWithMessage("auto, fresh: wired over USB, ARC, speaker").that(p.pick(l(S, A, U, W))).isEqualTo(W);
        assertWithMessage("auto, fresh: USB over ARC").that(p.pick(l(S, A, U))).isEqualTo(U);
        assertWithMessage("auto, fresh: ARC over the speaker").that(p.pick(l(S, A))).isEqualTo(A);
        assertWithMessage("auto, fresh: the speaker alone").that(p.pick(l(S))).isEqualTo(S);
        assertWithMessage("auto, nothing").that(p.pick(l(MediaPath.NONE))).isEqualTo(MediaPath.NONE);
        assertWithMessage("auto, null").that(p.pick(null)).isEqualTo(MediaPath.NONE);
        // headphones on, then the soundbar's ARC comes up: stock plays the soundbar (last accessed)
        p.added(B, true);
        p.added(A, true);
        assertWithMessage("auto: ARC up after Bluetooth takes the sound").that(p.pick(l(S, A, B))).isEqualTo(A);
        p.removed(B);
        p.added(B, true);
        assertWithMessage("auto: Bluetooth connected again takes it back").that(p.pick(l(S, A, B))).isEqualTo(B);
        // HB rig 15:02:55: Bluetooth disconnected in Auto with the soundbar on ARC
        p.removed(B);
        assertWithMessage("auto: Bluetooth gone, the soundbar").that(p.pick(l(S, A))).isEqualTo(A);
        // a removal of another device keeps the last accessed one
        AutoPick q = new AutoPick();
        q.added(B, true);
        q.added(U, true);
        q.removed(B);
        assertWithMessage("auto: another device gone, the last accessed stays")
                .that(q.pick(l(S, A, W, U))).isEqualTo(U);
        // a manual choice keeps playing after Auto is chosen, while it is connected (egnForceUse not reset)
        AutoPick m = new AutoPick();
        m.chose(S);
        m.chose(MediaPath.NONE);
        assertWithMessage("auto after Speaker: the speaker stays with Bluetooth on")
                .that(m.pick(l(S, A, B))).isEqualTo(S);
        m.added(B, false);
        assertWithMessage("a device connected outside Auto changes nothing").that(m.pick(l(S, A, B))).isEqualTo(S);
        m.added(U, true);
        assertWithMessage("a device connected in Auto plays").that(m.pick(l(S, A, B, U))).isEqualTo(U);
        m.removed(U);
        assertWithMessage("and it ended the manual remnant: gone, the fallback").that(m.pick(l(S, A, B))).isEqualTo(B);
        AutoPick f = new AutoPick();
        f.chose(A);
        assertWithMessage("manual output gone: fallback").that(f.pick(l(S, B))).isEqualTo(B);
        assertWithMessage("manual output back later: forgotten, fallback order").that(f.pick(l(S, A, B))).isEqualTo(B);
        AutoPick c = new AutoPick();
        c.added(A, true);
        c.chose(MediaPath.NONE);
        assertWithMessage("choosing Auto keeps the last accessed device").that(c.pick(l(S, A, B))).isEqualTo(A);
        c.chose(S);
        assertWithMessage("a manual choice clears the last accessed device").that(c.pick(l(S, A, B))).isEqualTo(S);
        AutoPick n = new AutoPick();
        n.added(A, true);
        n.added(MediaPath.NONE, true);
        n.added(7, true);
        assertWithMessage("SPDIF / unknown never last accessed").that(n.pick(l(S, A, B))).isEqualTo(A);
        assertWithMessage("fallback chain is the stock one")
                .that(AutoPick.FALLBACK[0] + " " + AutoPick.FALLBACK[1] + " "
                + AutoPick.FALLBACK[2] + " " + AutoPick.FALLBACK[3] + " " + AutoPick.FALLBACK[4]).isEqualTo("3 4 6 2 0");
    }
}
