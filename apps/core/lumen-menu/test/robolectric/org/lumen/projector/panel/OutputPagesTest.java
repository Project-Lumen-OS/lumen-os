// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertThat;

import android.app.Application;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.audio.OutputDevice;
import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;
import org.lumen.menu.Model;
import org.lumen.projector.R;
import org.lumen.projector.ui.Page;
import org.lumen.testkit.NamedResources;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/** The page of the sound outputs while Bluetooth and HDMI-CEC take their time: it is there at once, and a late scan never stands over a newer one. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = NamedResources.class)
public final class OutputPagesTest {
    private final Application app = RuntimeEnvironment.getApplication();
    private final List<Consumer<OutputDevice.Scan>> asked = new ArrayList<>();
    private final List<Page> pushed = new ArrayList<>();
    private final OutputPages pages = new OutputPages(app, Model.of("g0082").menu, "Sound", new OutputPages.Host() {
        @Override public void choose(FeatureId f, String token) { throw new AssertionError(); }
        @Override public void refresh() { }
        @Override public void push(Page p) { pushed.add(p); }
        @Override public void back(Page from) { }
        @Override public boolean onTop(Page p) { return true; }
        @Override public boolean formatShown(MenuState st) { return false; }
        @Override public CharSequence label(FeatureId f, String token) { return "the " + token; }
        @Override public void failed() { }
    }, asked::add);

    @Before
    public void names() { NamedResources.use(R.class); }

    private static MenuState chosen(String token) {
        return MenuState.builder().options(FeatureId.SOUND_OUTPUT, List.of("auto", "speaker", "bt")).put(FeatureId.SOUND_OUTPUT, token).build();
    }

    private static OutputDevice.Scan headphones(String name) {
        return new OutputDevice.Scan(List.of(new OutputDevice(OutputDevice.BT, "11:22", name, false, true)), null, OutputDevice.BT, "11:22", null);
    }

    private String text() { return text(((SheetPage) pushed.get(0)).sheet, new StringBuilder()).toString(); }

    private static StringBuilder text(View v, StringBuilder out) {
        if (v instanceof TextView) out.append(((TextView) v).getText()).append('\n');
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) text(((ViewGroup) v).getChildAt(i), out);
        return out;
    }

    @Test
    public void thePageDoesNotWaitForBluetooth() {
        pages.open(chosen("bt"));
        assertThat(text()).contains("the bt");
        asked.get(0).accept(headphones("Sony WH"));
        assertThat(text()).contains("Sony WH");
    }

    @Test
    public void aLateScanDoesNotStandOverANewerOne() {
        pages.open(chosen("bt"));
        pages.apply(chosen("bt"));
        asked.get(1).accept(headphones("the new ones"));
        asked.get(0).accept(headphones("the old ones"));
        assertThat(text()).contains("the new ones");
        assertThat(text()).doesNotContain("the old ones");
    }
}
