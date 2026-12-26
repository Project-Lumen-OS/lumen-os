// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import static com.google.common.truth.Truth.assertThat;

import android.content.Context;
import android.content.ContextWrapper;

import org.junit.Test;

/** A display that is on, off, or gives no answer: that one is neither, so nothing lights a projector on a guess. */
public final class ScreenStateTest extends Projector {
    @Test public void onAndOff() {
        assertThat(ScreenState.now(app)).isEqualTo(ScreenState.ON);
        display(false);
        assertThat(ScreenState.now(app)).isEqualTo(ScreenState.OFF);
        assertThat(ScreenState.OFF.isOff()).isTrue();
        assertThat(ScreenState.OFF.isOn()).isFalse();
    }

    @Test public void noAnswerIsNeither() {
        Context silent = new ContextWrapper(app) {
            @Override public Object getSystemService(String name) { throw new IllegalStateException("the system server is gone"); }
        };
        assertThat(ScreenState.now(silent)).isEqualTo(ScreenState.UNKNOWN);
        assertThat(ScreenState.of(null)).isEqualTo(ScreenState.UNKNOWN);
        assertThat(ScreenState.UNKNOWN.isOn()).isFalse();
        assertThat(ScreenState.UNKNOWN.isOff()).isFalse();
    }
}
