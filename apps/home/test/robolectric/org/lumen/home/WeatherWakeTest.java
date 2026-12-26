// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.content.Intent;
import android.os.Looper;
import android.os.SystemClock;

import java.time.Duration;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.TimeUnit;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.home.weather.Weather;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

/** A projector that sleeps with Lumen Home on screen and wakes the next day: nothing starts Home again, and the weather in the corner is that of today. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = App.class, qualifiers = "w1920dp-h1080dp-mdpi", shadows = {NamedResources.class, NoVirtualDevices.class})
public final class WeatherWakeTest {
    private static final String WEATHER = "api.open-meteo.com";
    private final App app = (App) RuntimeEnvironment.getApplication();
    private final AskedHosts net = new AskedHosts();
    private ActivityController<HomeActivity> home;

    @Before
    public void homeIsOnScreen() {
        NamedResources.use(R.class);
        app.prefs().putStr(Prefs.K_CITY, "{\"name\":\"Kazan\",\"lat\":55.79,\"lon\":49.12,\"cc\":\"RU\"}");
        home = Robolectric.buildActivity(HomeActivity.class).setup();
        asked();
    }

    @After
    public void close() {
        home.pause().stop().destroy();
        net.close();
    }

    /** The hosts that were asked, when the threads of Home are through. */
    private Set<String> asked() {
        Set<String> out = new TreeSet<>();
        for (int i = 0; i < 30; i++) {
            shadowOf(Looper.getMainLooper()).idle();
            sleep();
            out.addAll(net.asked());
        }
        return out;
    }

    private boolean asksForTheWeather() {
        for (long end = System.nanoTime() + TimeUnit.MINUTES.toNanos(1); System.nanoTime() < end; sleep()) {
            shadowOf(Looper.getMainLooper()).idle();
            if (net.asked().contains(WEATHER)) return true;
        }
        return false;
    }

    private static void sleep() {
        try {
            Thread.sleep(20);
        } catch (InterruptedException e) {
            throw new AssertionError(e);
        }
    }

    private void read(long ago) {
        app.getSharedPreferences(Weather.FILE, Context.MODE_PRIVATE).edit().putString("fc", "{\"current\":{\"temperature_2m\":4,\"weather_code\":3}}")
                .putString("fc_units", "c").putLong("fc_time", System.currentTimeMillis() - ago).putString("place_key", "Kazan|55.79|49.12").commit();
    }

    @Test
    public void aWakeAsksForTheWeatherOfNow() {
        read(0);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(1));
        assertThat(asked()).doesNotContain(WEATHER);             // it is new
        read(10 * 3_600_000L);
        app.sendBroadcast(new Intent(Intent.ACTION_SCREEN_ON));
        assertThat(asksForTheWeather()).isTrue();
    }

    /** A server that let Home wait is left alone for five minutes, but not over a wake. */
    @Test
    public void theLastRequestBeforeTheSleepDoesNotHoldTheWakeBack() {
        read(10 * 3_600_000L);
        ReflectionHelpers.setStaticField(Weather.class, "sFailedAt", SystemClock.elapsedRealtime());
        app.sendBroadcast(new Intent(Intent.ACTION_TIME_TICK));
        assertThat(asked()).doesNotContain(WEATHER);
        app.sendBroadcast(new Intent(Intent.ACTION_SCREEN_ON));
        assertThat(asksForTheWeather()).isTrue();
    }
}
