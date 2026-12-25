// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.data;

import static com.google.common.truth.Truth.assertWithMessage;

import org.junit.Test;
import org.lumen.home.proj.MirrorReceiver;

/**
 * The screen mirroring tile (proj/MirrorReceiver): shown only while the receiver's control provider resolves to its
 * own system package, which LumenMiracast's ControlGate switches off on a unit without Wi-Fi Direct (the projector
 * menu's tile follows the same provider, lumen-menu MirroringPage.installed).
 */
public final class MirrorTileTest {
    @Test
    public void onlyWithTheReceiver() throws Exception {
        assertWithMessage("the receiver's provider resolves: tile shown").that(MirrorReceiver.shown("org.lumen.miracast", true)).isTrue();
        assertWithMessage("no provider (no Wi-Fi Direct, or no receiver): tile hidden").that(MirrorReceiver.shown(null, true)).isFalse();
        assertWithMessage("another package's provider: tile hidden").that(MirrorReceiver.shown("com.example.cast", true)).isFalse();
        assertWithMessage("a user-installed copy: tile hidden").that(MirrorReceiver.shown("org.lumen.miracast", false)).isFalse();
        assertWithMessage("one receiver package").that(InputSource.PKG_MIRACAST).isEqualTo(MirrorReceiver.PKG);
    }
}
