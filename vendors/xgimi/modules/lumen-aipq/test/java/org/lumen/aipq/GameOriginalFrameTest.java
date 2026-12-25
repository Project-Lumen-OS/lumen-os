// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.aipq;

import static com.google.common.truth.Truth.assertThat;
import static org.lumen.aipq.PictureHold.FAILED;
import static org.lumen.aipq.PictureHold.SAME;
import static org.lumen.aipq.PictureHold.SKIPPED;
import static org.lumen.aipq.PictureHold.WRITTEN;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Allow original frame rate in game mode: the vendor has a game picture of its own for each input and signal, without the original frame rate. With
 * the option on it gets the user's, and its own value comes back when the option goes.
 */
final class GameOriginalFrameTest {
    private static final int OFF = 0, LOW = 1, SPORT = 2, HIGH = 3, ORIGINAL = 4;
    private final String hdmi2 = GameOriginalFrame.where(2, 0), hdmi2Hdr = GameOriginalFrame.where(2, 1), hdmi1 = GameOriginalFrame.where(1, 0);

    private final Kept kept = new Kept();
    private final List<String> calls = new ArrayList<>();
    private GameOriginalFrame option = new GameOriginalFrame(kept);

    /** The motion level of each picture. */
    private final Map<String, Integer> pictures = new HashMap<>();
    private String screen;
    private boolean refuses, gone, ultra120;
    /** What the vendor makes of the original frame rate, when it is not what it was asked for. */
    private Integer makesOfIt;
    private final ThreeDOriginalFrame.Frame row = new ThreeDOriginalFrame.Frame(() -> {
        calls.add("?");
        if (gone) throw new IllegalStateException("gone");
        return pictures.getOrDefault(screen, OFF);
    }, v -> {
        calls.add("=" + v);
        if (!refuses) pictures.put(screen, v == ORIGINAL && makesOfIt != null ? makesOfIt : v);
    }, OFF, ORIGINAL, () -> ultra120);

    @BeforeEach
    void on() { assertThat(option.option(true)).isTrue(); }

    private void called(String... what) {
        assertThat(calls).containsExactlyElementsIn(what).inOrder();
        calls.clear();
    }

    /** The user's picture is on the screen, with this motion level. */
    private int watches(String where, int level) {
        screen = "user " + where;
        pictures.put(screen, level);
        return option.look(false, where, row);
    }

    /** The game mode is on, and the vendor has loaded its game picture. */
    private int plays(String where) {
        screen = "game " + where;
        return option.look(true, where, row);
    }

    private int game(String where) { return pictures.getOrDefault("game " + where, OFF); }

    @Test
    void withoutTheOptionNothingIsReadOrKept() {
        for (GameOriginalFrame o : new GameOriginalFrame[] {new GameOriginalFrame(new Kept()), new GameOriginalFrame(null)}) {
            option = o;
            assertThat(o.on()).isFalse();
            assertThat(watches(hdmi2, ORIGINAL)).isEqualTo(SKIPPED);
            assertThat(plays(hdmi2)).isEqualTo(SKIPPED);
            assertThat(o.busy()).isFalse();
        }
        called();
    }

    @Test
    void theUsersOriginalFrameRateGoesIntoTheGamePicture() {
        assertThat(watches(hdmi2, ORIGINAL)).isEqualTo(SAME);
        called("?");
        assertThat(plays(hdmi2)).isEqualTo(WRITTEN);
        called("?", "=4", "?");
        assertThat(game(hdmi2)).isEqualTo(ORIGINAL);
        assertThat(plays(hdmi2)).isEqualTo(SAME);
        called("?");
        pictures.put("game " + hdmi2, SPORT);                                      // the vendor has loaded its picture again
        assertThat(plays(hdmi2)).isEqualTo(WRITTEN);
        assertThat(watches(hdmi2, ORIGINAL)).isEqualTo(SAME);                      // after the game the vendor loads the user's
        assertThat(calls).doesNotContain("=2");
        assertThat(pictures.get("user " + hdmi2)).isEqualTo(ORIGINAL);

        assertThat(option.option(false)).isTrue();
        assertThat(option.busy()).isTrue();
        calls.clear();
        assertThat(plays(hdmi2)).isEqualTo(WRITTEN);
        called("?", "=2", "?");
        assertThat(game(hdmi2)).isEqualTo(SPORT);
        assertThat(option.busy()).isFalse();
        assertThat(plays(hdmi2)).isEqualTo(SKIPPED);
        called();
    }

    /** Only the original frame rate is one for games, the other levels cost time. */
    @Test
    void anotherLevelOfTheUserStaysOutOfTheGame() {
        for (int level : new int[] {OFF, LOW, HIGH}) {
            assertThat(watches(hdmi2, level)).isEqualTo(SAME);
            assertThat(option.keeps(hdmi2)).isFalse();
            calls.clear();
            assertThat(plays(hdmi2)).isEqualTo(SKIPPED);
            called();
        }
    }

    @Test
    void eachInputAndSignalHasItsOwn() {
        watches(hdmi2, ORIGINAL);
        for (String other : new String[] {hdmi1, hdmi2Hdr}) assertThat(plays(other)).isEqualTo(SKIPPED);
        watches(hdmi1, ORIGINAL);
        plays(hdmi2);
        plays(hdmi1);
        option.option(false);
        assertThat(plays(hdmi1)).isEqualTo(WRITTEN);
        assertThat(game(hdmi1)).isEqualTo(OFF);
        assertThat(game(hdmi2)).isEqualTo(ORIGINAL);
        assertThat(option.busy()).isTrue();
        assertThat(plays(hdmi2)).isEqualTo(WRITTEN);
        assertThat(option.busy()).isFalse();
    }

