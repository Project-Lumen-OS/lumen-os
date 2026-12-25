// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;

import java.time.Duration;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.projector.R;
import org.lumen.projector.audio.PeqEngine;
import org.lumen.projector.audio.PeqProfile;
import org.lumen.projector.audio.Play6Peq;
import org.lumen.projector.ui.ChoiceRow;
import org.lumen.testkit.NamedResources;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

/** The equalizer in the menu of the Play 6: one row with the presets, there only while the equalizer can work. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = NamedResources.class)
public final class Play6PeqPageTest {
    private final Application app = RuntimeEnvironment.getApplication();

    @Test public void theRowComesAndGoesAndRoundTheEnds() {
        NamedResources.use(R.class);
        ReflectionHelpers.setStaticField(PeqEngine.class, "sEngine", null);
        Play6Peq.install(app);
        PeqPage page = new PeqPage(app, PeqEngine.get(), () -> { });
        assertThat(page.page().rows()).hasSize(1);
        ChoiceRow row = (ChoiceRow) page.page().rows().get(0);
        assertThat(row.getTitle().toString()).isEqualTo("eq_title");
        assertThat(row.getVisibility()).isEqualTo(View.GONE);
        page.show(0, true, null);
        assertThat(row.getVisibility()).isEqualTo(View.VISIBLE);
        assertThat(row.getSelected()).isEqualTo(PeqProfile.FLAT);
        row.onKeyDown(KeyEvent.KEYCODE_DPAD_LEFT, new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT));
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400));
        assertThat(PeqEngine.get().setting(0).preset).isEqualTo(PeqProfile.NIGHT);
        page.show(0, false, null);
        assertThat(row.getVisibility()).isEqualTo(View.GONE);
    }
}
