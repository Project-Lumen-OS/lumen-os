// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import java.util.function.BiConsumer;

import org.lumen.menu.FeatureId;
import org.lumen.menu.FormerIds;

/**
 * A menu row's value was written (by the menu, the network API or a Lumen Core module, on every model; to the device, or
 * by ModuleScreens to where the app keeps a setting of its own): Lumen Core turns it into an event for Store modules
 * (lumen-core LumenCore.start: CoreProtocol.EV_FEATURE "ID=VALUE", and EV_PICTURE_MODE for the picture mode). One listener, set once at app start; no listener = nothing happens.
 */
public final class FeatureWatch {
    private static volatile BiConsumer<String, String> sListener;

    private FeatureWatch() {}

    public static void listen(BiConsumer<String, String> l) { sListener = l; }

    /** A write of {@code f} to {@code value} was done, told also under the id that {@code f} had in a released build. */
    static void changed(FeatureId f, String value) { if (f != null) changed(f.id, value); }

    static void changed(String id, String value) {
        tell(id, value);
        FormerIds.ALL.forEach((former, f) -> { if (f.id.equals(id)) tell(former, FormerIds.turned(value)); });
    }

    private static void tell(String id, String value) {
        BiConsumer<String, String> l = sListener;
        if (l == null || id == null || value == null) return;
        try {
            l.accept(id, value);
        } catch (RuntimeException ignored) {
            // an event is never worth a failed write
        }
    }
}
