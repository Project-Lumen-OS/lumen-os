// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertThat;

import org.junit.jupiter.api.Test;
import org.lumen.menu.FeatureId;

/** The picture mode row of the gmpf HIDL family: the vendor's game picture has a name and is no mode to choose. */
public final class GamePictureRowTest {
    private static String row(Integer picture) {
        HidlMenuRules.In in = new HidlMenuRules.In();
        in.pictureMode = picture;
        return HidlMenuRules.state(in, (name, args) -> name).get(FeatureId.PICTURE_MODE);
    }

    @Test
    void theGamePictureIsNamedGame() {
        assertThat(row(HidlMenuRules.PICTURE_MODE_GAME)).isEqualTo("game");
        assertThat(HidlMenuRules.pmWire("game")).isEqualTo(-1);
    }

    @Test
    void theOtherModesKeepTheirNames() {
        assertThat(row(1)).isEqualTo("standard");
        assertThat(row(16)).isEqualTo("ai");
        assertThat(row(null)).isNull();
    }
}
