// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.jmgo.light;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

/** The table of the light levels: what it holds, and what is no table. */
class LightTableTest {
    static final LightTable THREE = LightTable.parse("# level\tred\tgreen\tblue\twhite\n\n1\t300\t300\t300\t0\n2\t400\t350\t380\t0\n3\t500\t400\t460\t0\n");

    @Test
    void theLevelsAreTheRows() {
        assertThat(THREE.size()).isEqualTo(3);
        assertThat(THREE.at(1)).asList().containsExactly(300, 300, 300, 0).inOrder();
        assertThat(THREE.at(3)).asList().containsExactly(500, 400, 460, 0).inOrder();
        THREE.at(1)[0] = 7;
        assertThat(THREE.at(1)[0]).isEqualTo(300);
    }

    @Test
    void itHoldsWhatIsBetweenTheDarkestAndTheBrightest() {
        assertThat(THREE.holds(new int[] {300, 300, 300, 0})).isTrue();
        assertThat(THREE.holds(new int[] {500, 400, 460, 0})).isTrue();
        assertThat(THREE.holds(new int[] {299, 300, 300, 0})).isFalse();
        assertThat(THREE.holds(new int[] {500, 400, 461, 0})).isFalse();
        assertThat(THREE.holds(new int[] {400, 350, 380, 1})).isFalse();
    }

    @Test
    void theNearestLevelIsTheDarkerOneOfTwo() {
        assertThat(THREE.nearest(new int[] {300, 300, 300, 0})).isEqualTo(1);
        assertThat(THREE.nearest(new int[] {390, 350, 380, 0})).isEqualTo(2);
        assertThat(THREE.nearest(new int[] {500, 390, 450, 0})).isEqualTo(3);
        assertThat(THREE.nearest(new int[] {350, 325, 340, 0})).isEqualTo(1);
        assertThat(THREE.nearest(new int[] {351, 325, 340, 0})).isEqualTo(2);
    }

    @Test
    void aTableThatIsNoneIsRefused() {
        assertThat(assertThrows(IllegalArgumentException.class, () -> LightTable.parse("# nothing\n"))).hasMessageThat().isEqualTo("no light level");
        assertThat(assertThrows(IllegalArgumentException.class, () -> LightTable.parse("1\t300\t300\t300\n"))).hasMessageThat().startsWith("light level: ");
        assertThat(assertThrows(IllegalArgumentException.class, () -> LightTable.parse("2\t300\t300\t300\t0\n"))).hasMessageThat().startsWith("light level: ");
        assertThat(assertThrows(IllegalArgumentException.class, () -> LightTable.parse("1\t300\t300\t300\t0\n2\t400\t299\t300\t0\n")))
                .hasMessageThat().startsWith("darker than the level before: ");
        assertThat(LightTable.parse("1\t300\t300\t300\t0\n2\t300\t300\t300\t0\n").size()).isEqualTo(2);
    }
}
