// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.ui;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import android.graphics.Paint;
import android.graphics.Typeface;

import java.io.File;
import java.util.List;
import java.util.Map;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.testkit.AppTexts;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

/**
 * The labels of the tiles in every language, with the letters that Home draws them in: the name of the installer under its
 * tile, and the port and state of an input on its chip and its tile. Labels that are too long get smaller (LabelFit), and
 * none is cut. Home once showed "Install Lumen OS fo..." and "HDMI 1 (ARC) No...".
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 34)
public final class LabelFitTest {
    private static final File TREE = new File(System.getProperty("lumen.root")), SHARED = new File(TREE, "apps/core/lumen-common-strings/res");
    private static final Typeface SEMIBOLD = new Typeface.Builder(new File(TREE, "apps/core/lumen-ui/assets/fonts/InterVariable.ttf"))
            .setFontVariationSettings("'wght' 600, 'opsz' 24").setWeight(600).build();
    /** The room for a label in pixels of the design. */
    private static final float UNDER_A_TILE = 248 + 80, ON_A_CHIP = 392 - (24 + 32 + 16) - 28, ON_AN_INPUT = 392 - (28 + 40 + 20) - 28;

    private static float width(String s, float px) {
        Paint p = new Paint();
        p.setTypeface(SEMIBOLD);
        p.setTextSize(px);
        return p.measureText(s);
    }

    @Test
    public void theNameOfTheInstaller() throws Exception {
        File res = new File(TREE, "vendors/xgimi/apps/live-installer/res");
        List<String> languages = AppTexts.languages(SHARED, "lumen_strings.xml");
        assertThat(languages).isNotEmpty();
        float widest = 0;
        for (String l : languages) {
            String name = AppTexts.shown(l, SHARED, res).get("app_name");
            float w = width(name, 24);
            widest = Math.max(widest, w);
            assertWithMessage("%s \"%s\": %s of %s", l, name, w, UNDER_A_TILE).that(LabelFit.fits(w, UNDER_A_TILE)).isTrue();
        }
        assertWithMessage("in one size the longest one would be cut").that(widest).isGreaterThan(UNDER_A_TILE);
    }

    @Test
    public void theStateOfAPort() throws Exception {
        for (String l : AppTexts.languages(SHARED, "lumen_strings.xml")) {
            Map<String, String> t = AppTexts.shown(l, SHARED);
            for (String state : new String[] {"lumen_connected", "lumen_asleep", "lumen_no_signal", "lumen_not_connected"}) {
                String s = t.get(state);
                for (String port : new String[] {"HDMI 1 (ARC)", "HDMI 2", "USB"})
                    assertWithMessage("%s \"%s %s\"", l, port, s).that(LabelFit.fits(width(port, 24) + 16 + width(s, 22), ON_A_CHIP)).isTrue();
                assertWithMessage("%s \"%s\"", l, s).that(LabelFit.fits(width(s, 20), ON_AN_INPUT)).isTrue();
            }
        }
    }

    @Test
    public void howMuchSmaller() {
        assertThat(LabelFit.scale(100, 200)).isEqualTo(1f);
        assertThat(LabelFit.scale(1000, 100)).isEqualTo(LabelFit.MIN_SCALE);
        assertThat(LabelFit.fits(1000, 100)).isFalse();
    }
}
