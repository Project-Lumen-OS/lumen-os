// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import static com.google.common.truth.Truth.assertWithMessage;

import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

/**
 * Which writes an adapter lets through (ProjectorFeatures.offers, FeatureId.row). An adapter names its rows, and a slider of the picture passes
 * by the row picture.pq. On the Z9X HB the gate once asked for the slider itself, and every step of brightness, contrast, saturation and
 * sharpness was refused without a word.
 */
final class OffersTest {
    /** A device as the adapters answer: a write the gate refuses changes nothing, the rest is stored and read back. */
    private static final class Store {
        final Set<FeatureId> implemented;
        final Map<FeatureId, Integer> values = new HashMap<>();

        Store(Set<FeatureId> implemented) { this.implemented = implemented; }

        boolean set(FeatureId f, int v) {
            if (!ProjectorFeatures.offers(implemented, f)) return false;
            values.put(f, v);
            return true;
        }
    }

    @Test void aSliderBelongsToTheRowOfItsPage() {
        for (FeatureId f : FeatureId.values()) {
            assertWithMessage(f + ": its row is " + (f.parent == null ? "itself" : "picture.pq"))
                    .that(f.parent == null ? f.row() == f : f.row() == f.parent && f.row() == FeatureId.PICTURE_PQ).isTrue();
        }
        Set<FeatureId> none = EnumSet.noneOf(FeatureId.class);
        assertWithMessage("no picture.pq row: no slider offered").that(ProjectorFeatures.offers(none, FeatureId.PQ_SHARPNESS)).isFalse();
        assertWithMessage("no implemented set: nothing offered").that(ProjectorFeatures.offers(null, FeatureId.PICTURE_MODE)).isFalse();
        assertWithMessage("no feature: nothing offered").that(ProjectorFeatures.offers(EnumSet.of(FeatureId.PICTURE_PQ), null)).isFalse();
    }

    @Test void everyRowOfEveryModelIsTakenAndNoOther() {
        for (Model x : Model.all()) {
            MenuProfile p = x.menu;
            String c = x.code;
            Set<FeatureId> rows = p.features();
            for (FeatureId f : rows) assertWithMessage(c + ": row " + f + " offered").that(ProjectorFeatures.offers(rows, f)).isTrue();
            for (FeatureId f : FeatureId.values()) {
                if (f.parent == null && !rows.contains(f)) assertWithMessage(c + ": " + f + " not offered").that(ProjectorFeatures.offers(rows, f)).isFalse();
            }
            if (!rows.contains(FeatureId.PICTURE_PQ)) continue;
            for (String it : p.items(FeatureId.PICTURE_PQ)) {
                FeatureId f = FeatureId.pq(it);
                assertWithMessage(c + ": the profile names the row, never the slider " + it).that(f != null && !rows.contains(f)).isTrue();
                assertWithMessage(c + ": slider " + it + " offered by its picture.pq row").that(ProjectorFeatures.offers(rows, f)).isTrue();
            }
            Store dev = new Store(rows);
            for (String it : p.items(FeatureId.PICTURE_PQ)) dev.values.put(FeatureId.pq(it), 50);
            boolean sharp = dev.set(FeatureId.PQ_SHARPNESS, 13), bright = dev.set(FeatureId.PQ_BRIGHTNESS, 49);
            assertWithMessage(c + ": sharpness 13, then brightness 49: both taken, the sharpness stays 13 " + dev.values)
                    .that(sharp && bright && dev.values.get(FeatureId.PQ_SHARPNESS) == 13 && dev.values.get(FeatureId.PQ_BRIGHTNESS) == 49).isTrue();
        }
    }
}
