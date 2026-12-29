// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.keyboard;

import static com.google.common.truth.Truth.assertWithMessage;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;

import java.util.Locale;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

/** The key that types a space looks like one, also with the name of a language on it: with the name alone people did not find it. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 34)
public final class SpaceBarTest {
    /** The key and the size of its words as on a projector (res/values/dimens.xml, 320 dpi). */
    private static final int WIDTH = 376, HEIGHT = 56, TEXT = 32;

    @Test
    public void theSignOfASpaceIsUnderEveryName() {
        for (KeyboardLanguage l : KeyboardLanguage.values()) {
            String name = LanguagePolicy.ownName(l, Locale.US);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setColor(Color.WHITE);
            p.setTextAlign(Paint.Align.CENTER);
            p.setTextSize(TEXT);
            Bitmap key = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888);
            SpaceBar.draw(new Canvas(key), WIDTH, HEIGHT, name, p);
            int line = -1;
            for (int y = HEIGHT - 1; y >= 0 && line < 0; y--) if (painted(key, y) == WIDTH) line = y;
            assertWithMessage(name + ": a line from one end of the key to the other").that(line).isGreaterThan(HEIGHT * 3 / 4);
            assertWithMessage(name + ": its ends go up").that(Color.alpha(key.getPixel(0, line - 8)) > 0 && Color.alpha(key.getPixel(WIDTH - 1, line - 8)) > 0).isTrue();
            Rect words = new Rect();
            p.getTextBounds(name, 0, name.length(), words);
            assertWithMessage(name + ": fits between the ends").that(words.width()).isLessThan(WIDTH - 20);
            int above = line;
            while (painted(key, above) == WIDTH) above--;
            assertWithMessage(name + ": the name stands above the line").that(painted(key, above)).isLessThan(WIDTH / 4);
            assertWithMessage(name + ": the name is there").that(painted(key, HEIGHT / 2)).isGreaterThan(10);
        }
    }

    private static int painted(Bitmap b, int y) {
        int n = 0;
        for (int x = 0; x < b.getWidth(); x++) if (Color.alpha(b.getPixel(x, y)) > 0) n++;
        return n;
    }
}
