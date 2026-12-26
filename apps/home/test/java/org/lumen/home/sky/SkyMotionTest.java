// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.sky;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import org.junit.jupiter.api.Test;

/** What moves in the living sky: where it is at a second, and how many frames per second that needs. */
final class SkyMotionTest {
    private static SkyLook look(int scene) {
        SkyLook k = new SkyLook();
        k.scene = scene;
        k.horizon = SkyLook.HORIZON[scene];
        return k;
    }

    private static SkyMotion placed(int scene) {
        SkyMotion m = new SkyMotion();
        m.place(look(scene));
        return m;
    }

    @Test void aSceneAlwaysLooksTheSame() {
        SkyMotion a = placed(SkyLook.SEA), b = placed(SkyLook.HILLS);
        float[] sea = a.starX.clone();
        assertThat(b.starX).isNotEqualTo(sea);
        b.place(look(SkyLook.SEA));
        assertThat(b.starX).isEqualTo(sea);
        assertThat(b.cloudX(3, 1234.5)).isEqualTo(a.cloudX(3, 1234.5));
    }

    @Test void everythingStaysWhereItBelongs() {
        for (int scene = 0; scene < SkyLook.SCENE_COUNT; scene++) {
            SkyLook k = look(scene);
            SkyMotion m = placed(scene);
            for (int i = 0; i < SkyMotion.STARS; i++) assertThat(m.starY[i]).isLessThan(k.horizon - 119);
            for (double t = 0; t < 900; t += 0.37) {
                for (int i = 0; i < SkyMotion.STARS; i++) assertThat(m.star(i, t)).isWithin(0.401f).of(0.6f);
                for (int i = 0; i < SkyMotion.CLOUDS; i++) assertThat(m.cloudX(i, t)).isWithin(1510f).of(690f);
                for (int i = 0; i < SkyMotion.GLINTS; i++) assertThat(m.glint(i, t)).isWithin(0.386f).of(0.465f);
                for (int i = 0; i < SkyMotion.FOGS; i++) assertThat(m.fogDx(i, t)).isWithin(60.1f).of(0f);
                for (int i = 0; i < SkyMotion.FLIES; i++) {
                    assertThat(m.flyY(i, t)).isWithin(125f).of(919f);
                    assertThat(m.flyLight(i, t)).isWithin(0.426f).of(0.575f);
                }
            }
        }
    }

    /** A drop and a flake fall from above the picture to below it, a firefly never jumps. */
    @Test void whatFallsFallsThroughThePicture() {
        SkyMotion m = placed(SkyLook.FOREST);
        float top = 1080, bottom = 0, flakeTop = 1080, flakeBottom = 0;
        for (double t = 0; t < 40; t += 0.01) {
            top = Math.min(top, m.dropY(0, t));
            bottom = Math.max(bottom, m.dropY(0, t));
            flakeTop = Math.min(flakeTop, m.flakeY(0, t));
            flakeBottom = Math.max(flakeBottom, m.flakeY(0, t));
            assertThat(Math.abs(m.flyX(0, t + 0.01) - m.flyX(0, t))).isLessThan(0.5f);
            assertThat(Math.abs(m.flyY(0, t + 0.01) - m.flyY(0, t))).isLessThan(0.5f);
        }
        assertThat(top).isLessThan(-60f);
        assertThat(bottom).isGreaterThan(1130f);
        assertThat(flakeTop).isLessThan(-50f);
        assertThat(flakeBottom).isGreaterThan(1130f);
    }

    /** A flock needs 70 of 200 seconds to cross the picture, and half a second later nobody sees it any more. */
    @Test void birdsCrossNowAndThen() {
        SkyMotion m = placed(SkyLook.DUNES);
        SkyLook k = look(SkyLook.DUNES);
        assertThat(SkyMotion.birdsFly(1)).isTrue();
        assertThat(SkyMotion.birdsFly(31)).isFalse();
        assertThat(SkyMotion.birdsFly(159)).isFalse();
        assertThat(SkyMotion.birdsFly(161)).isTrue();
        for (int i = 0; i < SkyMotion.BIRDS; i++) {
            assertWithMessage("bird " + i + " comes from the left").that(m.birdX(i, 160.1)).isLessThan(-100f);
            assertWithMessage("bird " + i + " goes to the right").that(m.birdX(i, 229.9)).isGreaterThan(1920f);
            assertThat(m.birdY(i, 200, k)).isLessThan(k.horizon);
            assertThat(SkyMotion.wing(i, 200)).isWithin(0.326f).of(0.675f);
        }
    }

    @Test void framesAreForWhatIsSeenToMove() {
        SkyLook k = look(SkyLook.MOUNTAINS);
        assertThat(SkyMotion.fps(k, 50)).isEqualTo(0);
        k.starA = 0.5f;
        assertThat(SkyMotion.fps(k, 50)).isEqualTo(12);
        k.glintN = 3;
        assertThat(SkyMotion.fps(k, 50)).isEqualTo(15);
        k.birds = true;
        assertThat(SkyMotion.fps(k, 50)).isEqualTo(15);
        assertThat(SkyMotion.fps(k, 170)).isEqualTo(20);
        k.precip = SkyLook.SNOW;
        assertThat(SkyMotion.fps(k, 50)).isEqualTo(30);
        SkyLook fog = look(SkyLook.FOREST), city = look(SkyLook.CITY), flies = look(SkyLook.HILLS);
        fog.fogN = 2;
        city.windows = 0.6f;
        flies.flies = true;
        assertThat(SkyMotion.fps(fog, 50)).isEqualTo(12);
        assertThat(SkyMotion.fps(city, 50)).isEqualTo(8);
        assertThat(SkyMotion.fps(flies, 50)).isEqualTo(20);
    }

    @Test void aMastBlinks() {
        assertThat(SkyMotion.mast(0.1, 0)).isEqualTo(1f);
        assertThat(SkyMotion.mast(0.5, 0)).isEqualTo(0.15f);
        assertThat(SkyMotion.mast(1.7, 0)).isEqualTo(1f);
    }
}
