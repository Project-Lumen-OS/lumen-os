// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import static com.google.common.truth.Truth.assertThat;

import org.junit.jupiter.api.Test;

/** When a part of Lumen may lower the light for a while, and how far. */
class LightNowTest {
    private static LightNow at(int level) { return new LightNow(level, false, false); }

    @Test void theLightOfTheUserIsFree() { assertThat(at(8).held()).isNull(); }

    /** Any write of the level ends both for good, so what nobody could read counts as on. */
    @Test void boostAndDynamicBlackHoldIt() {
        assertThat(new LightNow(8, true, false).held()).isEqualTo("Boost on");
        assertThat(new LightNow(8, null, false).held()).isEqualTo("Boost unknown");
        assertThat(new LightNow(8, false, true).held()).isEqualTo("dynamic black on");
        assertThat(new LightNow(8, false, null).held()).isEqualTo("dynamic black unknown");
        assertThat(new LightNow(8, true, true).held()).isEqualTo("Boost on");
    }

    @Test void anAnswerThatDoesNotComeIsNone() {
        assertThat(LightNow.known(() -> true)).isTrue();
        assertThat(LightNow.known(() -> false)).isFalse();
        assertThat(LightNow.known(() -> { throw new IllegalStateException("the vendor is away"); })).isNull();
    }

    @Test void onlyALevelOfTheVendorAboveTheTargetGoesDown() {
        assertThat(at(3).isAbove(2)).isTrue();
        assertThat(at(2).isAbove(2)).isFalse();
        assertThat(at(1).isAbove(0)).isTrue();
        assertThat(at(0).isAbove(-1)).isFalse();
        assertThat(at(10).isAbove(2)).isTrue();
        assertThat(at(11).isAbove(2)).isFalse();
    }

    @Test void theNearestLevelThatTheVendorTakes() {
        assertThat(new int[] {LightNow.level(0), LightNow.level(5), LightNow.level(11)}).isEqualTo(new int[] {1, 5, 10});
    }
}
