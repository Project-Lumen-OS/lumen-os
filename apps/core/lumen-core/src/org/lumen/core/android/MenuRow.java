// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core.android;

import android.util.Log;

import java.util.List;
import java.util.Map;

import org.lumen.control.Projector;

/**
 * One row of the menu as a capability of Core reads and writes it: through the menu engine, so with every stock refusal and the read-back
 * of the row, and with no vendor call of its own. Without a menu it has no option and no value, and the next ask tries again.
 */
final class MenuRow {
    private final String tag, feature;

    MenuRow(String tag, String feature) {
        this.tag = tag;
        this.feature = feature;
    }

    /** The menu engine (CoreHolder.engine, on the menu's thread), null while there is none. */
    private Projector engine() {
        try {
            return CoreHolder.engine();
        } catch (RuntimeException e) {
            Log.w(tag, "menu engine: " + e);
            return null;
        }
    }

    /** The tokens of the row in the stock order, none when the model lacks it. */
    List<String> options() {
        Projector p = engine();
        if (p == null) return List.of();
        try {
            return p.features().stream().filter(f -> feature.equals(f.id)).flatMap(f -> f.options.stream()).toList();
        } catch (RuntimeException e) {
            Log.w(tag, "features: " + e);
            return List.of();
        }
    }

    /** The values of all rows now, one full read of the projector. */
    Map<String, String> values() {
        Projector p = engine();
        return p == null ? Map.of() : p.read();
    }

    Projector.Outcome write(String token) {
        Projector p = engine();
        return p == null ? Projector.Outcome.NOT_READY : p.set(feature, token);
    }

    /** Why a write that is not done was refused, as the menu names it, or {@code vendor} when it says nothing. */
    static String reason(Projector.Outcome o, String vendor) {
        return o.kind == Projector.Outcome.Kind.REFUSED && o.reason != null ? o.reason : vendor;
    }
}
