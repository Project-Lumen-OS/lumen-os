// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.lumen.x50.projector.Screen.GUARD;
import static org.lumen.x50.projector.Screen.HOME;
import static org.lumen.x50.projector.Screen.INSTALLER;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.app.SearchManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.IntentFilter;
import android.provider.Settings;
import android.view.KeyEvent;

import java.util.ArrayList;
import java.util.List;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.projector.home.HomeSearch;
import org.lumen.remote.keys.KeyBinds;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.lumen.voice.Assistant;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

/** The keys of the remotes on the MT9681 family, over an app, over the eye protection and while nobody can say what is in front. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = {NamedResources.class, NoVirtualDevices.class})
public final class KeyReceiverTest {
    private static final int GEAR = KeyEvent.KEYCODE_SETTINGS, GEAR_HOLD = KeyEvent.KEYCODE_TV_MEDIA_CONTEXT_MENU,
            VOICE = KeyEvent.KEYCODE_SEARCH, APPS = KeyEvent.KEYCODE_TV_SATELLITE, DREAM = KeyEvent.KEYCODE_TV_SATELLITE_SERVICE,
            LOW_BATTERY = KeyEvent.KEYCODE_TV_DATA_SERVICE;
    /** Every other key of the remotes that opens a page or starts something. */
    private static final int[] OTHERS = {KeyEvent.KEYCODE_TV_INPUT, VOICE, APPS, DREAM, KeyEvent.KEYCODE_FOCUS, KeyEvent.KEYCODE_TV_CONTENTS_MENU,
            KeyEvent.KEYCODE_MEDIA_STEP_BACKWARD, KeyEvent.KEYCODE_MEDIA_STEP_FORWARD, KeyEvent.KEYCODE_TV_NETWORK, KeyEvent.KEYCODE_TV_ZOOM_MODE,
            KeyEvent.KEYCODE_TV_TIMER_PROGRAMMING, KeyEvent.KEYCODE_TV_NUMBER_ENTRY, KeyEvent.KEYCODE_TV_TERRESTRIAL_ANALOG, KeyEvent.KEYCODE_TV_AUDIO_DESCRIPTION};

    private final Application app = RuntimeEnvironment.getApplication();
    private final String own = app.getPackageName();
    private boolean asleep;

    @Before public void aProjector() {
        Screen.ofX50();
        ReflectionHelpers.setStaticField(KeyReceiver.class, "sLastLongAt", -KeyReceiver.LONG_ONCE_MS);
        for (String done : new String[] {"user_setup_complete", "tv_user_setup_complete"}) Settings.Secure.putInt(app.getContentResolver(), done, 1);
        Assistant.install(app, new X50VoiceHost());
    }

    private void screen(String... packages) { Screen.show(app, packages); }

    private List<String> started() { return Screen.started(app); }

    private void event(int action, int code, long heldMs) {
        new KeyReceiver().onReceive(app, new Intent(Intent.ACTION_GLOBAL_BUTTON).putExtra("EXTRA_BEGAN_FROM_NON_INTERACTIVE", asleep)
                .putExtra(Intent.EXTRA_KEY_EVENT, new KeyEvent(1_000, 1_000 + heldMs, action, code, 0)));
    }

    private void press(int code) {
        event(KeyEvent.ACTION_DOWN, code, 0);
        event(KeyEvent.ACTION_UP, code, 100);
    }

    @Test public void overTheCoverTheGearOpensTheEyeCard() {
        screen(GUARD, HOME);
        press(GEAR);
        assertThat(started()).containsExactly("EyeCardActivity");
        press(GEAR_HOLD);
        assertThat(started()).containsExactly("EyeCardActivity");
    }

    /** A remote that reports a held gear as a long press and once more as its own hold: the card must not close again. */
    @Test public void oneHoldOfTheGearIsOnePress() {
        screen(GUARD, HOME);
        event(KeyEvent.ACTION_UP, GEAR, 900);
        event(KeyEvent.ACTION_UP, GEAR_HOLD, 0);
        assertThat(started()).containsExactly("EyeCardActivity");
    }

    @Test public void noOtherKeyOpensAnythingOverTheCover() {
        for (String[] s : new String[][] {{GUARD, HOME}, {own, GUARD, HOME}, {GUARD, INSTALLER}}) {
            screen(s);
            for (int code : OTHERS) {
                press(code);
                assertWithMessage(KeyEvent.keyCodeToString(code) + " over " + s[0]).that(started()).isEmpty();
            }
        }
        assertThat(shadowOf(app).getBroadcastIntents()).isEmpty();
    }

    @Test public void noKeyOpensAnythingOverAnUnknownApp() {
        screen((String) null);
        press(GEAR);
        press(GEAR_HOLD);
        for (int code : OTHERS) press(code);
        assertThat(started()).isEmpty();
    }

    @Test public void overAnyOtherAppTheKeysWork() {
        screen(HOME);
        press(VOICE);
        press(APPS);
        press(DREAM);
        assertThat(started()).containsExactly(HomeSearch.ACTION_VOICE, Intent.ACTION_ALL_APPS, "Somnambulator");
    }

    /** The cover came up while somebody spoke: Lumen Home must hear that the key is up. */
    @Test public void aKeyThatWasDownBeforeTheCoverStillEnds() {
        screen(HOME);
        event(KeyEvent.ACTION_DOWN, VOICE, 0);
        screen(GUARD, HOME);
        event(KeyEvent.ACTION_UP, VOICE, 400);
        List<String> sent = new ArrayList<>();
        for (Intent i : shadowOf(app).getBroadcastIntents()) sent.add(i.getAction());
        assertThat(sent).containsExactly(HomeSearch.ACTION_MIC_UP);
    }

    // ------------------------------------------------------------------ before any key does its own thing
    /** Remote buttons: the app of the user comes in place of what the key does by itself, but never over the cover. */
    @Test public void aKeyThatTheUserGaveAnAppOpensThatApp() throws Exception {
        ComponentName film = new ComponentName("org.example.film", "org.example.film.Film");
        IntentFilter launcher = new IntentFilter(Intent.ACTION_MAIN);
        launcher.addCategory(Intent.CATEGORY_LAUNCHER);
        launcher.addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER);
        shadowOf(app.getPackageManager()).addActivityIfNotPresent(film);
        shadowOf(app.getPackageManager()).addIntentFilterForActivity(film, launcher);
        assertThat(KeyBinds.of(app).set(APPS, "org.example.film")).isTrue();
        screen(HOME);
        press(APPS);
        assertThat(started()).containsExactly("Film");
        screen(GUARD, HOME);
        press(APPS);
        assertThat(started()).isEmpty();
    }

    @Test public void aPressThatWokeTheProjectorOpensNothing() {
        asleep = true;
        screen(HOME);
        for (int code : new int[] {GEAR, APPS, DREAM}) press(code);
        assertThat(started()).isEmpty();
    }

    /** The first words would be lost while the projector wakes, so nobody listens to them. */
    @Test public void theMicKeyThatWokeTheProjectorOpensTheSearchWithoutTheVoice() {
        asleep = true;
        screen(HOME);
        press(VOICE);
        assertThat(started()).containsExactly(SearchManager.INTENT_ACTION_GLOBAL_SEARCH);
        assertThat(shadowOf(app).getBroadcastIntents()).isEmpty();
        screen(GUARD, HOME);
        press(VOICE);
        assertThat(started()).isEmpty();
    }

    /** A remote with weak batteries sends it after almost every key: it is no key, and nobody can give it an app. */
    @Test public void theReportOfWeakBatteriesIsNoKey() {
        screen(HOME);
        press(LOW_BATTERY);
        assertThat(started()).isEmpty();
        assertThat(KeyBinds.of(app).set(LOW_BATTERY, "org.example.film")).isFalse();
    }
}
