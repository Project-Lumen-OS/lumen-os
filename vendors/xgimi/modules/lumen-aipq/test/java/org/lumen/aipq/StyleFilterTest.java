// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.aipq;

import static com.google.common.truth.Truth.assertThat;

import org.junit.jupiter.api.Test;

/** Which option of the style filter the path of the vendor is. */
final class StyleFilterTest {
    @Test
    void onlyAFileThatIsNotThatOfTheModelIsAFilter() {
        assertThat(StyleFilter.original("G0082")).isEqualTo("/mnt/vendor/xgimiconfig/G0082/HDR/3dlut0.cube");
        for (String none : new String[] {null, "", StyleFilter.original("G0082")}) assertThat(StyleFilter.token(none, "G0082")).isEqualTo("original");
        for (String other : new String[] {"/data/lens3.cube", StyleFilter.original("G0070")}) assertThat(StyleFilter.token(other, "G0082")).isEqualTo("custom");
    }

    @Test
    void imaxTakesNone() {
        for (int mode = 0; mode <= 60; mode++) assertThat(StyleFilter.allowed(mode)).isEqualTo(mode != 2);
    }
}
