// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core.android;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import android.graphics.RectF;
import android.text.TextPaint;
import android.view.View;

import java.io.File;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.moduleapi.CoreProtocol;
import org.lumen.projector.R;
import org.lumen.projector.ui.OverlayHost;
import org.lumen.testkit.Legible;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.lumen.testkit.OwnWindows;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.util.ReflectionHelpers;

/** The card of a module on a screen of 1920 x 1080. The fault: a card that Core has taken, and whose lines are cut or fall off its lower edge. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 34, qualifiers = "w1920dp-h1080dp-mdpi", shadows = {NamedResources.class, NoVirtualDevices.class})
public final class CardRoomTest {
    private static final String TITLE = "The memory was short 12 min ago.", LINE = "Largest: Lumen Play 1512 MB, Lumen Home 210 MB, ";

    @Before public void aProjector() throws Exception {
        Legible.inter(new File(System.getProperty("projector.font")));
        NamedResources.use(R.class);
        noWindows();
    }

    @After public void noWindows() {
        for (Class<?> c : new Class<?>[] {OverlayHost.class, CoreOverlay.class}) ReflectionHelpers.setStaticField(c, "sInstance", null);
    }

    private static View shown(Map<String, Object> card) {
        CoreOverlay.get(RuntimeEnvironment.getApplication()).card(card);
        return OwnWindows.of("LumenCard");
    }

    private static Map<String, Object> text() {
        assertThat(TITLE).hasLength(CoreProtocol.CARD_TITLE_CHARS);
        assertThat(LINE).hasLength(CoreProtocol.CARD_LINE_CHARS);
        Map<String, Object> card = new HashMap<>();
        card.put(CoreProtocol.KEY_TITLE, TITLE);
        card.put(CoreProtocol.KEY_TEXT, Collections.nCopies(CoreProtocol.CARD_LINES, LINE).toArray(new String[0]));
        return card;
    }

    @Test public void everyLineIsThereAsAWholeAndTheCardIsNoLargerThanItsText() {
        View card = shown(text());
        TextPaint title = ReflectionHelpers.getField(card, "title"), body = ReflectionHelpers.getField(card, "body");
        float side = ReflectionHelpers.<Float>getField(card, "padH"), edge = ReflectionHelpers.<Float>getField(card, "padV");
        int w = ReflectionHelpers.getField(card, "w"), h = ReflectionHelpers.getField(card, "h");
        float widest = Math.max(title.measureText(TITLE), body.measureText(LINE));
        assertWithMessage("the width").that((float) w).isWithin(1).of(widest + 2 * side);
        float lines = CoreProtocol.CARD_LINES * (body.getFontMetrics().descent - body.getFontMetrics().ascent);
        assertWithMessage("the height").that((float) h).isGreaterThan(2 * edge + lines + title.getTextSize());
        assertWithMessage("a small part of the picture").that(h).isLessThan(1080 / 3);
    }

    private static int width(String... lines) { return ReflectionHelpers.getField(shown(Map.of(CoreProtocol.KEY_TEXT, lines)), "w"); }

    /** The window hangs on its right edge and the text stands at its left one: a card that is a little narrower with each look has its text jump over the film. */
    @Test public void theCardStaysWhereItIsWhileItsNumbersChange() {
        int w = width("Processor: 40%, core 60%, 61 \u00b0C");
        assertWithMessage("a 1 is as wide as a 4").that(width("Processor: 41%, core 71%, 61 \u00b0C")).isEqualTo(w);
        assertWithMessage("a digit less").that(width("Processor: 8%, core 11%, 61 \u00b0C")).isEqualTo(w);
        int wider = width("Processor: 100%, core 100%, 61 \u00b0C");
        assertThat(wider).isGreaterThan(w);
        assertThat(width("Processor: 40%, core 60%, 61 \u00b0C")).isEqualTo(wider);
        int other = width("Processor: 40%");
        assertWithMessage("another text").that(other).isLessThan(w);
        assertThat(width("Processor: 40%, 6")).isGreaterThan(other);
        CoreOverlay.get(RuntimeEnvironment.getApplication()).card(null);
        assertWithMessage("a new card").that(width("Processor: 40%")).isEqualTo(other);
    }

    @Test public void aChartUnderTheTextKeepsItsSize() {
        Map<String, Object> card = text();
        card.put(CoreProtocol.KEY_BARS, new int[] {1, 2, 3});
        card.put(CoreProtocol.KEY_BARS_MAX, 3);
        RectF chart = ReflectionHelpers.getField(shown(card), "chart");
        assertThat(chart.width()).isWithin(1).of(CoreProtocol.CARD_IMG);
        assertThat(chart.height()).isWithin(1).of(CoreProtocol.CARD_IMG / 2f);
    }
}
