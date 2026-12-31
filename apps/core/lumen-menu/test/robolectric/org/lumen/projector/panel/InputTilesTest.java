// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertThat;
import static org.lumen.projector.panel.MenuOnScreen.OK;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.provider.Settings;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.hdmiports.HdmiPorts;
import org.lumen.menu.FeatureId;
import org.lumen.projector.R;
import org.lumen.testkit.FakePorts;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLog;
import org.robolectric.util.ReflectionHelpers;

/** The HDMI inputs as tiles of the quick menu, over the HDMI app that the list of the inputs asks too. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w1920dp-h1080dp-mdpi", shadows = {NamedResources.class, NoVirtualDevices.class})
public final class InputTilesTest {
    private final TestProjector device = new TestProjector(FeatureId.INPUT);
    private Application app;
    private MenuOnScreen screen;

    @Before
    public void setUp() throws Exception {
        NamedResources.use(R.class);
        app = RuntimeEnvironment.getApplication();
        TestProjector.profile(app, "\"input\": {}");
        FakePorts.install(app);
        ReflectionHelpers.setStaticField(InputTiles.class, "known", List.of());
        device.extra = b -> b.put(FeatureId.INPUT, "hdmi2").label(FeatureId.INPUT, "hdmi2", "PlayStation 5");
    }

    private void start(String... items) throws Exception {
        StringBuilder card = new StringBuilder("{\"v\": 1, \"density\": \"tiles\", \"items\": [{\"id\": \"general\", \"as\": \"round\"}");
        for (String i : items) card.append(", {\"id\": \"").append(i).append("\", \"as\": \"wide\"}");
        Settings.Secure.putString(app.getContentResolver(), "lumen_quick_menu", card + "], \"seen\": []}");
        screen = new MenuOnScreen(app, AppStore.of(app, device, new OneThread())).show(null);
        read();
    }

    private static void read() throws Exception {
        ReflectionHelpers.<ExecutorService>getStaticField(InputTiles.class, "BG").submit(() -> { }).get();
        MenuOnScreen.idle(500);
    }

    @After
    public void close() { screen.close(); }

    private int followers() { return shadowOf(app.getContentResolver()).getContentObservers(HdmiPorts.PORTS_URI).size(); }

    private boolean asked(String input) { return ShadowLog.getLogsForTag("LumenSource").stream().anyMatch(l -> l.msg.contains(input)); }

    private void press(String tile) {
        assertThat(screen.tile(tile).requestFocus()).isTrue();
        screen.press(OK);
        MenuOnScreen.idle(2_000);
    }

    @Test
    public void eachInputSaysItsNameAndWhatIsThere() throws Exception {
        start("input:1", "input:2", "input:3");
        for (String[] said : FakePorts.SAID) {
            CardTile t = screen.tile("input:" + said[0]);
            assertThat(t.title().toString()).isEqualTo(said[1]);
            assertThat(t.value().toString()).isEqualTo(said[2].isEmpty() ? said[3] : said[2]);
            assertThat(t.active()).isEqualTo(!said[4].isEmpty());
        }
    }

    @Test
    public void okOpensTheInputAndTheOneOnScreenStays() throws Exception {
        start("input:2", "input:3");
        press("input:2");
        assertThat(screen.menu.isShowing()).isFalse();
        assertThat(asked("HDMI 2")).isFalse();
        screen.show(null);
        press("input:3");
        assertThat(screen.menu.isShowing()).isFalse();
        assertThat(asked("HDMI 3")).isTrue();
    }

    @Test
    public void beforeTheFirstSetupIsOverNothingOpens() throws Exception {
        start("input:3");
        Settings.Secure.putInt(app.getContentResolver(), "tv_user_setup_complete", 0);
        press("input:3");
        assertThat(screen.menu.isShowing()).isTrue();
        assertThat(asked("HDMI 3")).isFalse();
    }

    /** The HDMI app is followed for a tile that is seen, and for nothing else. */
    @Test
    public void onlyACardWithSuchATileFollowsThePorts() throws Exception {
        start("input");
        assertThat(followers()).isEqualTo(0);
        screen.close();
        start("input:1");
        assertThat(followers()).isEqualTo(1);
        screen.menu.dismiss();
        MenuOnScreen.idle(2_000);
        assertThat(followers()).isEqualTo(0);
    }

    /** A projector with little memory lets the menu go after every use. */
    @Test
    public void theNextMenuHasTheTilesAtOnce() throws Exception {
        start("input:1");
        screen.close();
        screen = new MenuOnScreen(app, AppStore.of(app, device, new OneThread()));
        screen.menu.show(null);
        assertThat(screen.tile("input:1")).isNotNull();
    }

    /** A new language makes a new menu while the old one still waits for its answer: each has the tiles by its own. */
    @Test
    public void anAnswerToTheMenuOfBeforeIsNoneToThisOne() throws Exception {
        start("input:1");
        screen.close();
        ReflectionHelpers.setStaticField(InputTiles.class, "known", List.of());
        CountDownLatch bothAsked = new CountDownLatch(1);
        ReflectionHelpers.<ExecutorService>getStaticField(InputTiles.class, "BG").submit(() -> bothAsked.await(1, TimeUnit.MINUTES));
        MenuOnScreen before = new MenuOnScreen(app, AppStore.of(app, device, new OneThread()));
        screen = new MenuOnScreen(app, AppStore.of(app, device, new OneThread()));
        bothAsked.countDown();
        read();
        before.close();
        screen.menu.show(null);
        assertThat(screen.tile("input:1")).isNotNull();
    }
}
