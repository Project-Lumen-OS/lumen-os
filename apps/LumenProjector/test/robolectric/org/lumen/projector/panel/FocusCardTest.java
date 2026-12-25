// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import android.view.KeyEvent;

import java.util.ArrayList;
import java.util.List;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.projector.R;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/** The keys of the manual focus, the same on every projector: a held arrow moves the lens, and whatever ends the hold stops it. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = {NamedResources.class, NoVirtualDevices.class})
public final class FocusCardTest {
    private final List<String> lens = new ArrayList<>();
    private FocusCard card;

    @Before public void card() {
        NamedResources.use(R.class);
        card = new FocusCard(RuntimeEnvironment.getApplication(), new FocusCard.Lens() {
            @Override public void start(int way) { lens.add("start " + way); }

            @Override public void feed() { lens.add("feed"); }

            @Override public void stop() { lens.add("stop"); }
        });
    }

    private FocusCard.Answer key(int action, int code, int repeat) { return card.key(new KeyEvent(0, 0, action, code, repeat)); }

    @Test public void aHeldArrowMovesTheLensUntilItGoesUp() {
        for (int code : new int[] {KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT}) {
            for (int repeat = 0; repeat < 3; repeat++) assertThat(key(KeyEvent.ACTION_DOWN, code, repeat)).isEqualTo(FocusCard.Answer.USED);
            assertThat(key(KeyEvent.ACTION_UP, code, 0)).isEqualTo(FocusCard.Answer.USED);
        }
        assertThat(lens).containsExactly("start 1", "feed", "feed", "stop", "start 0", "feed", "feed", "stop").inOrder();
    }

    @Test public void anyOtherKeyStopsAndCloses() {
        for (int code : new int[] {KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_1}) {
            assertWithMessage(KeyEvent.keyCodeToString(code)).that(key(KeyEvent.ACTION_DOWN, code, 0)).isEqualTo(FocusCard.Answer.CLOSES);
            assertThat(key(KeyEvent.ACTION_UP, code, 0)).isEqualTo(FocusCard.Answer.USED);
        }
        assertThat(lens).containsExactly("stop", "stop", "stop", "stop");
    }

    @Test public void theVolumeAndTheReportOfWeakBatteriesDoNothingHere() {
        for (int code : new int[] {KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_MUTE}) {
            assertThat(key(KeyEvent.ACTION_DOWN, code, 0)).isEqualTo(FocusCard.Answer.PASSES);
        }
        assertThat(key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_UNKNOWN, 0)).isEqualTo(FocusCard.Answer.USED);
        assertThat(lens).isEmpty();
    }
}
