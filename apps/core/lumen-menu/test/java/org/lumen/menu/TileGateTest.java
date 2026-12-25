// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import static com.google.common.truth.Truth.assertWithMessage;

import org.junit.jupiter.api.Test;

/**
 * What OK on a tile does. On a TITAN Noir Max the card opened, its sliders moved and every tile did nothing until a restart, because the menu
 * held another window as its own. That a window which never came tells its owner: WindowHostsTest.
 */
final class TileGateTest {
    @Test void okOnATileInTheWindowOnScreenAlwaysDoesItsJob() {
        assertWithMessage("the menu's window on screen: the tile runs").that(TileGate.of(true, false, false, false)).isEqualTo(TileGate.Act.RUN);
        assertWithMessage("stuck: the menu lost its window, the card's window on screen is taken")
                .that(TileGate.of(false, true, false, false)).isEqualTo(TileGate.Act.ADOPT);
        assertWithMessage("stuck: the menu holds another window, the card's window on screen is taken")
                .that(TileGate.of(true, true, false, false)).isEqualTo(TileGate.Act.ADOPT);
        assertWithMessage("no window of the menu on screen: closed during the press").that(TileGate.of(false, false, false, false)).isEqualTo(TileGate.Act.CLOSED);
        assertWithMessage("the editor with its sheet takes OK itself").that(TileGate.of(true, false, true, true)).isEqualTo(TileGate.Act.EDITOR);
        assertWithMessage("stuck: an editor whose sheet is gone ends, then the tile runs")
                .that(TileGate.of(true, false, true, false)).isEqualTo(TileGate.Act.END_EDITOR);
        assertWithMessage("taken first, then the editor rule").that(TileGate.of(false, true, true, true)).isEqualTo(TileGate.Act.ADOPT);
    }
}
