// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.screen;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.os.Handler;
import android.os.Looper;
import android.view.View;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.home.data.HomeData;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

/** A new layout: the screen is built once, when it has faded out and its data is there, whichever comes last. */
@RunWith(RobolectricTestRunner.class)
public final class RelayoutTest {
    private final HomeData old = new HomeData(), fresh = new HomeData();
    private final List<HomeData> built = new ArrayList<>();
    private boolean shown = true;
    private final Relayout r = new Relayout(new Handler(Looper.getMainLooper()), new View[] {new View(RuntimeEnvironment.getApplication())}, () -> shown, built::add);

    private static void pass(long ms) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms)); }

    @Test public void theDataComesWhileTheScreenFades() {
        r.start(() -> old);
        assertThat(r.take(fresh)).isTrue();
        assertThat(built).isEmpty();
        assertThat(r.holds(fresh)).isTrue();
        pass(5_000);
        assertThat(built).containsExactly(fresh);
        assertThat(r.take(fresh)).isFalse();
    }

    @Test public void theDataComesLater() {
        r.start(() -> old);
        pass(800);
        assertThat(built).isEmpty();
        r.take(fresh);
        assertThat(built).containsExactly(fresh);
        pass(5_000);
        assertThat(built).hasSize(1);
    }

    /** What is shown is laid out anew, and what comes afterwards is no part of it any more. */
    @Test public void noDataComes() {
        r.start(() -> old);
        pass(1_199);
        assertThat(built).isEmpty();
        pass(1);
        assertThat(built).containsExactly(old);
        assertThat(r.take(fresh)).isFalse();
    }

    @Test public void twoChangesOneAfterTheOther() {
        r.start(() -> old);
        pass(200);
        r.start(() -> old);
        r.take(fresh);
        pass(5_000);
        assertThat(built).containsExactly(fresh);
    }

    /** Behind another app nothing fades. */
    @Test public void homeIsNotOnScreen() {
        shown = false;
        r.start(() -> old);
        r.take(fresh);
        assertThat(built).containsExactly(fresh);
    }
}
