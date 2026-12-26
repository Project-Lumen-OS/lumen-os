// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ui.theme;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * The text of the theme on a screen: every role can be read, and it follows the text size of the user. What the generator refuses in
 * tools/theme/tokens.json has its tests there.
 */
final class ThemeApiTest {
    private static Map<String, TextStyle> roles() throws IllegalAccessException {
        Map<String, TextStyle> out = new LinkedHashMap<>();
        for (java.lang.reflect.Field f : Theme.Text.class.getFields()) out.put(f.getName(), (TextStyle) f.get(null));
        assertThat(out).isNotEmpty();
        return out;
    }

    @Test void everyTextRoleCanBeRead() throws Exception {
        roles().forEach((name, s) -> {
            assertWithMessage(name).that(s.size).isAtLeast(12);
            assertWithMessage(name + ": its own line, or that of the font").that(s.lineSpacing()).isEqualTo(s.line == 0f ? 1f : s.line);
        });
    }

    /** A design size in sp (TextStyle.sp) is the real px of Ui.text at font scale 1 on every screen, so only the user's font scale moves it. */
    @Test void textInSpIsItsRealSizeAtScale1() throws Exception {
        float[][] screens = {{1f, 1f}, {1f, 2f}, {2f, 4f}, {2f, 2f}, {1.5f, 2.625f}}; // real px per design px, density
        for (Map.Entry<String, TextStyle> role : roles().entrySet()) {
            int size = role.getValue().size;
            for (float[] s : screens) assertWithMessage(role.getKey()).that(TextStyle.sp(size, s[0], s[1]) * s[1]).isWithin(1e-3f).of(size * s[0]);
        }
        assertWithMessage("26 px on the 1080p UI (1 dp = 2 design px)").that(TextStyle.sp(26, 1f, 2f)).isEqualTo(13f);
        assertWithMessage("26 px at the 4K default").that(TextStyle.sp(26, 2f, 4f)).isEqualTo(13f);
    }
}
