// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.eyeguard;

import static com.google.common.truth.Truth.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

/** The one action of the app: its own black window over the picture and away again, believed only when it is seen. */
final class EnforceTest {
    /** The window and the eye protection mode of the vendor. */
    private static final class Screen implements Enforce.Hal {
        final List<String> calls = new ArrayList<>();
        boolean shown = true, obeys = true, saysYes = true;
        /** What does not answer. */
        String broken = "";
        int mode;

        private void call(String what) {
            calls.add(what);
            if (what.equals(broken)) throw new IllegalStateException("gone");
        }

        @Override public int mode() {
            call("mode");
            return mode;
        }

        @Override public boolean pictureShown() {
            call("look");
            return shown;
        }

        @Override public boolean coverPicture() {
            call("cover");
            if (obeys) shown = false;
            return saysYes;
        }

        @Override public boolean uncoverPicture() {
            call("uncover");
            if (obeys) shown = true;
            return saysYes;
        }
    }

    private final Screen screen = new Screen();

    private void is(Enforce.Outcome o, String result, String... calls) {
        assertThat(o.toString()).isEqualTo(result);
        assertThat(screen.calls).containsExactlyElementsIn(calls).inOrder();
        screen.calls.clear();
    }

    /** Only the mode that turns the whole picture off needs no mask. A mode that nobody knows is taken for the other one. */
    @Test
    void theModeOfTheUserIsOnlyRead() {
        screen.mode = 1;
        is(Enforce.run(screen, Action.MODE), "ALREADY_SAFE (127 -> 1 (full screen, the user's choice))", "mode");
        for (int mode : new int[] {0, 7, -1}) {
            screen.mode = mode;
            is(Enforce.run(screen, Action.MODE), "EYE_FOLLOW (127 -> " + mode + " (eye follow without a mask; the mode is not written))", "mode");
        }
        screen.broken = "mode";
        is(Enforce.run(screen, Action.MODE), "HAL_ERROR (127 getHumanDetectMode: java.lang.IllegalStateException: gone)", "mode");
        assertThat(screen.shown).isTrue();
    }

    @Test
    void thePictureIsCoveredAndLookedAt() {
        is(Enforce.run(screen, Action.COVER), "SWITCHED (cover: picture shown, cover -> true, picture covered; mode: 127 -> 0)", "look", "cover", "look", "mode");
        assertThat(screen.shown).isFalse();
        is(Enforce.run(screen, Action.COVER), "ALREADY_SAFE (cover: picture covered, cover -> true, picture covered; mode: 127 -> 0)", "look", "cover", "look", "mode");
        screen.broken = "mode";                                                    // for the log only
        is(Enforce.run(screen, Action.COVER), "ALREADY_SAFE (cover: picture covered, cover -> true, picture covered; mode: 127 getHumanDetectMode: java.lang.IllegalStateException: gone)",
                "look", "cover", "look", "mode");
    }

    /** Android may start the window later than it is wanted no more, so both are said every time. */
    @Test
    void thePictureComesBackAndIsLookedAt() {
        screen.shown = false;
        is(Enforce.run(screen, Action.UNCOVER), "SWITCHED (picture covered, remove -> true, picture shown)", "look", "uncover", "look");
        assertThat(screen.shown).isTrue();
        is(Enforce.run(screen, Action.UNCOVER), "ALREADY_SAFE (picture shown, remove -> true, picture shown)", "look", "uncover", "look");
    }

    @Test
    void aWindowThatDoesNotObeyIsNoSuccess() {
        screen.obeys = false;
        is(Enforce.run(screen, Action.COVER), "NOT_ACCEPTED (cover: picture shown, cover -> true, picture shown; mode: 127 -> 0)", "look", "cover", "look", "mode");
        screen.shown = false;
        is(Enforce.run(screen, Action.UNCOVER), "NOT_ACCEPTED (picture covered, remove -> true, picture covered)", "look", "uncover", "look");
        screen.obeys = true;
        screen.saysYes = false;
        is(Enforce.run(screen, Action.UNCOVER), "NOT_ACCEPTED (picture covered, remove -> false, picture shown)", "look", "uncover", "look");
        is(Enforce.run(screen, Action.COVER), "NOT_ACCEPTED (cover: picture shown, cover -> false, picture covered; mode: 127 -> 0)", "look", "cover", "look", "mode");
    }

    @Test
    void anErrorIsNoSuccess() {
        screen.broken = "look";
        is(Enforce.run(screen, Action.COVER), "HAL_ERROR (cover: java.lang.IllegalStateException: gone; mode: 127 -> 0)", "look", "mode");
        screen.broken = "cover";
        is(Enforce.run(screen, Action.COVER), "HAL_ERROR (cover: picture shown, cover, java.lang.IllegalStateException: gone; mode: 127 -> 0)", "look", "cover", "mode");
        screen.shown = false;
        screen.broken = "uncover";
        is(Enforce.run(screen, Action.UNCOVER), "HAL_ERROR (picture covered, remove, java.lang.IllegalStateException: gone)", "look", "uncover");
    }
}
