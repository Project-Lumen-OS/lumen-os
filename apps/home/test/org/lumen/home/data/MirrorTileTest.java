// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.data;

import org.lumen.home.proj.MirrorReceiver;

import java.io.File;

/**
 * The screen mirroring tile (proj/MirrorReceiver): shown only while the receiver's control provider resolves to its
 * own system package, which LumenMiracast's ControlGate switches off on a unit without Wi-Fi Direct (the projector
 * menu's tile follows the same provider, lumen-menu QpdMirror.installed).
 */
public final class MirrorTileTest {
    public static void run() throws Exception {
        T.ok(MirrorReceiver.shown("org.lumen.miracast", true), "the receiver's provider resolves: tile shown");
        T.ok(!MirrorReceiver.shown(null, true), "no provider (no Wi-Fi Direct, or no receiver): tile hidden");
        T.ok(!MirrorReceiver.shown("com.example.cast", true), "another package's provider: tile hidden");
        T.ok(!MirrorReceiver.shown("org.lumen.miracast", false), "a user-installed copy: tile hidden");
        T.eq(InputSource.PKG_MIRACAST, MirrorReceiver.PKG, "one receiver package");
        File home = new File(System.getProperty("home.dir", "."));
    }
}
