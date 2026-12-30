// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import org.junit.jupiter.api.Test;

/** One axis against numbers. Whether it finds its place on whole units is in {@link LensRestoreTest}. */
class ShareAxisTest {
    private static final int NONE = LensSnapshot.NONE;

    /** The motor stops ten halls before an aim on the side from which it comes, so the aim lies as much behind the place. */
    @Test
    void anAimLiesBehindItsPlace() {
        assertThat(new ShareAxis(40, NONE).aim(0)).isEqualTo(530);
        assertThat(new ShareAxis(40, NONE).aim(90)).isEqualTo(510);
        assertThat(new ShareAxis(-40, 77).aim(0)).isEqualTo(67);
        assertThat(new ShareAxis(-40, 77).aim(-90)).isEqualTo(87);
        assertThat(new ShareAxis(76, NONE).aim(0)).isEqualTo(998);
        assertThat(new ShareAxis(77, NONE).aim(0)).isEqualTo(1010);
        assertThat(new ShareAxis(-100, NONE).aim(0)).isEqualTo(-1010);
        assertThat(new ShareAxis(100, 4995).aim(0)).isEqualTo(LensSnapshot.HALL_MAX);
        assertThat(new ShareAxis(-100, -4995).aim(0)).isEqualTo(LensSnapshot.HALL_MIN);
    }

    private static int hall(int want, int... rests) {
        ShareAxis a = new ShareAxis(want, NONE);
        a.aim(0);
        for (int at : rests) a.aim(at);
        return a.hall();
    }

    /** First by the usual number of halls, then by the line through the two rests nearest to the place. */
    @Test
    void eachRestMakesTheNextGuessBetter() {
        assertThat(hall(60)).isEqualTo(780);
        assertThat(hall(60, 44)).isEqualTo(988);
        assertThat(hall(60, 44, 56)).isEqualTo(1057);                  // 988 is 56 and 780 is 44: 17.3 for each
        assertThat(hall(60, 44, 56, 62)).isEqualTo(1034);              // 1057 is 62 and 988 is 56: 11.5 for each
        assertThat(hall(-50, -60)).isEqualTo(-520);
        assertThat(hall(-50, -60, -49)).isEqualTo(-532);               // -520 is -49 and -650 is -60
        ShareAxis a = new ShareAxis(60, NONE);
        a.aim(0);
        assertThat(a.aim(44)).isEqualTo(998);
        assertThat(a.aim(56)).isEqualTo(1067);
        assertWithMessage("it comes from above now").that(a.aim(62)).isEqualTo(1024);
    }

    /** Two rests a hundredth or two apart say nothing about the halls between them, and a guess never leaves the two that are around the place. */
    @Test
    void aGuessStaysBetweenItsRests() {
        assertThat(hall(10, 9)).isEqualTo(143);
        assertThat(hall(10, 9, 11)).isEqualTo(136);
        assertThat(hall(10, 9, 11, 11)).isEqualTo(133);
        assertThat(hall(10, 11)).isEqualTo(117);
        assertThat(hall(10, 11, 9)).isEqualTo(123);
        assertThat(hall(10, 11, 9, 9)).isEqualTo(126);
        assertWithMessage("three are enough").that(hall(10, 8, 11)).isEqualTo(147);
    }

    /** At an end the motor stopped before its hall, so that rest is a bound and no point of the line. */
    @Test
    void anEndIsOnlyABound() {
        assertThat(hall(97, 70)).isEqualTo(1351);
        assertThat(hall(97, 70, 100)).isEqualTo(1175);                 // 1000 and 27 times 13 leaves it, so the middle of both
        assertThat(hall(97, 70, 100, 93)).isEqualTo(1205);             // 1175 is 93 and 1000 is 70
        assertWithMessage("the first guess has met the end").that(hall(-70, -100)).isEqualTo(-520);
        assertThat(hall(-70, -100, -60)).isEqualTo(-650);
    }

    @Test
    void sharesThatDoNotGoWithTheHallsEndIt() {
        ShareAxis across = new ShareAxis(40, NONE);
        across.aim(0);
        assertThat(across.aim(-20)).isEqualTo(NONE);
        ShareAxis little = new ShareAxis(40, NONE), near = new ShareAxis(38, NONE);
        little.aim(0);
        assertThat(little.aim(-19)).isNotEqualTo(NONE);
        near.aim(0);
        assertThat(near.aim(-20)).isNotEqualTo(NONE);
        for (int side : new int[] {1, -1}) {
            ShareAxis far = new ShareAxis(side * 40, side * 500), middle = new ShareAxis(side * 40, side * 499);
            far.aim(0);
            assertThat(far.aim(side * -20)).isEqualTo(NONE);
            middle.aim(0);
            assertThat(middle.aim(side * -20)).isNotEqualTo(NONE);
        }
        ShareAxis back = new ShareAxis(20, NONE);
        back.aim(0);
        back.aim(10);
        assertThat(back.aim(5)).isEqualTo(NONE);
        ShareAxis shakes = new ShareAxis(20, NONE);
        shakes.aim(0);
        shakes.aim(10);
        assertThat(shakes.aim(6)).isNotEqualTo(NONE);
    }
}
