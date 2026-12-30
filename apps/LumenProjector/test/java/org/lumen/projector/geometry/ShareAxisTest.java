// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

import static com.google.common.truth.Truth.assertThat;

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

    /** First by the usual number of halls, then by the line through the two rests around the place, from the nearer one. */
    @Test
    void eachRestMakesTheNextGuessBetter() {
        ShareAxis a = new ShareAxis(60, NONE);
        a.aim(0);
        assertThat(a.hall()).isEqualTo(780);
        assertThat(a.aim(44)).isEqualTo(998);
        assertThat(a.hall()).isEqualTo(988);
        assertThat(a.aim(56)).isEqualTo(1050);
        assertThat(a.aim(62)).isEqualTo(1013);                         // 1040 is 62 and 988 is 56: 17 back from the nearer one, and the ten
        assertThat(a.hall()).isEqualTo(1023);
        ShareAxis b = new ShareAxis(-50, NONE);
        b.aim(0);
        assertThat(b.aim(-60)).isEqualTo(-510);
        assertThat(b.hall()).isEqualTo(-520);
        assertThat(b.aim(-49)).isEqualTo(-542);                        // -650 is -60 and -520 is -49: 12 back
        assertThat(b.hall()).isEqualTo(-532);
    }

    /** Two rests a hundredth or two apart say nothing about the halls between them, and a guess never leaves the two that are around the place. */
    @Test
    void aGuessStaysBetweenItsRests() {
        ShareAxis a = new ShareAxis(10, NONE);
        a.aim(0);
        a.aim(9);
        assertThat(a.hall()).isEqualTo(143);
        a.aim(11);
        assertThat(a.hall()).isEqualTo(136);
        a.aim(11);
        assertThat(a.hall()).isEqualTo(133);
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