    @Test
    void aUserWhoGivesItUpGivesTheGameItsOwnValueBack() {
        watches(hdmi2, ORIGINAL);
        plays(hdmi2);
        watches(hdmi2, LOW);
        assertThat(plays(hdmi2)).isEqualTo(WRITTEN);
        assertThat(game(hdmi2)).isEqualTo(OFF);
    }

    @Test
    void aGamePictureThatHasChangedMeanwhileStays() {
        watches(hdmi2, ORIGINAL);
        plays(hdmi2);
        option.option(false);
        pictures.put("game " + hdmi2, HIGH);
        calls.clear();
        assertThat(plays(hdmi2)).isEqualTo(SAME);
        called("?");
        assertThat(option.owes(hdmi2)).isFalse();
        assertThat(option.busy()).isFalse();
    }

    @Test
    void whatIsOwedOutlivesTheApp() {
        watches(hdmi2, ORIGINAL);
        plays(hdmi2);
        option = new GameOriginalFrame(kept);
        assertThat(option.keeps(hdmi2)).isTrue();
        assertThat(option.owes(hdmi2)).isTrue();
        option.option(false);
        assertThat(plays(hdmi2)).isEqualTo(WRITTEN);
        assertThat(game(hdmi2)).isEqualTo(OFF);
    }

    /** Off is right when nobody knows what it was. */
    @Test
    void aValueThatWasNotKeptIsOff() {
        ThreeDOriginalFrame.Frame other = new ThreeDOriginalFrame.Frame(() -> pictures.getOrDefault(screen, OFF), v -> pictures.put(screen, v), LOW, ORIGINAL, () -> false);
        watches(hdmi2, ORIGINAL);
        plays(hdmi2);
        option.option(false);
        kept.unreadable = GameOriginalFrame.LEFT;
        assertThat(option.look(true, hdmi2, other)).isEqualTo(WRITTEN);
        assertThat(game(hdmi2)).isEqualTo(LOW);
    }

    /** The stock refuses it beside Ultra 120 Hz. */
    @Test
    void ultra120Wins() {
        watches(hdmi2, ORIGINAL);
        ultra120 = true;
        calls.clear();
        assertThat(plays(hdmi2)).isEqualTo(SKIPPED);
        called("?");
        assertThat(option.owes(hdmi2)).isFalse();
    }

    @Test
    void aVendorThatDoesNotTakeItKeepsItsOwnValue() {
        watches(hdmi2, ORIGINAL);
        refuses = true;
        calls.clear();
        assertThat(plays(hdmi2)).isEqualTo(FAILED);
        called("?", "=4", "?");
        assertThat(option.owes(hdmi2)).isFalse();
        refuses = false;
        pictures.put("game " + hdmi2, SPORT);
        makesOfIt = OFF;
        assertThat(plays(hdmi2)).isEqualTo(FAILED);
        called("?", "=4", "?", "=2");
        assertThat(game(hdmi2)).isEqualTo(SPORT);
        assertThat(option.owes(hdmi2)).isFalse();
        option.option(false);
        assertThat(option.busy()).isFalse();
    }

    @Test
    void aVendorThatDoesNotTakeItBackIsAskedAgain() {
        watches(hdmi2, ORIGINAL);
        plays(hdmi2);
        option.option(false);
        refuses = true;
        assertThat(plays(hdmi2)).isEqualTo(FAILED);
        assertThat(option.owes(hdmi2)).isTrue();
        refuses = false;
        assertThat(plays(hdmi2)).isEqualTo(WRITTEN);
        assertThat(option.owes(hdmi2)).isFalse();
    }

    @Test
    void whatIsNotKnownIsLeftAlone() {
        watches(hdmi2, ORIGINAL);
        calls.clear();
        assertThat(option.look(null, hdmi2, row)).isEqualTo(SKIPPED);
        assertThat(option.look(true, null, row)).isEqualTo(SKIPPED);
        assertThat(option.look(true, hdmi2, null)).isEqualTo(SKIPPED);
        called();
        gone = true;
        assertThat(plays(hdmi2)).isEqualTo(FAILED);
        assertThat(watches(hdmi2, ORIGINAL)).isEqualTo(FAILED);
        assertThat(option.owes(hdmi2)).isFalse();
    }

    @Test
    void whatCannotBeKeptIsNotTaken() {
        kept.refuses = GameOriginalFrame.USER;
        assertThat(watches(hdmi2, ORIGINAL)).isEqualTo(FAILED);
        kept.refuses = null;
        watches(hdmi2, ORIGINAL);
        for (String key : new String[] {GameOriginalFrame.OWED, GameOriginalFrame.LEFT}) {
            kept.refuses = key;
            calls.clear();
            assertThat(plays(hdmi2)).isEqualTo(FAILED);
            called("?");
        }
        kept.refuses = "";
        assertThat(option.option(false)).isFalse();
        kept.refuses = null;
        kept.forgets = true;
        assertThat(option.option(false)).isFalse();
        kept.broken = true;
        assertThat(option.option(true)).isFalse();
        assertThat(option.on()).isFalse();
        assertThat(new GameOriginalFrame(null).option(true)).isFalse();
    }
}
