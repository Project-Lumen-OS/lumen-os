// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.Test;
import org.lumen.menu.FeatureId;
import org.lumen.menu.Model;
import org.lumen.projector.R;

/** A row of the menu says what it does in its name. A line under it teaches a key, warns, or says what else changes, and nothing else gets one. */
public final class MenuLinesTest {
    @Test
    public void onlyTheseRowsHaveALineUnderThem() {
        Set<FeatureId> rows = Arrays.stream(FeatureId.values()).filter(f -> f.line != 0).collect(Collectors.toSet());
        assertThat(rows).isEqualTo(EnumSet.of(
                FeatureId.LAMP,                 // the keys to Boost
                FeatureId.BOOST,                // the text of the stock
                FeatureId.SIGNAL_REFRESH,       // reading often can cost frames
                FeatureId.SETTINGS_SCREENSAVER, // off, the projector goes to sleep in its place
                FeatureId.SETTINGS_QUIET,       // the light goes down with the fans
                FeatureId.PICTURE_KEEP_CONTRAST)); // it changes four rows on every input
    }

    /** The line promised every kind of HDR on every model, and in Dolby Vision DBLE stayed as the vendor had it. */
    @Test
    public void theLineSaysInWhichFormatsDbleIsHeld() {
        for (Model x : Model.all()) {
            for (FeatureId f : x.menu.features()) {
                boolean held = f == FeatureId.PICTURE_KEEP_CONTRAST && x.menu.dbleInEveryFormat();
                assertWithMessage(x + " " + f).that(MenuLabels.line(f, x.menu)).isEqualTo(held ? R.string.lumen_m_keep_contrast_note_dble : f.line);
            }
        }
    }
}
