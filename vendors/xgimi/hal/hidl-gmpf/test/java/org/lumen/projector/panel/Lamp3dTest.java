// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertWithMessage;

import org.junit.jupiter.api.Test;

/** When the light level is locked: in every 3D of the stock and in some picture modes. */
public final class Lamp3dTest {
    /** As the vendor reports it: the format, and whether it is shown as 2D. */
    @Test void theLightIsLockedInEvery3d() {
        assertWithMessage("2D, 193 off").that(Lamp3d.blocks(1, false)).isFalse();
        assertWithMessage("2D, 193 read failed").that(Lamp3d.blocks(1, null)).isFalse();
        assertWithMessage("side by side").that(Lamp3d.blocks(2, false)).isTrue();
        assertWithMessage("top and bottom").that(Lamp3d.blocks(3, false)).isTrue();
        assertWithMessage("other 3D format, 193 failed").that(Lamp3d.blocks(4, null)).isTrue();
        assertWithMessage("3D as 2D (193 on, 192 1)").that(Lamp3d.blocks(1, true)).isTrue();
        assertWithMessage("3D as 2D (193 on, 192 2)").that(Lamp3d.blocks(2, true)).isTrue();
    }

    @Test void anUnreadValueRefusesNothing() {
        assertWithMessage("192 unknown").that(Lamp3d.blocks(null, null)).isFalse();
        assertWithMessage("192 unknown, 193 on").that(Lamp3d.blocks(null, true)).isFalse();
    }

    /** Custom, Office and Performance. */
    @Test void somePictureModesLockTheLight() {
        assertWithMessage("custom 6").that(Lamp3d.modeLocks(6)).isTrue();
        assertWithMessage("office 12").that(Lamp3d.modeLocks(12)).isTrue();
        assertWithMessage("performance 15").that(Lamp3d.modeLocks(15)).isTrue();
        assertWithMessage("D65 16").that(Lamp3d.modeLocks(16)).isFalse();
        assertWithMessage("colour temp 1 17").that(Lamp3d.modeLocks(17)).isFalse();
        assertWithMessage("175 failed").that(Lamp3d.modeLocks(null)).isFalse();
    }

    /** Both arrows: the slider is mirrored in a language that is read from the right. */
    @Test void bothArrowsAreSteps() {
        assertWithMessage("LEFT").that(Lamp3d.isStepKey(21)).isTrue();
        assertWithMessage("RIGHT").that(Lamp3d.isStepKey(22)).isTrue();
        assertWithMessage("UP").that(Lamp3d.isStepKey(19)).isFalse();
        assertWithMessage("DOWN").that(Lamp3d.isStepKey(20)).isFalse();
        assertWithMessage("OK").that(Lamp3d.isStepKey(23)).isFalse();
        assertWithMessage("BACK").that(Lamp3d.isStepKey(4)).isFalse();
    }
}
