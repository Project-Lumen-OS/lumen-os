// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;

import java.time.Duration;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.projector.R;
import org.lumen.projector.audio.HidlPeq;
import org.lumen.projector.audio.PeqEngine;
import org.lumen.projector.audio.PeqProfile;
import org.lumen.projector.ui.ChoiceRow;
import org.lumen.projector.ui.EqBandsRow;
import org.lumen.projector.ui.NavRow;
import org.lumen.projector.ui.Row;
import org.lumen.testkit.NamedResources;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

/** The equalizer in the menu of a projector where the user can draw a curve: the keys, what they store, what a read may change. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = NamedResources.class)
public final class PeqPageTest {
    private static final int MOVIE = 1, MUSIC = 2;

    private final Application app = RuntimeEnvironment.getApplication();
    private PeqEngine eq;
    private PeqPage page;
    private ChoiceRow preset;
    private EqBandsRow bands;
    private NavRow reset;

    @Before public void open() {
        NamedResources.use(R.class);
        ReflectionHelpers.setStaticField(PeqEngine.class, "sEngine", null);
        HidlPeq.install(app);
        eq = PeqEngine.get();
        page = new PeqPage(app, eq, () -> { });
        preset = (ChoiceRow) page.page().rows().get(1);
        bands = (EqBandsRow) page.page().rows().get(2);
        reset = (NavRow) page.page().rows().get(3);
        page.show(MOVIE, true, "saved for Movie");
    }

    private static void press(Row row, int key) {
        row.onKeyDown(key, new KeyEvent(KeyEvent.ACTION_DOWN, key));
        row.onKeyUp(key, new KeyEvent(KeyEvent.ACTION_UP, key));
    }

    private static void ms(long ms) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms)); }

    private static void up(EqBandsRow bands, int times) {
        for (int i = 0; i < times; i++) press(bands, KeyEvent.KEYCODE_DPAD_UP);
    }

    @Test public void aPresetIsStoredForTheSoundModeOnScreen() {
        press(preset, KeyEvent.KEYCODE_DPAD_RIGHT);
        press(preset, KeyEvent.KEYCODE_DPAD_RIGHT);
        ms(400);
        assertThat(eq.setting(MOVIE).preset).isEqualTo(PeqProfile.VOICE);
        assertThat(eq.setting(MUSIC).preset).isEqualTo(PeqProfile.FLAT);
        assertThat(bands.getValues()).isEqualTo(eq.setting(MOVIE).curve());
        page.show(MUSIC, true, "saved for Music");
        assertThat(preset.getSelected()).isEqualTo(PeqProfile.FLAT);
        assertThat(bands.getValues()).isEqualTo(new int[7]);
    }

    /** The preset jumped back and could not be changed: a read had put the stored one over the step that waited. */
    @Test public void aReadLeavesTheStepThatWaits() {
        press(preset, KeyEvent.KEYCODE_DPAD_RIGHT);
        ms(100);
        page.show(MOVIE, true, "saved for Movie");
        assertThat(preset.getSelected()).isEqualTo(PeqProfile.BASS);
        ms(300);
        assertThat(eq.setting(MOVIE).preset).isEqualTo(PeqProfile.BASS);
    }

    @Test public void aBandMovesTheChoiceToTheUsersOwnCurve() {
        press(bands, KeyEvent.KEYCODE_DPAD_RIGHT);
        press(bands, KeyEvent.KEYCODE_DPAD_CENTER);
        up(bands, 3);
        assertThat(preset.getSelected()).isEqualTo(eq.profile.custom());
        page.show(MOVIE, true, "saved for Movie");
        ms(300);
        assertThat(eq.setting(MOVIE).curve()).isEqualTo(new int[] {0, 3, 0, 0, 0, 0, 0});
        press(reset, KeyEvent.KEYCODE_DPAD_CENTER);
        assertThat(eq.setting(MOVIE).preset).isEqualTo(PeqProfile.FLAT);
    }

    @Test public void theBandsTogetherEndAtSixDecibels() {
        eq.draw(MOVIE, new int[] {0, 0, 0, 12, 0, 0, 0});
        page.show(MOVIE, true, "saved for Movie");
        for (int i = 0; i < 4; i++) press(bands, KeyEvent.KEYCODE_DPAD_RIGHT);
        press(bands, KeyEvent.KEYCODE_DPAD_CENTER);
        up(bands, 6);
        ms(300);
        int[] drawn = eq.setting(MOVIE).curve();
        assertThat(drawn[4]).isLessThan(6);
        assertThat(eq.profile.allowed(drawn)).isTrue();
    }

    @Test public void whileItCannotWorkNoKeyChangesAnything() {
        for (Object[] c : new Object[][] {{MOVIE, false}, {-1, true}, {-1, false}}) {
            page.show((Integer) c[0], (Boolean) c[1], "why");
            for (Row row : new Row[] {preset, bands, reset}) {
                assertThat(row.isRowEnabled()).isFalse();
                press(row, KeyEvent.KEYCODE_DPAD_RIGHT);
                press(row, KeyEvent.KEYCODE_DPAD_CENTER);
            }
            assertThat(preset.getVisibility()).isEqualTo(View.VISIBLE);
            assertThat(preset.getSelected()).isEqualTo(-1);
        }
        ms(1_000);
        assertThat(eq.setting(MOVIE).preset).isEqualTo(PeqProfile.FLAT);
    }
}
