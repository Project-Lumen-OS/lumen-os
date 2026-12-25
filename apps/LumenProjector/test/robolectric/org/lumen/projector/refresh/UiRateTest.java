// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.refresh;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.robolectric.Shadows.shadowOf;

import android.app.ActivityManager;
import android.app.Application;
import android.content.ComponentName;
import android.hardware.display.DisplayManagerGlobal;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Display;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import java.util.stream.Stream;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.core.android.UiRefreshDriver;
import org.lumen.privacy.StatisticsConsent;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDisplayManager;
import org.robolectric.shadows.ShadowSystemProperties;
import org.robolectric.util.ReflectionHelpers;

/** The launcher at 120 Hz on the projectors whose stock menus run at 120 Hz: what Android is asked for while a screen or a film is in front. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public final class UiRateTest {
    private static final Path DEVICES = Path.of(System.getProperty("lumen.gsi"), "devices");
    private static final String LOWEST = "min_refresh_rate", TIMING = "vendor.xgimi.display.real_timing_refresh_rate";
    private static final String[] HOME = {"org.lumen.home", "org.lumen.home.HomeActivity"}, FILM = {"org.example.player", "org.example.player.PlayerActivity"}, MENU = {"org.lumen.projector", "org.lumen.projector.Menu"};

    private final Application app = RuntimeEnvironment.getApplication();
    private int changes;

    @After public void ends() {
        new Handler(Looper.getMainLooper()).removeCallbacksAndMessages(null);
        ReflectionHelpers.setStaticField(UiRefreshDriver.class, "sApp", null);
        ReflectionHelpers.<List<?>>getField(DisplayManagerGlobal.getInstance(), "mDisplayListeners").clear();
    }

    private void inFront(String[]... tops) {
        List<ActivityManager.RunningTaskInfo> tasks = new ArrayList<>();
        for (String[] top : tops) {
            ActivityManager.RunningTaskInfo t = new ActivityManager.RunningTaskInfo();
            t.topActivity = new ComponentName(top[0], top[1]);
            tasks.add(t);
        }
        shadowOf(app.getSystemService(ActivityManager.class)).setTasks(tasks);
    }

    /** The display says that something about it has changed. */
    private float asked() {
        ShadowDisplayManager.setSupportedModes(Display.DEFAULT_DISPLAY, modes());
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));
        return Settings.System.getFloat(app.getContentResolver(), LOWEST, 0f);
    }

    private Display.Mode[] modes() {
        Display d = RuntimeEnvironment.getApplication().getSystemService(android.hardware.display.DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY);
        int w = d.getMode().getPhysicalWidth(), h = d.getMode().getPhysicalHeight();
        return new Display.Mode[] {new Display.Mode(0, w, h, 60f), new Display.Mode(1, w, h, 120f), new Display.Mode(2, w, h, 24f + changes++)};
    }

    /** A projector with the properties that its image has. */
    private void starts(String properties) {
        ends();
        for (String line : properties.split("\n")) {
            int at = line.indexOf('=');
            if (at > 0 && !line.startsWith("#")) ShadowSystemProperties.override(line.substring(0, at), line.substring(at + 1));
        }
        ShadowSystemProperties.override(TIMING, "120");
        ShadowSystemProperties.override(StatisticsConsent.APPS_PROP, "1");
        ShadowDisplayManager.setSupportedModes(Display.DEFAULT_DISPLAY, modes());
        UiRateFamily.install(app, MENU[0]);
    }

    @Test public void theImagesOfTheFlagshipsHaveWhatTheStockHas() throws IOException {
        TreeSet<String> fast = new TreeSet<>();
        try (Stream<Path> files = Files.walk(DEVICES, 3)) {
            for (Path f : (Iterable<Path>) files.filter(p -> p.getFileName().toString().matches(".*model_prop.*\\.txt")).sorted()::iterator) {
                ShadowSystemProperties.reset();
                starts(text(f));
                inFront(HOME);
                if (asked() == 120f) fast.add(DEVICES.relativize(f).getName(0).toString());
                inFront(FILM);
                assertWithMessage(f + " under a film").that(asked()).isEqualTo(0f);
            }
        }
        assertThat(fast).containsExactly("g0155", "g0169", "g0171");
    }

    @Test public void aFilmGetsBackWhatAndroidHad() throws IOException {
        Settings.System.putFloat(app.getContentResolver(), LOWEST, 50f);
        starts(text(DEVICES.resolve("g0171/image/g0171_model_prop.txt")));
        inFront(HOME);
        assertThat(asked()).isEqualTo(120f);
        inFront(MENU, HOME);
        assertThat(asked()).isEqualTo(120f);
        inFront(MENU, FILM);
        assertThat(asked()).isEqualTo(50f);
        inFront(HOME);
        asked();
        ends();
        ShadowSystemProperties.override("vendor.xgimi.display.hfr.enable", "0");
        UiRateFamily.install(app, MENU[0]);
        assertWithMessage("a process that died with the raise").that(asked()).isEqualTo(50f);
    }

    /** There this Core came through the Store. If it goes back, nobody would give the raise back. */
    @Test public void anOlderImageStaysAsItIs() {
        starts(text(DEVICES.resolve("g0171/image/g0171_model_prop.txt")));
        inFront(HOME);
        assertThat(asked()).isEqualTo(120f);
        ends();
        ShadowSystemProperties.override(StatisticsConsent.APPS_PROP, "");
        UiRateFamily.install(app, MENU[0]);
        assertThat(asked()).isEqualTo(0f);
    }

    private static String text(Path f) {
        try {
            return Files.readString(f);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
