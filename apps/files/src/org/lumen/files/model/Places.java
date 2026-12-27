// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.files.model;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** The strip's order: the projector's storage first, then the drives by name (USB before SD on a tie). */
public final class Places {
    private Places() {}

    public static List<Place> order(List<Place> in, Comparator<String> names) {
        List<Place> out = new ArrayList<>(in);
        out.sort(Comparator.<Place, Boolean>comparing(p -> p.kind != PlaceKind.INTERNAL)
                .thenComparing(p -> p.kind == PlaceKind.INTERNAL ? "" : p.label, names).thenComparing(p -> p.kind));
        return out;
    }
}
