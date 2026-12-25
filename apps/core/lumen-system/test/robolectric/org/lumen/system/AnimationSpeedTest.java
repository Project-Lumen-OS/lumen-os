// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.system;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import android.content.Context;
import android.provider.Settings;

import java.util.List;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

/** The row Animation speed: one choice over the three animation scales of Android. */
@RunWith(RobolectricTestRunner.class)
public final class AnimationSpeedTest {
    private static final List<String> KEYS = List.of("window_animation_scale", "transition_animation_scale", "animator_duration_scale");
    private final Context app = RuntimeEnvironment.getApplication();

    private void store(float... scales) {
        for (int i = 0; i < scales.length; i++) Settings.Global.putFloat(app.getContentResolver(), KEYS.get(i), scales[i]);
    }

    private void stored(float scale) {
        for (String key : KEYS) assertWithMessage(key).that(Settings.Global.getFloat(app.getContentResolver(), key, -7f)).isEqualTo(scale);
    }

    @Test public void everyChoiceMovesAllThree() {
        assertThat(AnimationSpeed.TOKENS).asList().containsExactly("normal", "fast", "off").inOrder();
        float[] scales = {1f, 0.5f, 0f};
        for (int i : new int[] {2, 0, 1, 2}) {
            assertThat(AnimationSpeed.set(app, AnimationSpeed.TOKENS[i])).isTrue();
            stored(scales[i]);
            assertThat(AnimationSpeed.get(app)).isEqualTo(AnimationSpeed.TOKENS[i]);
        }
        assertThat(AnimationSpeed.set(app, "slow")).isFalse();
        stored(0f);
    }

    @Test public void scalesSetInTheDeveloperOptions() {
        store(1f, 1f, 1f);
        assertThat(AnimationSpeed.get(app)).isEqualTo("normal");
        for (float[] apart : new float[][] {{0f, 1f, 0f}, {1.5f, 1.5f, 1.5f}, {0.5f, 0.5f, 0f}}) {
            store(apart);
            assertThat(AnimationSpeed.get(app)).isNull();
        }
    }

    @Test public void settingsThatRefuse() {
        assertThat(AnimationSpeed.get(new Refusing(app))).isNull();
        assertThat(AnimationSpeed.set(new Refusing(app), "off")).isFalse();
    }
}
