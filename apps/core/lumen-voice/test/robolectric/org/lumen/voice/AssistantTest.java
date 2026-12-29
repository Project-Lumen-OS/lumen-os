// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.voice;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.robolectric.Shadows.shadowOf;

import android.Manifest;
import android.app.Application;
import android.content.ComponentName;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSession;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Bundle;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.speech.RecognitionService;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;

import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.menu.FeatureId;
import org.lumen.menu.FeatureStore;
import org.lumen.menu.GeneralChoices;
import org.lumen.menu.MenuProfile;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures;
import org.lumen.parental.ParentalClient;
import org.lumen.projector.R;
import org.lumen.projector.panel.SleepTimerPage;
import org.lumen.projector.ui.PanelHost;
import org.lumen.testkit.NamedResources;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowContentResolver;
import org.robolectric.shadows.ShadowMediaController;
import org.robolectric.shadows.ShadowPackageManager;
import org.robolectric.shadows.ShadowSpeechRecognizer;

/**
 * The mic key from its press to what the projector does, over Android's recogniser: who hears the press, that the capsule
 * comes and goes, that a command reaches the projector, and that the menu's rows keep what the assistant uses.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w1920dp-h1080dp-mdpi", shadows = NamedResources.class)
public final class AssistantTest {
    private static final ComponentName GOOGLE = new ComponentName("com.google.android.tts", "com.google.android.tts.Recognition"),
            KATNISS = new ComponentName("com.google.android.katniss", "com.google.android.katniss.Recognition");

    private Application app;
    /** What the projector was asked to do. */
    private final List<String> done = new ArrayList<>();
    /** The capsules on screen. */
    private final List<View> windows = new ArrayList<>();
    private boolean homeHasSearch = true;
    /** Rows that the menu of this projector does not have. */
    private final List<FeatureId> lacks = new ArrayList<>();
    /** The window of the eye protection is over the picture. */
    private boolean covered;

    /** The values of the projector as they were read last. */
    private MenuState values = MenuState.builder().number(FeatureId.LAMP, 5).put(FeatureId.PICTURE_MODE, "standard").put(FeatureId.EYE, "off").build();
    /** What it answers to a write; null: it does it. */
    private ProjectorFeatures.Result refusal;
    private final FeatureStore store = new FeatureStore(new ProjectorFeatures() {
        @Override public Set<FeatureId> implemented() { return Set.of(FeatureId.LAMP, FeatureId.EYE, FeatureId.PICTURE_MODE); }
        @Override public boolean ready() { return true; }
        @Override public void read(Consumer<MenuState> cb) { cb.accept(values); }
        @Override public void set(FeatureId f, String value, Consumer<Result> cb) {
            done.add(f + "=" + value);
            if (refusal == null) values = values.with(MenuState.builder().put(f, value).build());
            cb.accept(refusal != null ? refusal : Result.done(values));
        }
        @Override public void run(FeatureId f, Consumer<Result> cb) { throw new AssertionError(f); }
        @Override public boolean open(FeatureId screen, Runnable back) { return done.add("open " + screen); }
    }, MenuProfile.parse("{\"schema\": 1, \"device\": \"t\", \"model\": \"T\", \"features\": {\"lamp\": {\"min\": 1, \"max\": 10},"
            + "\"eye\": {\"options\": [\"off\", \"on\"]}, \"picture.mode\": {\"options\": [\"standard\", \"movie\"]}},"
            + "\"keys\": {\"gear_short\": \"quick_menu\", \"gear_long\": \"none\"}, \"game_menu\": {\"enabled\": false}}"), List.of(), new FeatureStore.Threads() {
        @Override public void main(Runnable r) { r.run(); }
        @Override public void later(Runnable r, long ms) { }
        @Override public void work(Runnable r) { r.run(); }
        @Override public long now() { return SystemClock.uptimeMillis(); }
        @Override public boolean setupDone() { return true; }
    }, (f, v) -> { });

    private final VoiceHost host = new VoiceHost() {
        private final PanelHost layer = (PanelHost) Proxy.newProxyInstance(PanelHost.class.getClassLoader(), new Class<?>[] {PanelHost.class}, (p, m, a) -> {
            WindowManager screen = app.getSystemService(WindowManager.class);
            if (m.getName().equals("addStatic")) {
                screen.addView((View) a[0], (WindowManager.LayoutParams) a[1]);
                return windows.add((View) a[0]);
            }
            if (m.getName().equals("removeStatic")) {
                if (windows.remove((View) a[0]) && ((View) a[0]).isAttachedToWindow()) screen.removeViewImmediate((View) a[0]);
                return null;
            }
            throw new AssertionError("the assistant asks for " + m.getName());
        });

        @Override public boolean has(Context c, FeatureId row) { return !lacks.contains(row); }

        @Override public FeatureStore values(Context c) { return store; }

        @Override public void sleep(Context c) { done.add("sleep"); }

        @Override public void autofocus(Context c) { done.add("autofocus"); }

        @Override public void keystone(Context c) { done.add("keystone"); }

        @Override public void openMenu(Context c, String section) { done.add("menu " + section); }

        @Override public boolean covered(Context c) { return covered; }

        @Override public boolean lowPower() { return false; }

        @Override public PanelHost windows(Context c) { return layer; }

        @Override public boolean search(Context c, boolean voice, String why) {
            done.add(voice ? "search, listening" : "search");
            return homeHasSearch;
        }

        @Override public void searchUp(Context c) { done.add("search, key up"); }
    };

    @Before
    public void setUp() {
        NamedResources.use(R.class);
        app = RuntimeEnvironment.getApplication();
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO);
        Assistant.door = Assistant.sky = Runnable::run;
        Assistant.install(app, host);
    }

    @After
    public void close() {
        idle(20_000);                                // whatever answer is still on screen goes: without frames it stays on its way out
        for (View w : windows) assertThat(((OrbView) ((ViewGroup) w).getChildAt(0)).hiding()).isTrue();
    }

    /** The capsule on screen has said its answer. */
    private boolean leaving() { return ((OrbView) ((ViewGroup) windows.get(0)).getChildAt(0)).hiding(); }

    private static void idle(long ms) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms)); }

    private void installed(ComponentName service) {
        shadowOf(app.getPackageManager()).addServiceIfNotPresent(service);
        shadowOf(app.getPackageManager()).addIntentFilterForService(service, new IntentFilter(RecognitionService.SERVICE_INTERFACE));
    }

    private void named(ComponentName service) {
        Settings.Secure.putString(app.getContentResolver(), "voice_recognition_service", service.flattenToShortString());
    }

    private long pressed;

    private void down(boolean beganAsleep) {
        pressed = SystemClock.uptimeMillis();
        MicKey.key(app, new KeyEvent(pressed, pressed, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SEARCH, 0), beganAsleep);
        MicKey.key(app, new KeyEvent(pressed, pressed + 400, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SEARCH, 1), beganAsleep);
        idle(0);
    }

    private void down() { down(false); }

    private void up() { MicKey.key(app, new KeyEvent(pressed, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, KeyEvent.KEYCODE_SEARCH, 0), false); }

    private static ShadowSpeechRecognizer recogniser() { return shadowOf(ShadowSpeechRecognizer.getLatestSpeechRecognizer()); }

    private static Bundle words(String... said) {
        Bundle b = new Bundle();
        b.putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, new ArrayList<>(Arrays.asList(said)));
        return b;
    }

    /** Holds the key, says {@code words} and lets go. */
    private void say(String words) {
        down();
        idle(1_000);
        recogniser().triggerOnPartialResults(words(words));
        up();
        recogniser().triggerOnResults(words(words));
    }

    // ------------------------------------------------------------------ who hears the press

    @Test
    public void withoutARecogniserTheKeyIsLumenHomesSearch() {
        down();
        up();
        up();                                        // only the release of this press counts
        assertThat(done).containsExactly("search, listening", "search, key up").inOrder();
        assertThat(windows).isEmpty();
    }

    @Test
    public void withoutLumenHomeTheReleaseGoesNowhere() {
        homeHasSearch = false;
        down();
        up();
        assertThat(done).containsExactly("search, listening");
    }

    @Test
    public void theKeyIsDeadUnderTheEyeProtection() {
        covered = true;
        down();                                      // without a recogniser too: the search would lie over the window
        up();
        installed(GOOGLE);
        down();
        up();
        assertThat(done).isEmpty();
        assertThat(windows).isEmpty();
    }

    @Test
    public void whatWasSaidIsNotDoneOnceTheEyeProtectionCame() {
        installed(GOOGLE);
        down();
        idle(1_000);
        covered = true;
        up();
        recogniser().triggerOnResults(words("автофокус"));
        assertThat(done).isEmpty();
        assertThat(windows).isEmpty();
    }

    /** A projector whose eye window is an activity takes the capsule off the screen itself; it must not come back later. */
    @Test
    public void aCapsuleThatWasTakenOffTheScreenIsLetGo() {
        installed(GOOGLE);
        say("автофокус");
        app.getSystemService(WindowManager.class).removeViewImmediate(windows.get(0));
        idle(5_000);
        assertThat(windows).isEmpty();
    }

    @Test
    public void aPressFromSleepOpensTheSearchWithoutTheVoice() {
        installed(GOOGLE);
        shadowOf(app.getSystemService(PowerManager.class)).turnScreenOn(false);
        down(true);
        up();
        assertThat(done).containsExactly("search");
        shadowOf(app.getSystemService(PowerManager.class)).turnScreenOn(true);
        down(true);                            // the screen was already on again when the key arrived
        up();
        assertThat(done).containsExactly("search", "search");
        assertThat(windows).isEmpty();
    }

    /** The recogniser that the system names was uninstalled: the next one hears, before this the key only said "went wrong". */
    @Test
    public void aRecogniserThatIsGoneIsReplacedAndTheAssistantAppIsNeverAsked() {
        named(new ComponentName("org.example.gone", "org.example.gone.Service"));
        installed(KATNISS);
        assertThat(SystemRecognizer.available(app)).isFalse();
        installed(GOOGLE);
        assertThat(SystemRecognizer.available(app)).isTrue();
        named(KATNISS);
        assertThat(SystemRecognizer.available(app)).isTrue();
        say("автофокус");
        assertThat(done).containsExactly("autofocus");
    }

    // ------------------------------------------------------------------ a turn on Android's recogniser

    @Test
    public void aCommandReachesTheProjectorAndTheCapsuleGoes() {
        installed(GOOGLE);
        down();
        assertThat(windows).hasSize(1);
        Intent asked = recogniser().getLastRecognizerIntent();
        assertThat(asked.hasExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS)).isFalse();
        assertThat(asked.getIntExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 0)).isEqualTo(15_000);
        assertThat(asked.getBooleanExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, false)).isTrue();
        idle(1_000);
        up();
        recogniser().triggerOnResults(words("выровняй картинку"));
        assertThat(done).containsExactly("keystone");
        say("настройки звука");
        say("настройки");
        assertThat(done).containsExactly("keystone", "menu sound", "menu null").inOrder();
        assertThat(windows).isEmpty();               // the menu is on screen now
    }

    /** Lumen Home with the child lock. */
    public static final class Home extends ContentProvider {
        /** Whether it answers, and whether the password screen is up then. */
        static boolean answers, asks;
        /** Null before the assistant has come to the door. */
        static Intent then;

        @Override public Bundle call(String method, String app, Bundle in) {
            assertThat(method + " " + app).isEqualTo("start " + FILMS);
            then = in.getParcelable(ParentalClient.THEN, Intent.class);
            Bundle b = new Bundle();
            b.putBoolean(ParentalClient.OK, answers);
            b.putBoolean(ParentalClient.ASKED, asks);
            return b;
        }

        @Override public boolean onCreate() { return true; }
        @Override public Cursor query(Uri u, String[] p, String s, String[] a, String o) { return null; }
        @Override public String getType(Uri u) { return null; }
        @Override public Uri insert(Uri u, ContentValues v) { return null; }
        @Override public int delete(Uri u, String s, String[] a) { return 0; }
        @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
    }

    private static final String FILMS = "org.example.films";

    private void films() {
        ShadowPackageManager pm = shadowOf(app.getPackageManager());
        ActivityInfo a = new ActivityInfo();
        a.packageName = FILMS;
        a.name = FILMS + ".Main";
        a.nonLocalizedLabel = "Films";
        a.applicationInfo = new ApplicationInfo();
        a.applicationInfo.packageName = FILMS;
        pm.addOrUpdateActivity(a);
        IntentFilter f = new IntentFilter(Intent.ACTION_MAIN);
        f.addCategory(Intent.CATEGORY_LAUNCHER);
        f.addCategory(Intent.CATEGORY_DEFAULT);
        pm.addIntentFilterForActivity(new ComponentName(FILMS, a.name), f);
    }

    private void home(boolean answers, boolean asks) {
        Home.answers = answers;
        Home.asks = asks;
        Home.then = null;
        ProviderInfo p = new ProviderInfo();
        p.packageName = app.getPackageName();
        p.name = Home.class.getName();
        p.authority = ParentalClient.AUTHORITY;
        p.applicationInfo = new ApplicationInfo();
        p.applicationInfo.packageName = p.packageName;
        shadowOf(app.getPackageManager()).addOrUpdateProvider(p);
        ShadowContentResolver.registerProviderInternal(ParentalClient.AUTHORITY, Robolectric.setupContentProvider(Home.class, ParentalClient.AUTHORITY));
    }

    /** A child that asks the projector for an app gets the password screen, as with its tile in Lumen Home. */
    @Test
    public void anAppIsOpenedThroughTheChildLock() {
        installed(GOOGLE);
        films();
        say("открой Films");
        idle(0);
        assertWithMessage("an image without the lock").that(shadowOf(app).getNextStartedActivity().getComponent().getPackageName()).isEqualTo(FILMS);
        home(true, false);
        say("открой Films");
        idle(0);
        assertThat(shadowOf(app).getNextStartedActivity().getComponent().getPackageName()).isEqualTo(FILMS);
        home(true, true);
        say("открой Films");
        idle(0);
        assertWithMessage("the password screen starts it").that(shadowOf(app).getNextStartedActivity()).isNull();
        assertThat(Home.then.getComponent().getPackageName()).isEqualTo(FILMS);
        assertThat(windows).isEmpty();
        home(false, false);
        say("открой Films");
        idle(0);
        assertWithMessage("nobody knows whether it may").that(shadowOf(app).getNextStartedActivity()).isNull();
        assertThat(windows).hasSize(1);
        home(true, false);
        say("открой Films");
        covered = true;                              // the eye protection comes while Lumen Home is asked
        idle(0);
        assertThat(shadowOf(app).getNextStartedActivity()).isNull();
    }

    @Test
    public void whatIsNoCommandIsSearchedInLumenHome() {
        installed(GOOGLE);
        say("какая погода завтра");
        Intent i = shadowOf(app).getNextStartedActivity();
        assertThat(i.getPackage()).isEqualTo("org.lumen.home");
        assertThat(i.getStringExtra(android.app.SearchManager.QUERY)).isEqualTo("какая погода завтра");
        assertThat(done).isEmpty();
    }

    /** A new press while the last answer is on its way out gets a capsule of its own, which stays. */
    @Test
    public void thePressAfterAnAnswerHasItsOwnCapsule() {
        installed(GOOGLE);
        say("автофокус");
        View first = windows.get(0);
        idle(2_000);
        down();
        assertThat(windows).hasSize(1);
        assertThat(windows.get(0)).isNotSameInstanceAs(first);
        idle(1_000);
        up();
        recogniser().triggerOnError(SpeechRecognizer.ERROR_NETWORK);
        assertThat(windows).hasSize(1);
    }

    @Test
    public void aTapSaysHowToTalkAndHearsNothing() {
        installed(GOOGLE);
        down();
        idle(100);
        up();
        recogniser().triggerOnResults(words("автофокус"));
        assertThat(done).isEmpty();
        assertThat(windows).hasSize(1);
    }

    /** The JMGO has no HDMI and no autofocus in Lumen OS: a word for them starts nothing that would only fail. */
    @Test
    public void aWordForWhatThisProjectorLacksIsNoCommand() {
        installed(GOOGLE);
        lacks.add(FeatureId.FOCUS_AF_NOW);
        lacks.add(FeatureId.KEYSTONE_AK_NOW);
        lacks.add(FeatureId.of(Commands.SEC_INPUT));
        for (String words : new String[] {"автофокус", "трапеция", "hdmi"}) {
            say(words);
            idle(20_000);
        }
        assertThat(done).containsNoneOf("autofocus", "keystone", "menu " + Commands.SEC_INPUT);
        lacks.clear();
        for (String words : new String[] {"трапеция", "hdmi"}) {
            say(words);
            idle(20_000);
        }
        assertThat(done).containsAtLeast("keystone", "menu " + Commands.SEC_INPUT);
    }

    /** Whoever holds the key and says nothing reads an example, and never one that this projector cannot do. */
    @Test
    public void noExampleNamesWhatThisProjectorLacks() {
        installed(GOOGLE);
        lacks.add(FeatureId.of(Commands.SEC_INPUT));
        StringBuilder offered = new StringBuilder();
        for (int i = 0; i < 2 * Commands.examples("ru").size(); i++) {
            down();
            idle(3_000);
            offered.append(((OrbView) ((ViewGroup) windows.get(0)).getChildAt(0)).live()).append('\n');
            up();
            idle(20_000);
        }
        assertThat(offered.toString()).contains("30");
        assertThat(offered.toString()).doesNotContain("HDMI");
    }

    /** A row of the menu changes by its rules, and the eye protection is never turned off. */
    @Test
    public void theVoiceChangesTheRowsOfTheMenu() {
        installed(GOOGLE);
        say("сделай ярче");
        say("режим кино");
        say("включи защиту глаз");
        say("выключи защиту глаз");
        say("режим спорт");                          // this projector has none
        assertThat(done).containsExactly("lamp=6", "picture.mode=movie", "eye=on").inOrder();
        assertThat(windows).hasSize(1);
        refusal = ProjectorFeatures.Result.failed(null);
        say("яркость 9");
        assertThat(done).contains("lamp=9");
        assertThat(windows).hasSize(1);              // it says that it is not possible now
    }

    /** Louder is louder at once. Everything else may go on, and waits for the key and the final text. */
    @Test
    public void onlyWhatNothingCanFollowIsDoneBeforeTheKeyGoesUp() {
        installed(GOOGLE);
        down();
        idle(500);
        recogniser().triggerOnPartialResults(words("громче"));
        idle(Commands.SETTLED_MS + 1_600);
        assertWithMessage("the answer has come and is on its way out").that(leaving()).isTrue();
        up();
        down();
        idle(500);
        recogniser().triggerOnPartialResults(words("автофокус"));
        idle(5_000);
        assertThat(leaving()).isFalse();
        assertThat(done).isEmpty();
        up();
        recogniser().triggerOnResults(words("автофокус"));
        assertThat(done).containsExactly("autofocus");
        down();
        idle(500);
        recogniser().triggerOnPartialResults(words("выключи проектор"));
        idle(5_000);
        assertThat(done).containsExactly("autofocus");
        up();
        recogniser().triggerOnResults(words("выключи проектор"));
        assertThat(done).containsExactly("autofocus", "sleep").inOrder();
        assertThat(windows).isEmpty();
    }

    @Test
    public void theSleepTimerRunsByVoice() {
        long[] left = {0};
        SleepTimerPage.install((SleepTimerPage.Timer) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] {SleepTimerPage.Timer.class}, (p, m, a) -> {
            switch (m.getName()) {
                case "start": left[0] = (int) a[0] * 60_000L; return null;
                case "stop": left[0] = 0; return null;
                case "leftMs": return left[0];
                default: throw new AssertionError(m.getName());
            }
        }));
        installed(GOOGLE);
        say("выключи через полчаса");
        assertThat(left[0]).isEqualTo(30 * 60_000L);
        say("таймер на 600 минут");
        assertWithMessage("longer than the timer can be").that(left[0]).isEqualTo(30 * 60_000L);
        say("выключи через несколько минут");
        assertThat(left[0]).isEqualTo(30 * 60_000L);
        assertThat(done).containsExactly("open settings.sleep_timer", "open settings.sleep_timer");
        say("таймер на " + SleepTimerPage.CUSTOM_MAX + " минут");
        assertThat(left[0]).isEqualTo(SleepTimerPage.CUSTOM_MAX * 60_000L);
        say("отмени таймер");
        assertThat(left[0]).isEqualTo(0);
        SleepTimerPage.install(null);
        say("таймер на 5 минут");
        assertThat(windows).hasSize(1);
    }

    /** The film that plays is named, and it jumps from where it is now. */
    @Test
    public void theFilmThatPlaysJumps() {
        installed(GOOGLE);
        say("перемотай вперёд на 10 секунд");        // it may not look at what plays: the key of a remote does it
        assertThat(Playback.jump(app, 10)).isFalse();
        shadowOf(app).grantPermissions(Manifest.permission.MEDIA_CONTENT_CONTROL);
        assertThat(Playback.title(app)).isNull();
        MediaSession film = new MediaSession(app, "film");
        MediaController c = film.getController();
        ShadowMediaController s = shadowOf(c);
        s.setPlaybackState(new PlaybackState.Builder().setActions(PlaybackState.ACTION_SEEK_TO).setState(PlaybackState.STATE_PAUSED, 25_000, 0f, 1).build());
        s.setMetadata(new MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, "Film").putString(MediaMetadata.METADATA_KEY_ARTIST, "Studio").build());
        shadowOf(app.getSystemService(MediaSessionManager.class)).addController(c);
        assertThat(Playback.title(app)).isEqualTo("Film \u00b7 Studio");
        assertThat(Playback.jump(app, -30)).isTrue();
        s.setPlaybackState(new PlaybackState.Builder().setState(PlaybackState.STATE_PLAYING, 25_000, 1f, 1).build());
        assertThat(Playback.jump(app, 10)).isFalse();  // a broadcast has nowhere to go
        film.release();
    }

    /** Lumen's own recogniser hears commands better with hints, and it steps back behind any other one. */
    /** Lumen's recogniser comes into memory with the first press: on a slow projector its answer takes longer than one of Google's may. */
    @Test
    public void lumensRecogniserGetsMoreTime() {
        installed(new ComponentName("org.lumen.speech", "org.lumen.speech.SpeechService"));
        down();
        idle(1_000);
        up();
        idle(SpeechTurn.ANSWER_MS + 5_000);
        recogniser().triggerOnResults(words("автофокус"));
        assertThat(done).containsExactly("autofocus");
        installed(GOOGLE);
        down();
        idle(1_000);
        up();
        idle(SpeechTurn.ANSWER_MS);
        recogniser().triggerOnResults(words("трапеция"));
        assertThat(done).containsExactly("autofocus");
    }

    /** Words without their end are not carried out when the final text does not come. */
    @Test
    public void aNumberWithoutItsEndIsNoCommand() {
        installed(GOOGLE);
        for (String said : new String[] {"яркость 7", "режим кино"}) {
            down();
            idle(1_000);
            recogniser().triggerOnPartialResults(words(said));
            up();
            recogniser().triggerOnResults(new Bundle());
            idle(0);
        }
        assertThat(done).containsExactly("picture.mode=movie");
    }

    /** What Lumen Home answers after the next press is not shown over the capsule that listens, and does not end its turn. */
    @Test
    public void aLateAnswerOfAnOlderPressIsDropped() {
        installed(GOOGLE);
        films();
        List<Runnable> waiting = new ArrayList<>();
        Assistant.door = Assistant.sky = waiting::add;
        for (String said : new String[] {"какая погода", "открой Films", "включи плейстейшн", "hdmi 1"}) {
            say(said);
            down();
            waiting.forEach(Runnable::run);
            waiting.clear();
            idle(ProjectorDeeds.WEATHER_MS + 5_000);
            assertWithMessage(said).that(shadowOf(app).getNextStartedActivity()).isNull();
            assertWithMessage(said).that(windows).hasSize(1);
            up();
            recogniser().triggerOnResults(words("автофокус"));
            assertWithMessage(said).that(done).containsExactly("autofocus");
            done.clear();
            idle(20_000);
        }
    }

    /** Lumen Home may ask one server after the other: the weather is searched for then, once. */
    @Test
    public void theWeatherIsNotWaitedForForEver() {
        installed(GOOGLE);
        List<Runnable> waiting = new ArrayList<>();
        Assistant.sky = waiting::add;
        say("какая погода");
        idle(ProjectorDeeds.WEATHER_MS - 1);
        assertThat(shadowOf(app).getNextStartedActivity()).isNull();
        idle(1);
        assertThat(shadowOf(app).getNextStartedActivity().getStringExtra(android.app.SearchManager.QUERY)).isEqualTo("какая погода");
        waiting.get(0).run();
        idle(0);
        assertThat(shadowOf(app).getNextStartedActivity()).isNull();
    }

    @Test
    public void onlyLumensRecogniserIsToldWhatIsLikely() {
        installed(new ComponentName("org.lumen.speech", "org.lumen.speech.SpeechService"));
        down();
        idle(3_000);                                 // an example stands on the capsule meanwhile
        assertThat(recogniser().getLastRecognizerIntent().getStringArrayListExtra(RecognizerIntent.EXTRA_BIASING_STRINGS)).contains("сделай погромче");
        up();
        recogniser().triggerOnResults(words("автофокус"));
        assertThat(done).containsExactly("autofocus");
        installed(GOOGLE);
        down();
        assertThat(recogniser().getLastRecognizerIntent().hasExtra(RecognizerIntent.EXTRA_BIASING_STRINGS)).isFalse();
        up();
    }

    /** The keyboard and other apps go by the setting of Android: Lumen's recogniser stands there only while there is no other one. */
    @Test
    public void theSystemNamesLumensRecogniserUntilAnotherOneComes() {
        ComponentName own = new ComponentName("org.lumen.speech", "org.lumen.speech.SpeechService");
        installed(own);
        assertThat(SystemRecognizer.available(app)).isTrue();
        assertWithMessage("an app that may not").that(theSetting()).isNull();
        shadowOf(app).grantPermissions(Manifest.permission.WRITE_SECURE_SETTINGS);
        assertThat(SystemRecognizer.available(app)).isTrue();
        assertThat(theSetting()).isEqualTo(own.flattenToString());
        installed(GOOGLE);
        assertThat(SystemRecognizer.available(app)).isTrue();
        assertThat(theSetting()).isEqualTo(GOOGLE.flattenToString());
        String gone = "org.example.gone/org.example.gone.Service";
        Settings.Secure.putString(app.getContentResolver(), "voice_recognition_service", gone);
        assertThat(SystemRecognizer.available(app)).isTrue();
        assertWithMessage("somebody else's").that(theSetting()).isEqualTo(gone);
    }

    private String theSetting() { return Settings.Secure.getString(app.getContentResolver(), "voice_recognition_service"); }

    /** Offline there is no model of the language: the same turn goes on online, the key is still held. */
    @Test
    public void aLanguageWithoutAnOfflineModelIsHeardOnline() {
        installed(GOOGLE);
        down();
        recogniser().triggerOnError(SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE);
        assertThat(recogniser().getLastRecognizerIntent().getBooleanExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)).isFalse();
        idle(1_000);
        up();
        recogniser().triggerOnResults(words("автофокус"));
        assertThat(done).containsExactly("autofocus");
    }

    // ------------------------------------------------------------------ the rows of the menu

    @Test
    public void theMenuKeepsWhatTheAssistantUses() throws Exception {
        VoiceSettings rows = new VoiceSettings();
        assertThat(rows.available(app)).isFalse();
        installed(GOOGLE);
        assertThat(rows.available(app)).isTrue();
        assertThat(rows.get(app, FeatureId.VOICE_LANGUAGE)).isEqualTo("system");
        String menu = new String(Files.readAllBytes(Paths.get(System.getProperty("menu"))), java.nio.charset.StandardCharsets.UTF_8);
        Matcher m = Pattern.compile("\"voice\\.language\": \\{\"options\": \\[([^]]+)]").matcher(menu);
        assertThat(m.find()).isTrue();
        String[] offered = m.group(1).replaceAll("[\" ]", "").split(",");
        for (String token : offered) {
            assertWithMessage(token).that(rows.set(app, FeatureId.VOICE_LANGUAGE, token)).isTrue();
            assertWithMessage(token).that(Assistant.prefs(app).getString("lang", null)).isEqualTo(GeneralChoices.voiceTag(token));
        }
        assertThat(rows.set(app, FeatureId.VOICE_LANGUAGE, "ru")).isTrue();
        down();
        assertThat(recogniser().getLastRecognizerIntent().getStringExtra(RecognizerIntent.EXTRA_LANGUAGE)).isEqualTo("ru-RU");
        assertThat(rows.set(app, FeatureId.VOICE_LANGUAGE, "xx")).isFalse();
        assertThat(rows.get(app, FeatureId.VOICE_LANGUAGE)).isEqualTo("ru");
        assertThat(rows.set(app, FeatureId.VOICE_SPEAK, "off")).isTrue();
        assertThat(Assistant.prefs(app).getBoolean("speak_replies", true)).isFalse();
        assertThat(rows.get(app, FeatureId.VOICE_KEY)).isEqualTo("lumen_voice_key_off");
        Speaker.setKey(app, " a key ");
        assertThat(Assistant.prefs(app).getString("gemini_key", null)).isEqualTo("a key");
        assertThat(rows.get(app, FeatureId.VOICE_KEY)).isEqualTo("lumen_voice_key_on");
        up();
    }
}
