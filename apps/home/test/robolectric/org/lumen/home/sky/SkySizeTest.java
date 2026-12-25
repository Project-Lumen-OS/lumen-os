// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.sky;

import static com.google.common.truth.Truth.assertWithMessage;

import org.junit.Test;
import org.lumen.home.ui.UiScale;

/**
 * The living sky's bitmaps in the three UI modes (1.0.1): 1080p exactly as before, the soft layers (sky
 * gradient, clouds, fog) never above their 1080p size, the crisp ones (land silhouettes, moon) at the
 * real pixels, and the memory per rendered minute.
 */
public final class SkySizeTest {
    private static final double MB = 1024.0 * 1024;

    @Test
    public void theSizesOfTheLayers() {
        // 1080p: 1.0.1's layers
        int[] z = SkyRenderer.sizes(1f);
        assertWithMessage("1080p sky half resolution").that(z[SkyRenderer.SKY_W] + "x" + z[SkyRenderer.SKY_H]).isEqualTo("960x540");
        assertWithMessage("1080p land full resolution").that(z[SkyRenderer.LAND_W] + "x" + z[SkyRenderer.LAND_H]).isEqualTo("1920x620");
        assertWithMessage("1080p cloud half resolution").that(z[SkyRenderer.CLOUD_PX_W] + "x" + z[SkyRenderer.CLOUD_PX_H]).isEqualTo("410x160");
        assertWithMessage("1080p moon 1:1").that(String.valueOf(z[SkyRenderer.MOON])).isEqualTo("80");
        assertWithMessage("1080p fog quarter resolution").that(z[SkyRenderer.FOG_PX_W] + "x" + z[SkyRenderer.FOG_PX_H]).isEqualTo("625x80");
        String[] land = {"1920x620", "2560x827", "3840x1240"};
        String[] moon = {"80", "107", "160"};
        double[] maxMb = {8.5, 12.5, 23};
        for (int i = 0; i < UiScale.MODES.length; i++) {
            int w = UiScale.MODES[i][0], h = UiScale.MODES[i][1];
            float s = UiScale.scale(w, h);
            int[] y = SkyRenderer.sizes(s);
            String m = w + "x" + h + " ";
            // soft: the 1080p sizes at every mode
            assertWithMessage(m + "soft layers keep 1080p's size").that(y[SkyRenderer.SKY_W] == z[SkyRenderer.SKY_W] && y[SkyRenderer.SKY_H] == z[SkyRenderer.SKY_H]
                    && y[SkyRenderer.CLOUD_PX_W] == z[SkyRenderer.CLOUD_PX_W] && y[SkyRenderer.FOG_PX_W] == z[SkyRenderer.FOG_PX_W]).isTrue();
            // crisp: the land and the moon at the real pixels
            assertWithMessage(m + "land at the real resolution").that(y[SkyRenderer.LAND_W] + "x" + y[SkyRenderer.LAND_H]).isEqualTo(land[i]);
            // the land layer starts on a whole real pixel and ends at the bottom edge: drawn 1:1, never resampled
            float top = SkyRenderer.landTop(s) * s;
            assertWithMessage(m + "land 1:1 on whole pixels (top " + top + ")").that(Math.abs(top - Math.round(top)) < 1e-3f && Math.round(top) + y[SkyRenderer.LAND_H] == h
                    && y[SkyRenderer.LAND_W] == w && SkyRenderer.landTop(s) <= Scenes.LAND_TOP).isTrue();
            assertWithMessage(m + "moon at the real resolution").that(String.valueOf(y[SkyRenderer.MOON])).isEqualTo(moon[i]);
            double mb = SkyRenderer.frameBytes(s) / MB;
            assertWithMessage(m + String.format(java.util.Locale.ROOT, "frame %.1f MiB <= %.1f", mb, maxMb[i])).that(mb <= maxMb[i]).isTrue();
        }
    }
}
