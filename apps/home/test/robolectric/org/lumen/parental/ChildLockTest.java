// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.parental;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.Application;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.ProviderInfo;
import android.os.Looper;
import android.provider.Settings;
import android.view.KeyEvent;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.home.FilesLink;
import org.lumen.home.Launch;
import org.lumen.home.data.AppSource;
import org.lumen.home.data.Card;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.RealObject;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowContentResolver;

/** The child lock of a projector: every way to an app meets it, and what the parent has set is not lost. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = Application.class, qualifiers = "w1920dp-h1080dp-mdpi", shadows = {NamedResources.class, NoVirtualDevices.class})
public final class ChildLockTest {
    private static final String KIDS = "com.kids.app", FILMS = "com.films.app", PORT = "org.lumen.tvinput/.HdmiInputService/HW",
            HDMI1 = ParentalRules.INPUT_PREFIX + PORT + 1, HDMI2 = ParentalRules.INPUT_PREFIX + PORT + 2;
    private final Application app = RuntimeEnvironment.getApplication();

    @Before
    public void aProjectorWithHome() {
        Parental.OPENING.close();                                 // the memory of Home lives longer than one test
        FullDisk.full = false;
        NamedResources.use(org.lumen.icons.R.class);
        NamedResources.use(R.class);
        ProviderInfo p = new ProviderInfo();
        p.packageName = app.getPackageName();
        p.name = ParentalProvider.class.getName();
        p.authority = ParentalClient.AUTHORITY;
        p.applicationInfo = new ApplicationInfo();
        p.applicationInfo.packageName = p.packageName;
        shadowOf(app.getPackageManager()).addOrUpdateProvider(p);
        ShadowContentResolver.registerProviderInternal(ParentalClient.AUTHORITY, Robolectric.setupContentProvider(ParentalProvider.class, ParentalClient.AUTHORITY));
    }

    private final List<ActivityController<PinActivity>> screens = new ArrayList<>();

    /** The password screen that Home has put up comes to the front. */
    private ActivityController<PinActivity> screen() {
        Intent i = shadowOf(app).getNextStartedActivity();
        assertThat(i.getComponent().getClassName()).isEqualTo(PinActivity.class.getName());
        ActivityController<PinActivity> a = Robolectric.buildActivity(PinActivity.class, i).setup();
        screens.add(a);
        return a;
    }

    /** Home knows the screen that is up: none may stay behind for the next test. */
    @After
    public void noScreenStays() { screens.forEach(ActivityController::close); }

    private void childMode() {
        assertThat(ParentalClient.setPin(app, "UDLR")).isTrue();
        assertThat(ParentalClient.set(app, ParentalSettings.ALLOW, KIDS)).isTrue();
        assertThat(ParentalClient.set(app, ParentalSettings.CHILD, ParentalSettings.ON)).isTrue();
    }

    private Door ask(String app) { return ParentalClient.door(this.app, app, new Intent("play").setPackage(app)); }

    /** The voice and the keys of the remote start apps too. */
    @Test
    public void whoeverStartsAnAppComesThroughTheDoor() {
        assertThat(ask(FILMS)).isEqualTo(Door.OPEN);
        childMode();
        assertThat(ask(KIDS)).isEqualTo(Door.OPEN);
        assertThat(shadowOf(app).getNextStartedActivity()).isNull();
        assertThat(ask(FILMS)).isEqualTo(Door.ASKED);
        Intent asked = shadowOf(app).getNextStartedActivity();
        assertThat(asked.getComponent().getClassName()).isEqualTo(PinActivity.class.getName());
        assertThat(asked.getParcelableExtra(PinActivity.EXTRA_THEN, Intent.class).getPackage()).isEqualTo(FILMS);
        assertThat(ParentalClient.set(app, ParentalSettings.LOCK_OFF, "")).isTrue();
        assertThat(ask(FILMS)).isEqualTo(Door.OPEN);
    }

    // ------------------------------------------------------------------ inputs

    private Door enter(String key) { return ParentalClient.enter(app, key, new Intent("view").setPackage(key)); }

    private String sign() { return Settings.Global.getString(app.getContentResolver(), LockSign.SETTING); }

    /** The parent types {@code keys} on the password screen that Home has put up. */
    private Intent type(String keys) {
        ActivityController<PinActivity> a = screen();
        for (char k : keys.toCharArray()) {
            int code = k == 'U' ? KeyEvent.KEYCODE_DPAD_UP : k == 'D' ? KeyEvent.KEYCODE_DPAD_DOWN : k == 'L' ? KeyEvent.KEYCODE_DPAD_LEFT : KeyEvent.KEYCODE_DPAD_RIGHT;
            a.get().onKeyDown(code, new KeyEvent(KeyEvent.ACTION_DOWN, code));
        }
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500));
        a.close();
        return shadowOf(app).getNextStartedActivity();
    }

    /** The one who starts an input asks, and the viewer asks once more: the password is typed once. */
    @Test
    public void thePasswordOpensAnInputOnce() {
        childMode();
        assertThat(ask(HDMI1)).isEqualTo(Door.ASKED);
        assertWithMessage("a wrong password").that(type("UUUU")).isNull();
        assertThat(enter(HDMI1)).isEqualTo(Door.ASKED);
        assertThat(type("UDLR").getPackage()).isEqualTo(HDMI1);
        assertThat(enter(HDMI2)).isEqualTo(Door.ASKED);
        assertThat(shadowOf(app).getNextStartedActivity().getStringExtra(PinActivity.EXTRA_KEY)).isEqualTo(HDMI2);
        assertThat(enter(HDMI1)).isEqualTo(Door.OPEN);
        assertWithMessage("back from under another screen").that(enter(HDMI1)).isEqualTo(Door.OPEN);
        assertThat(ask(HDMI1)).isEqualTo(Door.OPEN);
        assertWithMessage("an app that is free ends it").that(ask(KIDS)).isEqualTo(Door.OPEN);
        assertThat(enter(HDMI1)).isEqualTo(Door.ASKED);
    }

    @Test
    public void theOpeningEndsWithItsViewer() throws Exception {
        childMode();
        ask(HDMI1);
        type("UDLR");
        assertThat(enter(HDMI1)).isEqualTo(Door.OPEN);
        ParentalClient.left(app, HDMI1);
        while (Parental.OPENING.lasts(HDMI1)) Thread.sleep(1);
        assertThat(enter(HDMI1)).isEqualTo(Door.ASKED);
    }

    /** A console that wakes sends its message again and again. */
    @Test
    public void oneScreenAsksForOneInput() {
        childMode();
        ask(HDMI1);
        ActivityController<PinActivity> a = screen();
        assertThat(enter(HDMI1)).isEqualTo(Door.ASKED);
        assertThat(shadowOf(app).getNextStartedActivity()).isNull();
        assertThat(enter(HDMI2)).isEqualTo(Door.ASKED);
        screen();
        assertWithMessage("the older question is over").that(a.get().isFinishing()).isTrue();
    }

    /** The password of the power on let HDMI 1 in while it was free, so the viewer took no entry. Then the parent begins child mode. */
    @Test
    public void anEntryThatWasNotNeededEndsWithAChangeOfTheLock() {
        childMode();
        ask(HDMI1);
        type("UDLR");
        assertThat(ParentalClient.set(app, ParentalSettings.DENY, KIDS)).isTrue();
        assertThat(enter(HDMI1)).isEqualTo(Door.ASKED);
    }

    // ------------------------------------------------------------------ what the other apps know by themselves

    @Test
    public void everyAppIsToldHowTheLockStands() {
        assertThat(ParentalClient.open(app, HDMI1)).isFalse();
        assertThat(ask(HDMI1)).isEqualTo(Door.OPEN);
        assertWithMessage("Home has said it now").that(ParentalClient.open(app, HDMI1)).isTrue();
        childMode();
        assertThat(ParentalClient.open(app, HDMI1)).isFalse();
        assertThat(ParentalClient.set(app, ParentalSettings.ALLOW, HDMI1)).isTrue();
        assertThat(ParentalClient.open(app, HDMI1)).isTrue();
        assertThat(ParentalClient.open(app, HDMI2)).isFalse();
        assertThat(ParentalClient.set(app, ParentalSettings.DENY, HDMI1)).isTrue();
        assertThat(ParentalClient.open(app, HDMI1)).isFalse();
        assertThat(ParentalClient.set(app, ParentalSettings.LOCK_OFF, "")).isTrue();
        assertThat(ParentalClient.open(app, HDMI2)).isTrue();
    }

    /** Home without a way into the settings of Android. */
    private Context mute() {
        return new ContextWrapper(app) {
            @Override public ContentResolver getContentResolver() { throw new SecurityException("not now"); }
        };
    }

    @Test
    public void aLockThatNobodyCanBeToldOfIsNotSaidToBeOn() {
        String before = sign();
        assertThat(Parental.write(mute(), s -> {
            s.setPin("UDLR");
            s.lockOn = true;
            s.range = ControlRange.GLOBAL;
            return true;
        })).isFalse();
        assertThat(Parental.load(app).lockOn).isFalse();
        assertThat(sign()).isEqualTo(before);
    }

    /** The disk of the projector: it takes what it is given, but says that it did not keep it. */
    @Implements(className = "android.app.SharedPreferencesImpl$EditorImpl")
    public static final class FullDisk {
        static boolean full;
        @RealObject private Object editor;

        @Implementation protected boolean commit() {
            boolean kept = Shadow.<Boolean>directlyOn(editor, "android.app.SharedPreferencesImpl$EditorImpl", "commit");
            return kept && !full;
        }
    }

    @Test
    @Config(shadows = FullDisk.class)
    public void aLockThatIsNotKeptIsStillOn() {
        childMode();
        FullDisk.full = true;
        assertThat(ParentalClient.set(app, ParentalSettings.LOCK_OFF, "")).isFalse();
        assertThat(Parental.load(app).lockOn).isTrue();
        assertThat(ParentalClient.open(app, HDMI1)).isFalse();
        assertThat(ask(HDMI1)).isEqualTo(Door.ASKED);
    }

    // ------------------------------------------------------------------ the power on, the time

    private SharedPreferences kept() { return app.createDeviceProtectedStorageContext().getSharedPreferences("lumen_parental", Context.MODE_PRIVATE); }

    /** The projector was off: what Home keeps and what it has told are of the start before this one. */
    private void anotherStart() {
        kept().edit().putString("boot_id", "the start before").commit();
        Settings.Global.putString(app.getContentResolver(), LockSign.SETTING, sign().replace(ParentalClient.bootMark(app), "the start before"));
    }

    /** What Lumen 1.0.10-beta41 left behind: the mark of its start was a number. */
    @Test
    public void theFirstStartAfterAnUpdateReadsWhatTheOldHomeKept() {
        childMode();
        kept().edit().remove("boot_id").putLong("boot_mark", 1798378412L).commit();
        assertThat(ask(HDMI1)).isEqualTo(Door.ASKED);
        assertThat(Parental.load(app).childMode).isTrue();
    }

    /** The source of the power on can be there before Home was in front. */
    @Test
    public void thePasswordOfThePowerOnHoldsForAnInput() {
        childMode();
        ParentalClient.set(app, ParentalSettings.CHILD, ParentalSettings.OFF);
        ParentalClient.set(app, ParentalSettings.BOOT_PIN, ParentalSettings.ON);
        assertWithMessage("the parent who sets it is there").that(ParentalClient.open(app, HDMI1)).isTrue();
        anotherStart();
        assertThat(enter(HDMI1)).isEqualTo(Door.ASKED);
        Intent screen = shadowOf(app).peekNextStartedActivity();
        assertThat(screen.getIntExtra(PinActivity.EXTRA_MODE, -1)).isEqualTo(PinActivity.BOOT);
        assertThat(type("UDLR").getPackage()).isEqualTo(HDMI1);
        assertWithMessage("typed once for all of this start").that(ParentalClient.open(app, HDMI2)).isTrue();
    }

    @Test
    public void childModeBeginsWithThePowerOnAlsoForAnInput() {
        childMode();
        ParentalClient.set(app, ParentalSettings.CHILD, ParentalSettings.OFF);
        ParentalClient.set(app, ParentalSettings.BOOT_CHILD, ParentalSettings.ON);
        assertThat(ParentalClient.open(app, HDMI1)).isTrue();
        anotherStart();
        assertThat(enter(HDMI1)).isEqualTo(Door.ASKED);
        assertThat(Parental.load(app).childMode).isTrue();
    }

    @Test
    public void aTimeThatIsUsedUpEndsTheOpeningToo() {
        childMode();
        ParentalClient.set(app, ParentalSettings.ALLOW, HDMI1);
        ParentalClient.set(app, ParentalSettings.DAILY, "60");
        Parental.change(app, s -> {
            s.usedToday = 60;
            return true;
        });
        assertThat(ParentalClient.limited(app)).isTrue();
        assertThat(enter(HDMI1)).isEqualTo(Door.ASKED);
        type("UDLR");
        assertThat(ParentalClient.limited(app)).isFalse();
        assertThat(enter(HDMI1)).isEqualTo(Door.OPEN);
    }

    // ------------------------------------------------------------------ the cards of Home

    private String opens(String intent) {
        Card k = new Card();
        k.kind = Card.MORE_APPS;
        k.intent = intent;
        Activity home = Robolectric.buildActivity(Activity.class).get();
        assertThat(Launch.open(home, k)).isTrue();
        Intent i = shadowOf(app).getNextStartedActivity();
        if (i == null) return null;
        Intent then = i.getParcelableExtra(PinActivity.EXTRA_THEN, Intent.class);
        return then == null ? i.getComponent().getPackageName() : "password, then " + then.getComponent().getPackageName();
    }

    /** A drive, the apps on it and the store of Google open an app like any tile. */
    @Test
    public void theCardsOfADriveAndOfTheStoreAskToo() throws Exception {
        ComponentName store = new ComponentName(AppSource.PKG_PLAY, AppSource.PKG_PLAY + ".Main");
        shadowOf(app.getPackageManager()).addActivityIfNotPresent(store);
        IntentFilter f = new IntentFilter(Intent.ACTION_MAIN);
        f.addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER);
        shadowOf(app.getPackageManager()).addIntentFilterForActivity(store, f);
        String[] cards = {"usb", FilesLink.FILES + "/storage/1234", null}, apps = {FilesLink.PKG, FilesLink.PKG, AppSource.PKG_PLAY};
        for (int i = 0; i < cards.length; i++) assertWithMessage(cards[i]).that(opens(cards[i])).isEqualTo(apps[i]);
        childMode();
        for (int i = 0; i < cards.length; i++) assertWithMessage(cards[i]).that(opens(cards[i])).isEqualTo("password, then " + apps[i]);
        for (String app : apps) ParentalClient.set(this.app, ParentalSettings.ALLOW, app);
        for (int i = 0; i < cards.length; i++) assertWithMessage(cards[i]).that(opens(cards[i])).isEqualTo(apps[i]);
    }

    /** The time watch counts a minute in the moment in which the parent writes on the page of the menu. */
    @Test
    public void aMinuteTakesNoSettingBack() throws Exception {
        childMode();
        Thread parent = new Thread(() -> IntStream.range(0, 200).forEach(i ->
                Parental.change(app, s -> ParentalSettings.apply(s, ParentalSettings.ALLOW, "app" + i))));
        parent.start();
        for (int i = 0; i < 200; i++) {
            Parental.change(app, s -> {
                ParentalRules.tick(s, 1, 0);
                return true;
            });
        }
        parent.join();
        ParentalState s = Parental.load(app);
        assertThat(s.allowed).hasSize(201);
        assertThat(s.usedToday).isEqualTo(200);
    }

    /** A child that presses faster than the screen looks: four keys are the password, whatever comes behind them. */
    @Test
    public void aFifthKeyIsNoPartOfThePassword() {
        PinActivity a = Robolectric.buildActivity(PinActivity.class, PinActivity.forResult(app, PinActivity.SET)).setup().get();
        for (int i = 0; i < 2; i++) {
            for (int key : new int[] {KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_DOWN}) {
                a.onKeyDown(key, new KeyEvent(KeyEvent.ACTION_DOWN, key));
            }
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500));
        }
        assertThat(a.isFinishing()).isTrue();
        assertThat(Parental.load(app).pin("UULR")).isTrue();
    }
}
