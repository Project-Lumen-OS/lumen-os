// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.eye;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * The switch of the eye protection has three readers: the vendor that lowers the light, the stock's own service by a property, and the
 * installer by another one. The fault is that one of them believes in a protection that is off, so all three follow what the vendor says.
 */
public final class EyeSequencesTest {
    private final List<String> sent = new ArrayList<>();
    private final Map<String, String> props = new HashMap<>();
    private boolean on, stubborn;
    private int mode = EyeHal.EYE_MODE_FULL;
    private final EyeHal vendor = new EyeHal() {
        @Override public boolean eyeSwitch() { return on; }

        @Override public int eyeMode() {
            sent.add("mode?");
            return mode;
        }

        @Override public boolean eyeSwitchSet(boolean to) {
            sent.add("switch " + to);
            if (!stubborn) on = to;
            return true;
        }

        @Override public boolean eyeModeSet(int to) {
            sent.add("mode " + to);
            if (!stubborn) mode = to;
            return true;
        }
    };

    @Test
    void theSwitchGoesToTheVendorAndToBothCopies() throws Exception {
        for (boolean to : new boolean[] {true, false}) {
            sent.clear();
            assertThat(EyeSequences.eyeSet(vendor, props::put, to)).isEqualTo(to);
            assertThat(sent).containsExactly("switch " + to, "mode?").inOrder();
            assertThat(props).containsExactly(EyeSequences.EYE_PROP, "" + to, EyeSequences.EYE_STATE_PROP, to ? "1" : "0");
        }
    }

    /** The vendor says yes and stays off: the row and the installer hear that it is off. */
    @Test
    void aProtectionThatTheVendorDidNotTurnOnIsNotClaimed() throws Exception {
        stubborn = true;
        assertThat(EyeSequences.eyeSet(vendor, props::put, true)).isFalse();
        assertThat(props).containsEntry(EyeSequences.EYE_STATE_PROP, "0");
        assertThat(EyeSequences.eyeMode(vendor, EyeHal.EYE_MODE_FOLLOW)).isEqualTo(EyeHal.EYE_MODE_FULL);
    }

    /** Another system on the same unit has turned it on or off since: the property of this one follows at the start, and the vendor is only read. */
    @Test
    void thePropertyFollowsTheVendorAtTheStart() throws Exception {
        String[][] had = {{"true", "true", null}, {"true", " true\n", null}, {"true", "false", "true"}, {"true", "", "true"}, {"true", null, "true"}, {"false", "false", null}, {"false", "true", "false"},
                {"false", null, "false"}};
        for (String[] h : had) {
            on = Boolean.parseBoolean(h[0]);
            props.clear();
            assertThat(EyeSequences.eyePropFollow(vendor, props::put, h[1])).isEqualTo(on);
            assertWithMessage(h[0] + ", had " + h[1]).that(props.get(EyeSequences.EYE_PROP)).isEqualTo(h[2]);
            assertThat(props).containsEntry(EyeSequences.EYE_STATE_PROP, on ? "1" : "0");
        }
        assertThat(sent).isEmpty();
    }

    /** A copy that Android does not take is no reason to lose the answer. */
    @Test
    void theAnswerDoesNotHangOnTheCopy() throws Exception {
        on = true;
        assertThat(EyeSequences.eyeSwitch(vendor, (key, value) -> { throw new IllegalStateException("denied"); })).isTrue();
    }

    @Test
    void theModeIsTheOneTheVendorHas() throws Exception {
        for (int m : new int[] {EyeHal.EYE_MODE_FOLLOW, EyeHal.EYE_MODE_FULL}) assertThat(EyeSequences.eyeMode(vendor, m)).isEqualTo(m);
        assertThat(sent).containsExactly("mode 0", "mode?", "mode 1", "mode?").inOrder();
    }
}
