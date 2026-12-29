// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home;

import static com.google.common.truth.Truth.assertThat;

import android.content.Context;
import android.os.Bundle;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.home.weather.Weather;
import org.lumen.home.weather.WeatherDoor;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/** The weather for the voice assistant: the reading of Home's corner in words, and nothing when Home shows none. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = App.class, qualifiers = "w1920dp-h1080dp-mdpi", shadows = {NamedResources.class, NoVirtualDevices.class})
public final class WeatherDoorTest {
    private final App app = (App) RuntimeEnvironment.getApplication();
    private final AskedHosts net = new AskedHosts();
    private WeatherDoor door;

    @Before
    public void setUp() {
        NamedResources.use(R.class);
        app.prefs().putStr(Prefs.K_CITY, "{\"name\":\"Kazan\",\"lat\":55.79,\"lon\":49.12,\"cc\":\"RU\"}");
        door = Robolectric.setupContentProvider(WeatherDoor.class, "org.lumen.home.weather");
    }

    @After
    public void close() { net.close(); }

    private void read(long age) {
        app.getSharedPreferences(Weather.FILE, Context.MODE_PRIVATE).edit().putString("fc", "{\"current\":{\"temperature_2m\":-3.4,\"weather_code\":71,\"is_day\":1}}")
                .putLong("fc_time", System.currentTimeMillis() - age).putString("fc_units", "c").putString("place_key", "Kazan|55.79|49.12").commit();
    }

    @Test
    public void theReadingIsToldInWords() {
        read(60_000);
        Bundle b = door.call("now", "ru-RU", null);
        assertThat(b.getString("line")).isEqualTo("-3°, wx_snow");
        assertThat(net.asked()).isEmpty();                            // a fresh one is not fetched again
        assertThat(door.call("else", "ru-RU", null)).isNull();
    }

    @Test
    public void withoutAReadingNothingIsSaid() {
        assertThat(door.call("now", "ru-RU", null)).isNull();         // the server does not answer here
        read(5 * 3_600_000L);
        assertThat(door.call("now", null, null)).isNull();
    }
}
