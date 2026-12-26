// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.ak;

import static com.google.common.truth.Truth.assertThat;

import android.graphics.Bitmap;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.testkit.AppProcess;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

/** The camera measures the board that the vendor has asked for last, however late an earlier one is drawn. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w1920dp-h1080dp-mdpi")
public final class AkPatternTest {
    private final AkWarpView view = new AkWarpView(RuntimeEnvironment.getApplication());
    private final AkPattern pattern = new AkPattern(RuntimeEnvironment.getApplication(), new AkHost() {
        @Override public boolean ack(int type) { return true; }
        @Override public boolean standby() { return false; }
        @Override public boolean boards() { return true; }
    });

    private Bitmap shown() { return ReflectionHelpers.getField(pattern, "bitmap"); }

    @Test
    public void aBoardThatIsDrawnTooLateIsNotShown() {
        pattern.on(view);
        pattern.prepare(AkBoards.of(AkBoards.LCK1));         // its thread has not begun yet
        assertThat(pattern.show(AkBoards.of(AkBoards.LCK2))).isTrue();
        Bitmap second = shown();
        AppProcess.settle();
        assertThat(shown()).isSameInstanceAs(second);
        assertThat(pattern.show(AkBoards.of(AkBoards.LCK2))).isTrue();
        assertThat(shown()).isSameInstanceAs(second);
    }

    @Test
    public void aBoardThatIsReadyIsNotDrawnAgain() {
        pattern.on(view);
        pattern.prepare(AkBoards.of(AkBoards.LCK1));
        AppProcess.settle();
        Bitmap first = shown();
        assertThat(first).isNotNull();
        assertThat(pattern.show(AkBoards.of(AkBoards.LCK1))).isTrue();
        assertThat(shown()).isSameInstanceAs(first);
        pattern.release();
        assertThat(view.hasPattern()).isFalse();
        assertThat(pattern.show(null)).isFalse();
    }
}
