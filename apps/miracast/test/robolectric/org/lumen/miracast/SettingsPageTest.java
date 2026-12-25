// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.miracast;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.ComponentName;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.wifi.WifiManager;
import android.os.Looper;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;

import androidx.test.platform.app.InstrumentationRegistry;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.miracast.core.WfdQuality;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.lumen.ui.page.PaneRow;
import org.lumen.ui.page.PillButton;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowDialog;

/** The page of screen mirroring: it is there without Lumen AirPlay, and everything on it reaches the receiver. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 34, qualifiers = "w1920dp-h1080dp-mdpi", shadows = {NamedResources.class, NoVirtualDevices.class})
public final class SettingsPageTest {
    private final Application app = RuntimeEnvironment.getApplication();
    private final WifiManager wifi = app.getSystemService(WifiManager.class);

    @Before
    public void theImageHasNoAirPlay() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false);
        NamedResources.use(R.class);
        NamedResources.texts(Map.of("page_how", "How: pick %1$s"));
        shadowOf(app).checkActivities(true);
        Settings.Global.putString(app.getContentResolver(), Settings.Global.DEVICE_NAME, "Living room");
        wifi.setWifiEnabled(true);
    }

    private static void idle() { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500)); }

    private ActivityController<SettingsActivity> open(String edit) {
        Intent i = new Intent("org.lumen.miracast.SETTINGS").setClass(app, SettingsActivity.class);
        if (edit != null) i.putExtra("edit", edit);
        ActivityController<SettingsActivity> c = Robolectric.buildActivity(SettingsActivity.class, i).setup();
        idle();
        return c;
    }

    private static <T extends View> List<T> all(View v, Class<T> type) {
        List<T> out = new ArrayList<>();
        if (type.isInstance(v) && v.isShown()) out.add(type.cast(v));
        for (int i = 0; v instanceof ViewGroup && i < ((ViewGroup) v).getChildCount(); i++) out.addAll(all(((ViewGroup) v).getChildAt(i), type));
        return out;
    }

    private static List<String> words(View v) {
        List<String> out = new ArrayList<>();
        for (TextView t : all(v, TextView.class)) out.add(t.getText().toString());
        return out;
    }

    private static View window(SettingsActivity a) { return a.getWindow().getDecorView(); }

    private static PaneRow row(SettingsActivity a, String title) {
        for (PaneRow r : all(window(a), PaneRow.class)) if (title.contentEquals(r.title())) return r;
        throw new AssertionError("no row " + title + " on " + words(window(a)));
    }

    @Test
    public void withoutLumenAirPlayThePageIsHere() {
        SettingsActivity a = open(null).get();
        assertThat(a.isFinishing()).isFalse();
        List<String> titles = new ArrayList<>();
        for (PaneRow r : all(window(a), PaneRow.class)) titles.add(r.title().toString());
        assertThat(titles).containsExactly("page_on", "page_ask", "page_name", "page_quality").inOrder();
        assertThat(words(window(a))).containsAtLeast("app_name", "Living room", "quality_1080_60");
        assertThat(row(a, "page_on").isFocused()).isTrue();
    }

    /** An app from the Store: where it is installed, its casting screen has the same rows beside its own. */
    @Test
    public void withLumenAirPlayItsCastingScreenOpens() throws Exception {
        ComponentName cast = new ComponentName("org.lumen.airplay", "org.lumen.airplay.CastActivity");
        shadowOf(app.getPackageManager()).addActivityIfNotPresent(cast);
        IntentFilter f = new IntentFilter("org.lumen.cast.SCREEN");
        f.addCategory(Intent.CATEGORY_DEFAULT);
        shadowOf(app.getPackageManager()).addIntentFilterForActivity(cast, f);
        SettingsActivity a = Robolectric.buildActivity(SettingsActivity.class, new Intent().putExtra("edit", "name")).create().get();
        assertThat(a.isFinishing()).isTrue();
        Intent there = shadowOf(app).getNextStartedActivity();
        assertThat(there.getAction()).isEqualTo("org.lumen.cast.SCREEN");
        assertThat(there.getStringExtra("edit")).isEqualTo("name");
    }

    @Test
    public void theSwitchStopsAndStartsTheReceiver() {
        SettingsActivity a = open(null).get();
        row(a, "page_on").performClick();
        assertThat(Prefs.enabled(app)).isFalse();
        assertThat(row(a, "page_on").isOn()).isFalse();
        assertThat(words(window(a))).contains("status_off");
        assertThat(shadowOf(app).getNextStoppedService().getComponent().getClassName()).isEqualTo(MiracastService.class.getName());
        row(a, "page_on").performClick();
        assertThat(Prefs.enabled(app)).isTrue();
        assertThat(shadowOf(app).getNextStartedService().getComponent().getClassName()).isEqualTo(MiracastService.class.getName());
    }

    @Test
    public void theQuestionBeforeAConnectionCanBeTurnedOff() {
        SettingsActivity a = open(null).get();
        assertThat(row(a, "page_ask").isOn()).isTrue();
        row(a, "page_ask").performClick();
        assertThat(Prefs.ask(app)).isFalse();
        assertThat(row(a, "page_ask").isOn()).isFalse();
    }

    @Test
    public void theQualityGoesBothWays() {
        SettingsActivity a = open(null).get();
        PaneRow q = row(a, "page_quality");
        q.requestFocus();
        q.performClick();
        assertThat(Prefs.quality(app)).isEqualTo(WfdQuality.P1080_30);
        assertThat(words(q)).contains("quality_1080_30");
        for (int action : new int[] {KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP}) q.dispatchKeyEvent(new KeyEvent(action, KeyEvent.KEYCODE_DPAD_LEFT));
        assertThat(Prefs.quality(app)).isEqualTo(WfdQuality.P1080_60);
    }

    /** Home and the quick menu open the name field at once. The name is the one that AirPlay lists too. */
    @Test
    public void aNewNameIsTheNameOfTheProjector() {
        Prefs.get(app).edit().putString(Prefs.NAME, "Old own name").commit();
        SettingsActivity a = open("name").get();
        View card = ShadowDialog.getLatestDialog().getWindow().getDecorView();
        EditText field = all(card, EditText.class).get(0);
        assertThat(field.getText().toString()).isEqualTo("Old own name");
        field.setText("  Bedroom ");
        for (PillButton b : all(card, PillButton.class)) if (b.getText().toString().equals(app.getString(android.R.string.ok))) b.performClick();
        idle();
        assertThat(Settings.Global.getString(app.getContentResolver(), Settings.Global.DEVICE_NAME)).isEqualTo("Bedroom");
        assertThat(Prefs.get(app).contains(Prefs.NAME)).isFalse();
        assertThat(words(row(a, "page_name"))).contains("Bedroom");
        assertThat(ShadowDialog.getLatestDialog().isShowing()).isFalse();
    }

    @Test
    public void onACableThePageTurnsWifiOnOnceForEveryOpening() {
        wifi.setWifiEnabled(false);
        ActivityController<SettingsActivity> c = open(null);
        assertThat(wifi.isWifiEnabled()).isTrue();
        wifi.setWifiEnabled(false);
        c.get().onMiracastState();
        assertThat(wifi.isWifiEnabled()).isFalse();
        c.pause().stop().start().resume();
        assertThat(wifi.isWifiEnabled()).isTrue();
    }

    @Test
    public void aReceiverThatIsOffLeavesWifiAlone() {
        Prefs.get(app).edit().putBoolean(Prefs.ENABLED, false).commit();
        wifi.setWifiEnabled(false);
        open(null);
        assertThat(wifi.isWifiEnabled()).isFalse();
    }
}
