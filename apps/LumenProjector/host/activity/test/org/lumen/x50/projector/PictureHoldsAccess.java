// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import org.lumen.aipq.PictureHold;
import org.lumen.menu.FeatureId;

import java.util.Map;
import java.util.Set;

/** PictureHolds from a test of another package (X50GameTest): a map store or none, and the rows the model offers. */
public final class PictureHoldsAccess {
    private PictureHoldsAccess() {}

    public static void use(Map<String, Integer> m, Set<FeatureId> rows) {
        PictureHolds.offer(rows);
        if (m == null) {
            PictureHolds.use(null);
            return;
        }
        PictureHolds.use(new PictureHold.Store() {
            @Override public int get(String key, int none) { return m.getOrDefault(key, none); }

            @Override public boolean put(String key, int value) { m.put(key, value); return true; }
        });
    }
}
