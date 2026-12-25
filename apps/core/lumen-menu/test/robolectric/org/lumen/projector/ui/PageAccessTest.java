// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.ui;

import static com.google.common.truth.Truth.assertThat;

import android.app.Application;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/** What the menu reads out of the rows by the names of their fields. A field with another name would quietly read as unknown. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public final class PageAccessTest {
    private final Application app = RuntimeEnvironment.getApplication();

    @Test
    public void everyRowTellsWhatItShows() {
        assertThat(PageAccess.headerText(new HeaderRow(app, "Sound")).toString()).isEqualTo("Sound");
        assertThat(PageAccess.text(new TextRow(app, "A note")).toString()).isEqualTo("A note");
        assertThat(PageAccess.navChevron(new NavRow(app, "Opens"))).isTrue();
        assertThat(PageAccess.navChevron(new NavRow(app, "Runs").setChevron(false))).isFalse();
        SliderRow slider = new SliderRow(app, "Tint", -5, 5, null);
        slider.setValue(3);
        assertThat(PageAccess.sliderLabel(slider).toString()).isEqualTo("3");
        slider.setFormatter(v -> "+" + v);
        assertThat(PageAccess.sliderLabel(slider).toString()).isEqualTo("+3");
    }

    @Test
    public void aChoiceTellsItsOptionElseItsPlaceholder() {
        ChoiceRow choice = new ChoiceRow(app, "Mode", new CharSequence[] {"Standard", "Movie"}, null);
        choice.setSelected(1);
        assertThat(PageAccess.choiceLabel(choice).toString()).isEqualTo("Movie");
        assertThat(PageAccess.choiceCount(choice)).isEqualTo(2);
        choice.setPlaceholder("Vivid");
        choice.setSelected(-1);
        assertThat(PageAccess.choiceLabel(choice).toString()).isEqualTo("Vivid");
    }
}
