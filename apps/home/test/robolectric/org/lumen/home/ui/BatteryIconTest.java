// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.ui;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.GraphicsMode;

/** The battery in the corner of Home, in real pixels. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public final class BatteryIconTest {
    private static Bitmap drawn(int level, boolean adapter) {
        BatteryIcon icon = new BatteryIcon(level, adapter);
        icon.setBounds(0, 0, 300, 300);
        Bitmap b = Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888);
        icon.draw(new Canvas(b));
        return b;
    }

    /** How far the fill reaches along the middle of the lower half, inside of the outline. */
    private static int fill(Bitmap b) {
        int x = 40;
        while (x < 215 && Color.alpha(b.getPixel(x, 175)) == 255) x++;
        return x - 40;
    }

    @Test public void theFillIsAsLongAsTheBatteryIsFull() {
        assertThat(fill(drawn(0, false))).isEqualTo(0);
        int quarter = fill(drawn(25, false)), half = fill(drawn(50, false)), full = fill(drawn(100, false));
        assertThat(quarter).isWithin(3).of(40);
        assertThat(half - quarter).isWithin(3).of(45);
        assertThat(full - half).isWithin(3).of(90);
    }

    /** The bolt is seen on a battery that is full and on one that is empty. */
    @Test public void withTheAdapterThereIsABolt() {
        for (int level : new int[] {1, 50, 100}) assertWithMessage("%s %%", level).that(drawn(level, true).sameAs(drawn(level, false))).isFalse();
    }
}
