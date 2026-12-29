// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ui;

import static com.google.common.truth.Truth.assertThat;

import android.app.Activity;
import android.os.Looper;
import android.provider.Settings;
import android.view.View;
import android.widget.LinearLayout;

import java.util.ArrayList;
import java.util.List;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

/** A screen that is open takes another theme at once, without a restart. The animations of Android are removed here, ThemeFollowTest has the fade. */
@RunWith(RobolectricTestRunner.class)
@Config(shadows = NoVirtualDevices.class)
public final class ThemeLiveTest {
    private final List<Palette> drawn = new ArrayList<>();

    private static void choose(ThemeMode mode) {
        assertThat(LumenTheme.setMode(RuntimeEnvironment.getApplication(), mode)).isTrue();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    @Before public void light() {
        Settings.Global.putFloat(RuntimeEnvironment.getApplication().getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 0f);
        choose(ThemeMode.LIGHT);
    }

    @Test public void anOpenScreenFollowsTheChoiceUntilItLeaves() {
        ThemeFade fade = ThemeFade.activity(Robolectric.setupActivity(Activity.class), drawn::add);
        fade.start();
        assertThat(drawn).isEmpty();
        choose(ThemeMode.DARK);
        assertThat(drawn).containsExactly(LumenTheme.DARK);
        assertThat(fade.shown()).isSameInstanceAs(LumenTheme.DARK);
        fade.stop();
        choose(ThemeMode.LIGHT);
        assertThat(drawn).containsExactly(LumenTheme.DARK);
        fade.start();
        assertThat(drawn).containsExactly(LumenTheme.DARK, LumenTheme.LIGHT).inOrder();
    }

    @Test public void theAppThatChoosesDoesNotSwitchTwice() {
        ThemeFade fade = ThemeFade.activity(Robolectric.setupActivity(Activity.class), drawn::add);
        fade.start();
        LumenTheme.setMode(RuntimeEnvironment.getApplication(), ThemeMode.DARK);
        fade.apply(LumenTheme.palette(RuntimeEnvironment.getApplication()));
        assertThat(drawn).containsExactly(LumenTheme.DARK);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertThat(drawn).containsExactly(LumenTheme.DARK);
    }

    @Test public void aWindowFollowsWhileItIsOnTheScreen() {
        Activity a = Robolectric.setupActivity(Activity.class);
        LinearLayout root = new LinearLayout(a);
        ThemeFade.follow(root, drawn::add);
        choose(ThemeMode.DARK);
        assertThat(drawn).isEmpty();
        a.setContentView(root);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertThat(drawn).containsExactly(LumenTheme.DARK);
        choose(ThemeMode.LIGHT);
        assertThat(drawn).containsExactly(LumenTheme.DARK, LumenTheme.LIGHT).inOrder();
        a.setContentView(new View(a));
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        choose(ThemeMode.DARK);
        assertThat(drawn).hasSize(2);
    }

    /** The frozen picture has the scrim in it, so the live one below begins at nothing. The alpha of the view stays with the window. */
    @Test public void theScrimOfAWindowIsNeverDoubled() {
        Activity a = Robolectric.setupActivity(Activity.class);
        android.widget.FrameLayout root = new android.widget.FrameLayout(a);
        View scrim = new View(a);
        scrim.setBackground(new android.graphics.drawable.ColorDrawable(0x80000000));
        scrim.setAlpha(0f);
        root.addView(scrim);
        ThemeFade f = ThemeFade.follow(root, scrim, p -> { });
        f.fade(0);
        assertThat(scrim.getBackground().getAlpha()).isEqualTo(0);
        f.unfreeze();
        assertThat(scrim.getBackground().getAlpha()).isEqualTo(0x80);
        assertThat(scrim.getAlpha()).isEqualTo(0f);
    }

    @Test public void aScreenThatIsBuiltAnewKeepsTheFocus() {
        Activity a = Robolectric.setupActivity(Activity.class);
        LinearLayout before = rows(a), after = rows(a);
        a.setContentView(before);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        ((LinearLayout) before.getChildAt(1)).getChildAt(2).requestFocus();
        int[] path = ThemeFade.focusPath(before);
        a.setContentView(after);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertThat(ThemeFade.refocus(after, path)).isTrue();
        assertThat(((LinearLayout) after.getChildAt(1)).getChildAt(2).isFocused()).isTrue();
        after.removeViewAt(1);
        assertThat(ThemeFade.refocus(after, path)).isFalse();
    }

    /** Two groups of three rows that take the focus. */
    private static LinearLayout rows(Activity a) {
        LinearLayout page = new LinearLayout(a);
        for (int g = 0; g < 2; g++) {
            LinearLayout group = new LinearLayout(a);
            for (int i = 0; i < 3; i++) {
                View row = new View(a);
                row.setFocusable(true);
                row.setFocusableInTouchMode(true);
                group.addView(row, 20, 20);
            }
            page.addView(group);
        }
        return page;
    }
}
