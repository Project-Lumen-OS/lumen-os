// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertThat;

import android.graphics.Color;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.projector.R;
import org.lumen.testkit.NamedResources;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

/** The strip that takes the place of the menu while a picture setting is changed, in real pixels: the setting in the middle and its two neighbours. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 34, qualifiers = "w1920dp-h1080dp-mdpi", shadows = NamedResources.class)
public final class AdjustStripTest {
    /** The track of the setting in the middle, from its start to its end. */
    private static final float START = AdjustStrip.PAD + 28, LENGTH = AdjustStrip.W - 2 * START, TRACK = AdjustStrip.PAD + AdjustStrip.ROW_H + 84;

    @Before
    public void setUp() {
        NamedResources.use(R.class);
        MenuStyle.theme(false);                                 // a menu of another test may have left the light one
    }

    private static Drawn draw(AdjustStrip s) { return Drawn.of(s, AdjustStrip.W, AdjustStrip.H, 0); }

    private static AdjustStrip strip(AdjustStrip.Item above, AdjustStrip.Item now, AdjustStrip.Item below) {
        AdjustStrip s = new AdjustStrip(RuntimeEnvironment.getApplication());
        s.show(above, now, below);
        return s;
    }

    private static AdjustStrip.Item slider(String title, int value, boolean open) { return AdjustStrip.Item.slider(title, 0, 100, value, true, Integer.toString(value), open); }

    private static boolean filled(Drawn d, float part) { return d.accent(START + LENGTH * part, TRACK); }

    @Test
    public void theTrackIsFilledUpToTheValue() {
        AdjustStrip s = strip(slider("Contrast", 50, true), slider("Brightness", 25, true), slider("Saturation", 50, true));
        Drawn d = draw(s);
        assertThat(filled(d, 0.1f)).isTrue();
        assertThat(filled(d, 0.6f)).isFalse();
        assertThat(Color.alpha(d.at(0, 0))).isEqualTo(0);       // round corners over the film
        assertThat(Color.alpha(d.at(AdjustStrip.W / 2f, 6))).isGreaterThan(200);
        assertThat(filled(draw(strip(null, slider("Brightness", 100, true), null)), 0.9f)).isTrue();
        s.setShift(1f);                                        // UP and DOWN slide the rows
        assertThat(filled(draw(s), 0.1f)).isFalse();
        s.setShift(0f);
        assertThat(filled(draw(s), 0.1f)).isTrue();
    }

    @Test
    public void aChoiceHasArrowsAndNoTrack() {
        Drawn d = draw(strip(slider("Sharpness", 10, true), AdjustStrip.Item.choice("Colour temperature", "Standard", true), null));
        assertThat(d.accent(START + LENGTH - 10, AdjustStrip.PAD + AdjustStrip.ROW_H + AdjustStrip.CUR_H / 2f)).isTrue();
        assertThat(filled(d, 0.1f)).isFalse();
    }

    /** What is closed or was not read yet has no blue in it. */
    @Test
    public void aClosedRowDoesNotLookOpen() {
        assertThat(filled(draw(strip(null, slider("Brightness", 50, false), null)), 0.1f)).isFalse();
        AdjustStrip.Item unread = strip(null, AdjustStrip.Item.slider("Brightness", 0, 100, 0, false, "0", true), null).current();
        assertThat(unread.enabled).isFalse();
        assertThat(unread.value).isEqualTo("\u2026");
    }
}
