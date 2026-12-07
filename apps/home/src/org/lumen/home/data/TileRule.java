// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.data;

import java.util.List;
import java.util.Set;

/**
 * Which tiles of Home's Projector row (InputSource.tiles) an image can serve. Plain Java, host-tested
 * (data/TileRuleTest). Decided by what the image has, never by the model: an image without its projector app (a
 * model whose vendor layer brings none yet) keeps only the tiles no projector app answers; a projector app with the
 * device-state provider may list the tiles its projector does not support.
 */
public final class TileRule {
    private TileRule() {}

    /**
     * Leaves out of OUT every tile the projector app answers when PROJECTOR_APP is false, and the tiles named in OFF
     * (by intent or Card id).
     */
    public static void keep(List<Card> out, boolean projectorApp, Set<String> off) {
        out.removeIf(k -> (!projectorApp && needsProjector(k.intent)) || off.contains(k.intent) || off.contains(k.id));
    }

    /** True for a tile intent the projector app answers (SHOW_PANEL): all but Android settings and screen mirroring. */
    public static boolean needsProjector(String intent) {
        return !"settings".equals(intent) && !"miracast".equals(intent);
    }
}
