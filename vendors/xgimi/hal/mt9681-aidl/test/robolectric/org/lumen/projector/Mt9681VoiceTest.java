// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.Manifest;
import android.app.Application;
import android.content.ComponentName;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Bundle;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.speech.RecognitionService;
import android.speech.SpeechRecognizer;
import android.view.KeyEvent;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.projector.home.HomeSearch;
import org.lumen.projector.voice.AssistantHost;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.lumen.voice.Assistant;
import org.lumen.x50.projector.KeyReceiver;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSpeechRecognizer;

/** The mic key of the MT9681 family: Lumen Home's search as before, the assistant where a recogniser is, nothing over the eye cover. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w1920dp-h1080dp-mdpi", shadows = {NamedResources.class, NoVirtualDevices.class})
public final class Mt9681VoiceTest {
    private static final String FILMS = "org.example.films";

    private Application app;
    private long pressed;

    @Before
    public void aProjector() {
        Screen.ofX50();
        app = RuntimeEnvironment.getApplication();
        setup(1);
        front(FILMS);
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO);
        Assistant.install(app, new AssistantHost(false));
    }

    @After
    public void theCapsuleGoes() { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(20)); }

    private void setup(int done) {
        Settings.Secure.putInt(app.getContentResolver(), "user_setup_complete", done);
        Settings.Secure.putInt(app.getContentResolver(), "tv_user_setup_complete", done);
    }

    private void front(String... packages) { Screen.show(app, packages); }

    private void recogniser() {
        ComponentName service = new ComponentName("com.google.android.tts", "com.google.android.tts.Recognition");
        shadowOf(app.getPackageManager()).addServiceIfNotPresent(service);
        shadowOf(app.getPackageManager()).addIntentFilterForService(service, new IntentFilter(RecognitionService.SERVICE_INTERFACE));
    }

    private void key(int action) {
        long now = SystemClock.uptimeMillis();
        if (action == KeyEvent.ACTION_DOWN) pressed = now;
        new KeyReceiver().onReceive(app, new Intent(Intent.ACTION_GLOBAL_BUTTON)
                .putExtra(Intent.EXTRA_KEY_EVENT, new KeyEvent(pressed, now, action, KeyEvent.KEYCODE_SEARCH, 0)));
        shadowOf(Looper.getMainLooper()).idle();
    }

    private void say(String words, Runnable meanwhile) {
        key(KeyEvent.ACTION_DOWN);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));
        meanwhile.run();
        key(KeyEvent.ACTION_UP);
        Bundle b = new Bundle();
        b.putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, new ArrayList<>(Arrays.asList(words)));
        shadowOf(ShadowSpeechRecognizer.getLatestSpeechRecognizer()).triggerOnResults(b);
    }

    private Intent started() { return shadowOf(app).getNextStartedActivity(); }

    @Test
    public void withoutARecogniserLumenHomeListensAsBefore() {
        key(KeyEvent.ACTION_DOWN);
        Intent i = started();
        assertThat(i.getAction()).isEqualTo(HomeSearch.ACTION_VOICE);
        assertThat(i.getPackage()).isEqualTo("org.lumen.home");
        assertThat(i.getBooleanExtra(HomeSearch.EXTRA_HELD, false)).isTrue();
        key(KeyEvent.ACTION_UP);
        List<Intent> sent = shadowOf(app).getBroadcastIntents();
        assertThat(sent.get(sent.size() - 1).getAction()).isEqualTo(HomeSearch.ACTION_MIC_UP);
    }

    @Test
    public void withOneTheAssistantHears() {
        recogniser();
        say("какая погода завтра", () -> assertThat(started()).isNull());
        assertThat(started().getStringExtra(android.app.SearchManager.QUERY)).isEqualTo("какая погода завтра");
    }

    @Test
    public void nothingListensOverTheEyeCover() {
        for (int recognisers = 0; recognisers < 2; recognisers++) {
            front(Screen.GUARD, FILMS);
            key(KeyEvent.ACTION_DOWN);
            key(KeyEvent.ACTION_UP);
            front();                                 // Android does not say what is in front
            key(KeyEvent.ACTION_DOWN);
            key(KeyEvent.ACTION_UP);
            assertThat(started()).isNull();
            assertThat(ShadowSpeechRecognizer.getLatestSpeechRecognizer()).isNull();
            recogniser();
        }
    }

    /** An app that opens would lie over the cover, and light would come out until the guard puts it back. */
    @Test
    public void theCoverThatComesWhileOneSpeaksKeepsTheAppsClosed() {
        recogniser();
        say("какая погода завтра", () -> front(Screen.GUARD, FILMS));
        assertThat(started()).isNull();
    }

    @Test
    public void theFirstSetupKeepsTheKeyDead() {
        setup(0);
        key(KeyEvent.ACTION_DOWN);
        key(KeyEvent.ACTION_UP);
        assertThat(started()).isNull();
    }
}
