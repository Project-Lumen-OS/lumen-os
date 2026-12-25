// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertThat;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.Test;
import org.lumen.menu.FeatureId;

/** A row of the menu says what it does in its name. A line under it teaches a key, warns, or is one that the owner has asked for, and nothing else gets one. */
public final class MenuLinesTest {
    @Test
    public void onlyTheseRowsHaveALineUnderThem() {
        Set<FeatureId> rows = Arrays.stream(FeatureId.values()).filter(f -> MenuLabels.summary(f) != 0).collect(Collectors.toSet());
        assertThat(rows).isEqualTo(EnumSet.of(
                FeatureId.LAMP,                 // the keys to Boost
                FeatureId.BOOST,                // the text of the stock
                FeatureId.SIGNAL_REFRESH,       // reading often can cost frames
                FeatureId.SETTINGS_SCREENSAVER, FeatureId.SETTINGS_SCREENSAVER_LIGHT,   // what they do to the light
                FeatureId.PICTURE_KEEP_CONTRAST, FeatureId.PICTURE_DBLE_OFF_3D, FeatureId.PICTURE_IRIS_LIGHT));
    }
}
