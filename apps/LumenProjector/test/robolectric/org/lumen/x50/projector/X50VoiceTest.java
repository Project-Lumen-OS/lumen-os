// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.Manifest;
import android.app.ActivityManager;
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
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.lumen.voice.Assistant;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSpeechRecognizer;
import org.robolectric.shadows.ShadowSystemProperties;

/** The mic key of the MT9681 family: Lumen Home's search as before, the assistant where a recogniser is, nothing over the eye cover. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w1920dp-h1080dp-mdpi", shadows = {NamedResources.class, NoVirtualDevices.class})
public final class X50VoiceTest {
    private static final String FILMS = "org.example.films";

    private Application app;
    private long pressed;

    @Before
    public void aProjector() {
        NamedResources.use(R.class);
        app = RuntimeEnvironment.getApplication();
        ShadowSystemProperties.override("ro.lumen.device", "g0111");
        ShadowSystemProperties.override("ro.boot.xgimi.modelname", "G0111");
        setup(1);
        front(FILMS);
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO);
        Assistant.install(app, new X50VoiceHost());
    }

    @After
    public void theCapsuleGoes() { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(20)); }

    private void setup(int done) {
        Settings.Secure.putInt(app.getContentResolver(), "user_setup_complete", done);
        Settings.Secure.putInt(app.getContentResolver(), "tv_user_setup_complete", done);
    }

    /** The tasks on screen, the front one first. */
    private void front(String... packages) {
        List<ActivityManager.RunningTaskInfo> tasks = new ArrayList<>();
        for (String p : packages) {
            ActivityManager.RunningTaskInfo t = new ActivityManager.RunningTaskInfo();
            t.topActivity = p.indexOf('/') > 0 ? ComponentName.unflattenFromString(p) : new ComponentName(p, p + ".Main");
            tasks.add(t);
        }
        shadowOf(app.getSystemService(ActivityManager.class)).setTasks(tasks);
    }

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
            front(X50Menu.EYE_GUARD, FILMS);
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
        say("какая погода завтра", () -> front(X50Menu.EYE_GUARD, FILMS));
        assertThat(started()).isNull();
    }

    @Test
    public void theFirstSetupKeepsTheKeyDead() {
        setup(0);
        key(KeyEvent.ACTION_DOWN);
        key(KeyEvent.ACTION_UP);
        assertThat(started()).isNull();
    }

    /** The recent apps ask while they are in front themselves: what counts is under them. */
    @Test
    public void theRecentAppsSeeTheCoverUnderThem() {
        String recents = app.getPackageName() + "/org.lumen.projector.recents.RecentsActivity";
        front(recents, X50Menu.EYE_GUARD);
        assertThat(X50Menu.eyeCovered(app)).isTrue();
        front(recents, FILMS);
        assertThat(X50Menu.eyeCovered(app)).isFalse();
        front(recents);
        assertThat(X50Menu.eyeCovered(app)).isTrue();
    }
}
