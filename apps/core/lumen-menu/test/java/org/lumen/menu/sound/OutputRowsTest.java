// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu.sound;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.lumen.audio.OutputDevice;
import org.lumen.audio.OutputState;
import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;

/** lumen-audio's sound output in the words of the menu, the same for every projector (OutputRows). */
final class OutputRowsTest {
    private static OutputDevice device(String kind, String name, boolean earc) { return new OutputDevice(kind, "", name, earc, true); }

    private static MenuState menu(String shown, String format, boolean formatShown, OutputDevice... rows) {
        MenuState.Builder b = MenuState.builder();
        OutputRows.put(b, new OutputState(shown, shown, shown, List.of(rows), format, formatShown));
        return b.build();
    }

    @Test
    void theOfferedOutputsAreTheOptions_theDevicesHaveTheirNames() {
        MenuState m = menu(OutputDevice.BT, "pcm", false, device("AUTO", null, false), device("SPEAKER", "speaker", false), device("BT", "JBL Flip 5", false),
                device("USB", null, false));
        assertThat(m.options(FeatureId.SOUND_OUTPUT)).containsExactly("auto", "speaker", "bt", "usb").inOrder();
        assertThat(m.get(FeatureId.SOUND_OUTPUT)).isEqualTo("bt");
        assertThat(m.label(FeatureId.SOUND_OUTPUT, "bt")).isEqualTo("JBL Flip 5");
        assertWithMessage("a name of the framework is no text for a person").that(m.label(FeatureId.SOUND_OUTPUT, "speaker")).isNull();
        assertWithMessage("without a name the menu's own text").that(m.label(FeatureId.SOUND_OUTPUT, "usb")).isNull();
    }

    @Test
    void theSoundbarSaysEarcWhileItsLinkIsUp() {
        assertThat(menu("ARC", "pcm", true, device("ARC", null, true)).label(FeatureId.SOUND_OUTPUT, "arc")).isEqualTo("HDMI eARC");
        assertThat(menu("ARC", "pcm", true, device("ARC", null, false)).label(FeatureId.SOUND_OUTPUT, "arc")).isNull();
    }

    @Test
    void theFormatRow() {
        MenuState shown = menu("ARC", "bypass", true, device("ARC", null, false)), hidden = menu("SPEAKER", "auto", false, device("SPEAKER", null, false));
        assertThat(shown.get(FeatureId.SOUND_FORMAT)).isEqualTo("passthrough");
        assertThat(shown.hidden(FeatureId.SOUND_FORMAT)).isFalse();
        assertWithMessage("the value stays known").that(hidden.get(FeatureId.SOUND_FORMAT)).isEqualTo("auto");
        assertThat(hidden.hidden(FeatureId.SOUND_FORMAT)).isTrue();
        assertWithMessage("a projector that sends none").that(menu("SPEAKER", null, false, device("SPEAKER", null, false)).has(FeatureId.SOUND_FORMAT)).isFalse();
    }

    @Test
    void theTokensGoBackAsTheyCame() {
        for (String k : new String[] {"AUTO", "SPEAKER", "OPTICAL", "ARC", "BT", "WIRED", "USB"}) {
            assertThat(OutputRows.kind(menu(k, "pcm", false, device(k, null, false)).get(FeatureId.SOUND_OUTPUT))).isEqualTo(k);
        }
        for (String f : new String[] {"pcm", "bypass", "auto"}) {
            assertThat(OutputRows.format(menu("ARC", f, true, device("ARC", null, false)).get(FeatureId.SOUND_FORMAT))).isEqualTo(f);
        }
        assertThat(OutputRows.kind(null)).isNull();
    }

    @Test
    void beforeTheOwnerStartsNothing() {
        MenuState.Builder b = MenuState.builder();
        OutputRows.put(b, null);
        assertThat(b.build().has(FeatureId.SOUND_OUTPUT)).isFalse();
    }
}
