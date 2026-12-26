// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.ui;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.projector.R;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/**
 * A step on a slider waits for the next one before it goes out. When its row leaves sooner it goes out then, and the answer may draw the page
 * anew in the middle of that. The list crashed in the next drawing.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w1920dp-h1080dp-mdpi", shadows = {NamedResources.class, NoVirtualDevices.class})
public final class PagedPanelTest {
    private Activity window;
    private final List<Integer> sent = new ArrayList<>();
    private final Page root = new Page("root"), other = new Page("other");
    private PagedPanel panel;
    private View view;
    private SliderRow slider;

    @Before public void aPanelWithASlider() {
        NamedResources.use(R.class);
        window = Robolectric.buildActivity(Activity.class).setup().get();
        for (String t : new String[] {"a", "b", "c"}) root.add(new TextRow(window, t));
        slider = root.add(new SliderRow(window, "light", 0, 10, (row, value) -> {
            sent.add(value);
            panel.refreshPage();
        }));
        for (String t : new String[] {"d", "e", "f"}) root.add(new TextRow(window, t));
        for (String t : new String[] {"g", "h"}) other.add(new TextRow(window, t));
        slider.setValue(5);
        panel = new PagedPanel(root);
        view = panel.onCreateView(window);
        window.setContentView(view);
        idle(0);
    }

    private static void idle(long ms) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms)); }

    private void step() {
        slider.requestFocus();
        slider.onKeyDown(KeyEvent.KEYCODE_DPAD_RIGHT, new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT));
        assertThat(sent).isEmpty();
    }

    /** The list as it is drawn: every place has a row, and every row is there once. */
    private void shows(Page page) {
        ViewGroup list = (ViewGroup) page.rows().get(0).getParent();
        List<View> there = new ArrayList<>();
        for (int i = 0; i < list.getChildCount(); i++) there.add(list.getChildAt(i));
        assertThat(there).containsExactlyElementsIn(page.rows()).inOrder();
        view.draw(new Canvas(Bitmap.createBitmap(1920, 1080, Bitmap.Config.ARGB_8888)));
    }

    @Test public void anotherPageOpensBeforeTheStepWentOut() {
        step();
        panel.push(other);
        assertThat(sent).containsExactly(6);
        shows(other);
        idle(5_000);
        assertThat(sent).containsExactly(6);
        panel.pop();
        shows(root);
    }

    @Test public void thePageIsDrawnAnewBeforeTheStepWentOut() {
        step();
        panel.refreshPage();
        assertThat(sent).containsExactly(6);
        shows(root);
        idle(1_000);
        assertThat(slider.isFocused()).isTrue();
    }
}
