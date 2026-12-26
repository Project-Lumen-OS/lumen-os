// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.lumen.projector.game.GameState;

/** When the picture cannot be moved: a game that runs at top speed on HDMI, and a 3D picture that the projector does not correct. */
public final class GeometryLimitTest {
    private static final int AI_PICTURE = 10;

    private final List<String> asked = new ArrayList<>();
    private Integer speed, picture;
    private Boolean game;
    private boolean hdmi = true, threeD;

    private GeometryLimit now() {
        asked.clear();
        return GeometryLimit.now(new GeometryLimit.Vendor() {
            @Override public Integer speed() { asked.add("speed"); return speed; }

            @Override public boolean hdmi() { asked.add("hdmi"); return hdmi; }

            @Override public Boolean game(int at) { asked.add("game " + at); return game; }

            @Override public Integer picture() { asked.add("picture"); return picture; }

            @Override public boolean threeD() { asked.add("3D"); return threeD; }
        });
    }

    @Test public void topSpeedHoldsOnlyWhileAGameRuns() {
        for (int top : new int[] {GameState.TOP, GameState.TOP_HFR}) {
            speed = top;
            game = true;
            assertThat(now()).isEqualTo(GeometryLimit.TOP_SPEED);
            assertThat(asked).containsExactly("speed", "hdmi", "game " + top).inOrder();
            game = null;
            assertWithMessage("nobody knows").that(now()).isEqualTo(GeometryLimit.TOP_SPEED);
            game = false;
            for (Integer mode : new Integer[] {null, AI_PICTURE}) {
                picture = mode;
                assertWithMessage("the speed is chosen, no game runs").that(now()).isEqualTo(GeometryLimit.NONE);
            }
            assertThat(asked).containsExactly("speed", "hdmi", "game " + top, "picture", "3D").inOrder();
            picture = GeometryLimit.PICTURE_GAME;
            assertWithMessage("the game mode of the vendor has set its picture").that(now()).isEqualTo(GeometryLimit.TOP_SPEED);
            hdmi = false;
            game = true;
            assertWithMessage("not on HDMI").that(now()).isEqualTo(GeometryLimit.NONE);
            hdmi = true;
        }
    }

    /** A projector that says nothing of its inputs and of 3D: a game at top speed holds the picture, and nothing else does. */
    @Test public void aVendorWithoutAWordForTheRest() {
        class Plain implements GeometryLimit.Vendor {
            @Override public Integer speed() { return speed; }

            @Override public Boolean game(int at) { return true; }

            @Override public Integer picture() { return null; }
        }
        speed = GameState.TOP;
        assertThat(GeometryLimit.now(new Plain())).isEqualTo(GeometryLimit.TOP_SPEED);
        speed = GameState.BASIC;
        assertThat(GeometryLimit.now(new Plain())).isEqualTo(GeometryLimit.NONE);
    }

    @Test public void aGameAtAnotherSpeedHoldsNothing() {
        game = true;
        picture = GeometryLimit.PICTURE_GAME;
        for (Integer other : new Integer[] {null, GameState.UNKNOWN, GameState.BASIC, GameState.BASIC_HFR, 4}) {
            speed = other;
            assertWithMessage("speed %s", other).that(now()).isEqualTo(GeometryLimit.NONE);
            assertThat(asked).containsExactly("speed", "3D").inOrder();
        }
    }

    @Test public void theGameComesBefore3d() {
        threeD = true;
        assertThat(now()).isEqualTo(GeometryLimit.THREE_D);
        speed = GameState.TOP;
        game = true;
        assertThat(now()).isEqualTo(GeometryLimit.TOP_SPEED);
    }

    @Test public void valuesThatAreReadAlreadyGiveTheSame() {
        assertThat(GeometryLimit.topSpeed(GameState.TOP, true, true, null)).isTrue();
        assertThat(GeometryLimit.topSpeed(GameState.TOP, true, false, GeometryLimit.PICTURE_GAME)).isTrue();
        assertThat(GeometryLimit.topSpeed(GameState.TOP, true, false, AI_PICTURE)).isFalse();
        assertThat(GeometryLimit.topSpeed(GameState.TOP, false, true, null)).isFalse();
        assertThat(GeometryLimit.topSpeed(null, true, true, GeometryLimit.PICTURE_GAME)).isFalse();
    }

    @Test public void anAnswerThatDoesNotComeIsNull() {
        assertThat(GeometryLimit.<Integer>read(() -> { throw new java.io.IOException("lost"); })).isNull();
        assertThat(GeometryLimit.read(() -> 3)).isEqualTo(3);
    }
}
