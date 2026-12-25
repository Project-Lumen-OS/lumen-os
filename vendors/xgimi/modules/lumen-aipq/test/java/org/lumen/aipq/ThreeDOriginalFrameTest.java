// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.aipq;

import static com.google.common.truth.Truth.assertThat;
import static org.lumen.aipq.PictureHold.FAILED;
import static org.lumen.aipq.PictureHold.SAME;
import static org.lumen.aipq.PictureHold.SKIPPED;
import static org.lumen.aipq.PictureHold.WRITTEN;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Turn off Original frame rate in 3D: the stock refuses 3D while it is on. The option switches it off for the film and gives it back afterwards. */
final class ThreeDOriginalFrameTest {
    private static final int OFF = 0, MEDIUM = 2, ORIGINAL = 4;

    private final Kept kept = new Kept();
    private final List<String> calls = new ArrayList<>();
    private ThreeDOriginalFrame option = new ThreeDOriginalFrame(kept);

    /** The row of the vendor. It may refuse to go off or on, or not answer. Ultra 120 Hz forbids the original frame rate. */
    private int row = ORIGINAL;
    private boolean staysOn, staysOff, gone, ultra120;
    private final ThreeDOriginalFrame.Frame frame = new ThreeDOriginalFrame.Frame(() -> {
        calls.add("?");
        if (gone) throw new IllegalStateException("gone");
        return row;
    }, v -> {
        calls.add("=" + v);
        if (v == ORIGINAL ? !staysOff : !staysOn) row = v;
    }, OFF, ORIGINAL, () -> ultra120);

    @BeforeEach
    void on() { assertThat(option.option(true)).isTrue(); }

    private void called(String... what) {
        assertThat(calls).containsExactlyElementsIn(what).inOrder();
        calls.clear();
    }

    private void starts3d() {
        assertThat(option.before3d(frame)).isEqualTo(WRITTEN);
        assertThat(option.owes()).isTrue();
        calls.clear();
    }

    @Test
    void withoutTheOptionNothingHappens() {
        option.option(false);
        for (ThreeDOriginalFrame o : new ThreeDOriginalFrame[] {option, new ThreeDOriginalFrame(new Kept()), new ThreeDOriginalFrame(null)}) {
            assertThat(o.on()).isFalse();
            assertThat(o.before3d(frame)).isEqualTo(SKIPPED);
            assertThat(o.look(true, frame)).isEqualTo(SKIPPED);
            assertThat(o.look(false, frame)).isEqualTo(SKIPPED);
        }
        called();
        assertThat(row).isEqualTo(ORIGINAL);
    }

    @Test
    void itGoesOffForTheFilmAndComesBack() {
        assertThat(option.before3d(frame)).isEqualTo(WRITTEN);
        called("?", "=0", "?");
        assertThat(option.before3d(frame)).isEqualTo(SAME);                        // from side by side to top and bottom
        called("?");
        assertThat(option.look(true, frame)).isEqualTo(SKIPPED);
        assertThat(option.look(null, frame)).isEqualTo(SKIPPED);                   // nobody knows whether 3D is on
        called();
        assertThat(option.look(false, frame)).isEqualTo(WRITTEN);
        called("?", "=4", "?");
        assertThat(row).isEqualTo(ORIGINAL);
        assertThat(option.owes()).isFalse();
        assertThat(option.look(false, frame)).isEqualTo(SKIPPED);
        called();
    }

    @Test
    void anotherMotionLevelStays() {
        for (int level : new int[] {OFF, MEDIUM}) {
            row = level;
            assertThat(option.before3d(frame)).isEqualTo(SAME);
            assertThat(option.look(false, frame)).isEqualTo(SKIPPED);
            assertThat(row).isEqualTo(level);
        }
        assertThat(calls).doesNotContain("=0");
        assertThat(option.before3d(null)).isEqualTo(SKIPPED);                      // a model without the row
        assertThat(option.look(false, null)).isEqualTo(SKIPPED);
    }

    /** It is the user's value, and Lumen OS only borrowed it. */
    @Test
    void whatWasTakenComesBackAfterARestartAndWithoutTheOption() {
        starts3d();
        option = new ThreeDOriginalFrame(kept);
        assertThat(option.look(false, frame)).isEqualTo(WRITTEN);
        assertThat(row).isEqualTo(ORIGINAL);
        starts3d();
        option.option(false);
        assertThat(option.look(false, frame)).isEqualTo(WRITTEN);
        assertThat(row).isEqualTo(ORIGINAL);
        assertThat(option.before3d(frame)).isEqualTo(SKIPPED);
    }

    @Test
    void whatTheUserPicksMeanwhileStays() {
        for (int picked : new int[] {MEDIUM, ORIGINAL}) {
            row = ORIGINAL;
            starts3d();
            row = picked;
            assertThat(option.look(false, frame)).isEqualTo(SAME);
            called("?");
            assertThat(option.owes()).isFalse();
        }
        starts3d();
        ultra120 = true;                                                           // also the user's own
        assertThat(option.look(false, frame)).isEqualTo(SKIPPED);
        called("?");
        assertThat(option.owes()).isFalse();
        assertThat(row).isEqualTo(OFF);
    }

    /** The power went right after the switch, before it was written down what the row says then. */
    @Test
    void whatIsNotKnownOfTheRowIsNoChoiceOfTheUser() {
        starts3d();
        kept.values.remove(ThreeDOriginalFrame.LEFT);
        assertThat(option.look(false, frame)).isEqualTo(WRITTEN);
        starts3d();
        kept.unreadable = ThreeDOriginalFrame.LEFT;
        row = MEDIUM;
        assertThat(option.look(false, frame)).isEqualTo(WRITTEN);
        assertThat(row).isEqualTo(ORIGINAL);
    }

    @Test
    void aVendorThatRefusesIsAskedAgain() {
        staysOn = true;
        assertThat(option.before3d(frame)).isEqualTo(FAILED);
        assertThat(option.owes()).isFalse();
        staysOn = false;
        starts3d();
        staysOff = true;
        assertThat(option.look(false, frame)).isEqualTo(FAILED);
        assertThat(option.owes()).isTrue();
        gone = true;
        assertThat(option.look(false, frame)).isEqualTo(FAILED);
        assertThat(option.owes()).isTrue();
        staysOff = gone = false;
        assertThat(option.look(false, frame)).isEqualTo(WRITTEN);
        assertThat(option.owes()).isFalse();
        gone = true;
        assertThat(option.before3d(frame)).isEqualTo(FAILED);
        assertThat(option.owes()).isFalse();
    }

    /** What cannot be written down could not come back after a crash. */
    @Test
    void whatCannotBeKeptIsNotTaken() {
        for (String key : new String[] {ThreeDOriginalFrame.OWED, ThreeDOriginalFrame.LEFT}) {
            kept.refuses = key;
            assertThat(option.before3d(frame)).isEqualTo(FAILED);
            called("?");
            kept.refuses = null;
            option.look(false, frame);
            assertThat(option.owes()).isFalse();
            assertThat(calls).doesNotContain("=4");
            calls.clear();
        }
        kept.refuses = "";
        assertThat(option.option(false)).isFalse();
        kept.refuses = null;
        kept.forgets = true;
        assertThat(option.option(false)).isFalse();
        kept.broken = true;
        assertThat(option.option(true)).isFalse();
        assertThat(option.on()).isFalse();
        assertThat(new ThreeDOriginalFrame(null).option(true)).isFalse();
    }
}
