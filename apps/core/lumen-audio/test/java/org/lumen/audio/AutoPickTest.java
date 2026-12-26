// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.audio;

import static com.google.common.truth.Truth.assertWithMessage;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

/** Where the sound plays with the choice Auto, with the scenes that the rule replays. */
final class AutoPickTest {
    private static List<String> l(String... kinds) { return Arrays.asList(kinds); }

    @Test
    void theStockAutoOutput() {
        String S = OutputDevice.SPEAKER, A = OutputDevice.ARC, B = OutputDevice.BT, W = OutputDevice.WIRED, U = OutputDevice.USB;
        AutoPick p = new AutoPick();
        assertWithMessage("auto, fresh process: A2DP first").that(p.pick(l(S, A, B))).isEqualTo(B);
        assertWithMessage("auto, fresh: wired over USB, ARC, speaker").that(p.pick(l(S, A, U, W))).isEqualTo(W);
        assertWithMessage("auto, fresh: USB over ARC").that(p.pick(l(S, A, U))).isEqualTo(U);
        assertWithMessage("auto, fresh: ARC over the speaker").that(p.pick(l(S, A))).isEqualTo(A);
        assertWithMessage("auto, fresh: the speaker alone").that(p.pick(l(S))).isEqualTo(S);
        assertWithMessage("auto, nothing").that(p.pick(l(null, OutputDevice.OPTICAL))).isNull();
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
        m.chose(OutputDevice.AUTO);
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
        c.chose(OutputDevice.AUTO);
        assertWithMessage("choosing Auto keeps the last accessed device").that(c.pick(l(S, A, B))).isEqualTo(A);
        c.chose(S);
        assertWithMessage("a manual choice clears the last accessed device").that(c.pick(l(S, A, B))).isEqualTo(S);
        AutoPick n = new AutoPick();
        n.added(A, true);
        n.added(OutputDevice.OPTICAL, true);
        n.added("HDMI", true);
        assertWithMessage("SPDIF / unknown never last accessed").that(n.pick(l(S, A, B))).isEqualTo(A);
    }
}
