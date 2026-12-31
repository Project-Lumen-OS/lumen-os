// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.os.Looper;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.menu.FeatureId;
import org.lumen.hdmiports.HdmiPorts;
import org.lumen.menu.MenuState;
import org.lumen.projector.R;
import org.lumen.projector.panel.SourcePage.PortRow;
import org.lumen.projector.ui.NavRow;
import org.lumen.projector.ui.Page;
import org.lumen.testkit.FakePorts;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLog;
import org.robolectric.util.ReflectionHelpers;

/** The HDMI ports in the menu: the input picker, the page HDMI and the tile, over the one HDMI app that Lumen Home asks too. */
@RunWith(RobolectricTestRunner.class)
@Config(shadows = {NamedResources.class, NoVirtualDevices.class})
public final class SourcePageTest {
    private final Application app = RuntimeEnvironment.getApplication();
    private final List<Integer> painted = new ArrayList<>();
    private boolean untouched = true;
    private int closed;
    private SourcePage picker;

    private final SourcePage.Host host = new SourcePage.Host() {
        @Override public void refreshPage(Page page, int focus) { painted.add(focus); }

        @Override public boolean untouched() { return untouched; }

        @Override public void closeThen(Runnable r) {
            closed++;
            r.run();
        }
    };

    @Before public void aProjector() {
        NamedResources.use(R.class);
        FakePorts.install(app);
        picker = new SourcePage(app, host);
    }

    /** The worker of a page has read, and the page has the answer. */
    private static void read(Class<?> page) throws Exception {
        ReflectionHelpers.<ExecutorService>getStaticField(page, "BG").submit(() -> { }).get();
        shadowOf(Looper.getMainLooper()).idle();
    }

    private void reload() throws Exception {
        picker.reload();
        read(InputPorts.class);
    }

    private PortRow row(int i) { return (PortRow) picker.page.rows().get(i); }

    @Test public void thePickerListsEveryPortAndMarksTheOneOnScreen() throws Exception {
        reload();
        assertThat(picker.page.rows()).hasSize(FakePorts.SAID.length);
        for (int i = 0; i < FakePorts.SAID.length; i++) {
            String[] said = FakePorts.SAID[i];
            assertThat(String.valueOf(row(i).port)).isEqualTo(said[0]);
            assertThat(row(i).getTitle()).isEqualTo(said[2].isEmpty() ? said[1] : said[1] + " \u00b7 " + said[2]);
            assertThat(row(i).radioValue()).isEqualTo(said[3]);
            assertThat(row(i).radioSelected()).isEqualTo(!said[4].isEmpty());
        }
        assertThat(painted).containsExactly(1);                                    // it opens on the port that is on screen
    }

    @Test public void anUnchangedAnswerIsNotDrawnAgainAndAMoveOfTheUserIsKept() throws Exception {
        reload();
        reload();
        assertThat(painted).hasSize(1);
        untouched = false;
        FakePorts.shown = new int[] {3};
        reload();
        assertThat(painted).containsExactly(1, -1).inOrder();
        assertThat(row(1).radioSelected()).isFalse();
        assertThat(row(2).radioSelected()).isTrue();
    }

    /** The user was faster than the ports: the answer comes to a closed page, and the next opening starts on the port on screen all the same. */
    @Test public void anAnswerAfterTheEndCountsForNothing() throws Exception {
        picker.reload();
        picker.page.hidden();
        read(InputPorts.class);
        assertThat(painted).isEmpty();
        reload();
        assertThat(painted).containsExactly(1);
    }

    /** Nobody follows the ports for a page that is closed: it would hold the menu that it belongs to. */
    @Test public void aClosedPageFollowsNoPorts() throws Exception {
        HdmiPage hdmi = new HdmiPage(app, page -> { });
        int before = followers();
        hdmi.page.shown();
        assertThat(followers()).isEqualTo(before + 1);
        read(HdmiPage.class);
        hdmi.page.hidden();
        assertThat(followers()).isEqualTo(before);
    }

    private int followers() { return shadowOf(app.getContentResolver()).getContentObservers(HdmiPorts.PORTS_URI).size(); }

    @Test public void thePortOnScreenOnlyClosesTheMenu() throws Exception {
        reload();
        long now = SystemClock.uptimeMillis();
        for (int action : new int[] {KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP}) row(1).dispatchKeyEvent(new KeyEvent(now, now, action, KeyEvent.KEYCODE_DPAD_CENTER, 0));
        assertThat(closed).isEqualTo(1);
        read(InputPorts.class);
        assertThat(ShadowLog.getLogsForTag("LumenSource")).isEmpty();
    }

    @Test public void thePageHdmiSaysTheSame() throws Exception {
        HdmiPage hdmi = new HdmiPage(app, page -> { });
        ReflectionHelpers.callInstanceMethod(hdmi, "reload");
        read(HdmiPage.class);
        List<String> rows = new ArrayList<>(), said = new ArrayList<>();
        for (View v : hdmi.page.rows()) if (v instanceof NavRow) rows.add(((NavRow) v).getTitle() + ": " + ((NavRow) v).getValue());
        for (String[] s : FakePorts.SAID) said.add((s[2].isEmpty() ? s[1] : s[1] + " \u00b7 " + s[2]) + ": " + s[3]);
        assertThat(rows).containsExactlyElementsIn(said).inOrder();
    }

    /** The tile of the quick menu names the device, and Android's own screen when no input is shown. */
    @Test public void theTileNamesWhatIsOnScreen() throws Exception {
        TestProjector.profile(app, "\"input\": {}");
        ModuleScreens rows = new ModuleScreens(app, MenuController.profile(app));
        assertThat(tile(rows)).isEqualTo("PlayStation 5");
        FakePorts.shown = new int[] {3};
        assertThat(tile(rows)).isEqualTo("HDMI 3");
        FakePorts.shown = new int[0];
        assertThat(tile(rows)).isEqualTo("lumen_m_input_android");
    }

    /** The ports are read on a worker. */
    private static String tile(ModuleScreens rows) throws Exception {
        String[] out = new String[1];
        Thread t = new Thread(() -> {
            MenuState.Builder b = MenuState.builder();
            rows.read(MenuState.builder().build(), b);
            MenuState now = b.build();
            out[0] = String.valueOf(now.label(FeatureId.INPUT, now.get(FeatureId.INPUT)));
        });
        t.start();
        t.join();
        return out[0];
    }
}
