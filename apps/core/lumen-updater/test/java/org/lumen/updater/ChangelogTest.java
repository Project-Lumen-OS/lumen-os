// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

import static com.google.common.truth.Truth.assertWithMessage;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

/** The notes of a release as a list on the update screen (Changelog). */
public final class ChangelogTest {
    @Test
    void aListOfLines() {
        List<String> none = Arrays.asList();
        assertWithMessage("no notes").that(Changelog.lines(null)).isEqualTo(none);
        assertWithMessage("blank notes").that(Changelog.lines(" \n\n ")).isEqualTo(none);
        assertWithMessage("one paragraph stays one").that(Changelog.lines("Faster start.")).isEqualTo(Arrays.asList("Faster start."));
        assertWithMessage("list marks dropped")
                .that(Changelog.lines("- Faster start\n* New menu\n\u2022 Fixes")).isEqualTo(Arrays.asList("Faster start", "New menu", "Fixes"));
        assertWithMessage("blank lines and CRLF").that(Changelog.lines("One\r\n\r\n  Two  \r\n")).isEqualTo(Arrays.asList("One", "Two"));
        assertWithMessage("a dash inside a line stays").that(Changelog.lines("- Wi-Fi - faster")).isEqualTo(Arrays.asList("Wi-Fi - faster"));
        assertWithMessage("a line of marks only is dropped").that(Changelog.lines("A\n- \n*")).isEqualTo(Arrays.asList("A"));
    }
}
