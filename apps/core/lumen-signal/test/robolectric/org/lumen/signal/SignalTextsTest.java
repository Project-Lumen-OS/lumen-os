// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.signal;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.io.File;
import java.lang.reflect.Field;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;

import org.junit.Test;
import org.lumen.testkit.AppTexts;

/** The words of the panel: each has its text, and what stands side by side does not read as the same thing. */
public final class SignalTextsTest {
    static final String FILE = "lumen_signal_strings.xml", PREFIX = "lumen_signal_";
    private static final File RES = new File(System.getProperty("signal.res")), SHARED = new File(System.getProperty("shared.res"));

    static Map<String, String> texts(String language) throws Exception { return AppTexts.shown(language, SHARED, RES); }

    /** A key without a text shows the key itself on the panel, a text without a key is translated for nobody. */
    @Test
    public void everyKeyHasItsText() throws Exception {
        TreeSet<String> keys = new TreeSet<>();
        for (Field f : SignalText.class.getFields()) if (f.getType() == String.class) keys.add(PREFIX + f.get(null));
        assertThat(AppTexts.of(RES, FILE, "").keySet()).containsExactlyElementsIn(keys);
    }

    @Test
    public void rowsBesideEachOtherHaveNamesOfTheirOwn() throws Exception {
        for (String language : AppTexts.languages(RES, FILE)) {
            Map<String, String> t = texts(language);
            String rate = t.get(PREFIX + SignalText.R_CADENCE), smoothing = t.get("lumen_motion_smoothing");
            assertWithMessage(language + ": the frame rate and motion smoothing begin with the same word")
                    .that(rate.split(" ")[0]).isNotEqualTo(smoothing.split(" ")[0]);
            assertWithMessage(language + ": the film, the screen of Android and the panel").that(new TreeSet<>(java.util.List.of(
                    t.get(PREFIX + SignalText.R_VIDEO), t.get(PREFIX + SignalText.R_SCREEN), t.get(PREFIX + SignalText.R_PANEL)))).hasSize(3);
            assertWithMessage(language + ": frames of a film are no hertz").that(t.get(PREFIX + SignalText.FPS)).isNotEqualTo(t.get(PREFIX + SignalText.HZ));
        }
    }

    @Test
    public void aRateIsWrittenAsTheLanguageWritesNumbers() {
        assertThat(SignalText.decimal(Locale.ENGLISH)).isEqualTo('.');
        assertThat(SignalText.decimal(Locale.forLanguageTag("ru"))).isEqualTo(',');
        assertThat(SignalText.decimal(Locale.forLanguageTag("pt-BR"))).isEqualTo(',');
        assertWithMessage("the digits are 0 to 9 there too").that(SignalText.decimal(Locale.forLanguageTag("ar"))).isAnyOf('.', ',');
    }
}
