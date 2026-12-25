// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.robolectric.Shadows.shadowOf;

import android.app.ActivityManager;
import android.app.Application;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.view.KeyEvent;
import android.view.View;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.menu.MenuRequest;
import org.lumen.projector.ui.ActivityPanelHost;
import org.lumen.projector.ui.Panel;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.lumen.x50.projector.EyeCover.Front;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemProperties;
import org.robolectric.util.ReflectionHelpers;

/**
 * What opens while LumenEyeGuard covers the picture of an MT9681 projector: the eye card and nothing else, whichever key is pressed
 * and whoever asks. While the app in front cannot be read, nothing opens at all.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = {NamedResources.class, NoVirtualDevices.class})
public final class EyeCoverTest {
    private static final String GUARD = "org.lumen.x50.eyeguard", HOME = "org.lumen.home", INSTALLER = "org.lumen.dsuinstall";
    private static final int GEAR = KeyEvent.KEYCODE_SETTINGS, GEAR_HOLD = KeyEvent.KEYCODE_TV_MEDIA_CONTEXT_MENU,
            VOICE = KeyEvent.KEYCODE_SEARCH, APPS = KeyEvent.KEYCODE_TV_SATELLITE, DREAM = KeyEvent.KEYCODE_TV_SATELLITE_SERVICE;
    /** Every other key of the remotes that opens a page or starts something. */
    private static final int[] OTHERS = {KeyEvent.KEYCODE_TV_INPUT, VOICE, APPS, DREAM, KeyEvent.KEYCODE_FOCUS, KeyEvent.KEYCODE_TV_CONTENTS_MENU,
            KeyEvent.KEYCODE_MEDIA_STEP_BACKWARD, KeyEvent.KEYCODE_MEDIA_STEP_FORWARD, KeyEvent.KEYCODE_TV_NETWORK, KeyEvent.KEYCODE_TV_ZOOM_MODE,
            KeyEvent.KEYCODE_TV_TIMER_PROGRAMMING, KeyEvent.KEYCODE_TV_NUMBER_ENTRY, KeyEvent.KEYCODE_TV_TERRESTRIAL_ANALOG, KeyEvent.KEYCODE_TV_AUDIO_DESCRIPTION};

    private final Application app = RuntimeEnvironment.getApplication();
    private final String own = app.getPackageName();

    @Before public void aProjector() {
        NamedResources.use(R.class);
        ShadowSystemProperties.override("ro.lumen.device", "g0111");
        ShadowSystemProperties.override("ro.boot.xgimi.modelname", "G0111");
        assertThat(App.isX50()).isTrue();
        ReflectionHelpers.setStaticField(KeyReceiver.class, "sLastLongAt", -KeyReceiver.LONG_ONCE_MS);
        ReflectionHelpers.setStaticField(KeyReceiver.class, "sMicDown", false);
        ReflectionHelpers.setStaticField(ActivityPanelHost.class, "sInstance", null);       // it keeps the application of its first test
    }

    /** The apps on the screen, the front one first; null for one that Android does not name. */
    private void screen(String... packages) {
        List<ActivityManager.RunningTaskInfo> tasks = new ArrayList<>();
        for (String p : packages) {
            ActivityManager.RunningTaskInfo t = new ActivityManager.RunningTaskInfo();
            t.topActivity = p == null ? null : new ComponentName(p, p + ".Main");
            tasks.add(t);
        }
        shadowOf(app.getSystemService(ActivityManager.class)).setTasks(tasks);
    }

    private void event(int action, int code, long heldMs) {
        new KeyReceiver().onReceive(app, new Intent(Intent.ACTION_GLOBAL_BUTTON)
                .putExtra(Intent.EXTRA_KEY_EVENT, new KeyEvent(1_000, 1_000 + heldMs, action, code, 0)));
    }

    private void press(int code) {
        event(KeyEvent.ACTION_DOWN, code, 0);
        event(KeyEvent.ACTION_UP, code, 100);
    }

    /** What was started since the last call: classes of this app, actions of other ones. */
    private List<String> started() {
        List<String> out = new ArrayList<>();
        for (Intent i; (i = shadowOf(app).getNextStartedActivity()) != null; ) {
            out.add(i.getComponent() == null ? i.getAction() : i.getComponent().getShortClassName().replaceAll(".*\\.", ""));
        }
        return out;
    }

    private static Front front(String own, String... tops) {
        List<String> l = new ArrayList<>();
        for (String t : tops) l.add(t);
        return EyeCover.of(l, own);
    }

    // ------------------------------------------------------------------ the rule
    @Test public void aKnownAppInFrontIsOpen() {
        assertThat(front(own, HOME)).isEqualTo(Front.OPEN);
        assertThat(front(own, "com.android.tv.settings", HOME)).isEqualTo(Front.OPEN);
        assertThat(front(own, INSTALLER, HOME)).isEqualTo(Front.OPEN);
    }

    @Test public void theEyeProtectionInFrontIsTheCover() {
        assertThat(front(own, GUARD, HOME)).isEqualTo(Front.COVER);
        assertThat(front(own, GUARD, INSTALLER)).isEqualTo(Front.COVER);
    }

    /** The cover shows through the eye card and through a page that asks while it starts. */
    @Test public void aWindowOfThisAppIsLookedThrough() {
        assertThat(front(own, own, GUARD, HOME)).isEqualTo(Front.COVER);
        assertThat(front(own, own, own, GUARD)).isEqualTo(Front.COVER);
        assertThat(front(own, own, HOME, GUARD)).isEqualTo(Front.OPEN);
        assertThat(front(own, own)).isEqualTo(Front.OPEN);
    }

    @Test public void whatCannotBeReadIsUnknown() {
        assertThat(EyeCover.of(null, own)).isEqualTo(Front.UNKNOWN);
        assertThat(front(own)).isEqualTo(Front.UNKNOWN);
        assertThat(front(own, (String) null)).isEqualTo(Front.UNKNOWN);
        assertThat(front(own, "", HOME)).isEqualTo(Front.UNKNOWN);
        assertThat(front(own, own, null, HOME)).isEqualTo(Front.UNKNOWN);
    }

    @Test public void theLayersOverAGameGoUnderTheCoverAndUnderAnythingUnknown() {
        assertThat(EyeCover.up(Front.COVER)).isTrue();
        assertThat(EyeCover.up(Front.OPEN)).isFalse();
        assertThat(EyeCover.up(Front.UNKNOWN)).isNull();
    }

    @Test public void theFrontIsReadFromTheRunningTasks() {
        assertThat(EyeCover.front(app)).isEqualTo(Front.UNKNOWN);                 // Android names no task
        screen(GUARD, HOME);
        assertThat(EyeCover.front(app)).isEqualTo(Front.COVER);
        assertThat(EyeCover.allows(app, "a page")).isFalse();
        screen(own, GUARD, HOME);
        assertThat(EyeCover.front(app)).isEqualTo(Front.COVER);
        screen(HOME);
        assertThat(EyeCover.allows(app, "a page")).isTrue();
        screen((String) null);
        assertThat(EyeCover.front(app)).isEqualTo(Front.UNKNOWN);
        assertThat(EyeCover.allows(app, "a page")).isFalse();
    }

    /** The rule names another app of the image: under any other name its cover would be an app like any other. */
    @Test public void theCoverIsLumenEyeGuard() throws Exception {
        String manifest = Files.readString(Path.of(System.getProperty("lumen.gsi"), "apps/eyeguard/AndroidManifest.xml"));
        assertThat(manifest).contains("package=\"" + EyeCover.GUARD + "\"");
    }

    // ------------------------------------------------------------------ the keys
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
        assertThat(started()).containsExactly(KeyReceiver.ACTION_VOICE, Intent.ACTION_ALL_APPS, "Somnambulator");
    }

    /** The cover came up while somebody spoke: Lumen Home must hear that the key is up. */
    @Test public void aKeyThatWasDownBeforeTheCoverStillEnds() {
        screen(HOME);
        event(KeyEvent.ACTION_DOWN, VOICE, 0);
        screen(GUARD, HOME);
        event(KeyEvent.ACTION_UP, VOICE, 400);
        List<String> sent = new ArrayList<>();
        for (Intent i : shadowOf(app).getBroadcastIntents()) sent.add(i.getAction());
        assertThat(sent).containsExactly(KeyReceiver.ACTION_MIC_UP);
    }

    // ------------------------------------------------------------------ requests and pages
    @Test public void aMenuRequestOverTheCoverIsTheEyeCard() {
        screen(GUARD, HOME);
        new PanelReceiver().onReceive(app, new Intent(MenuRequest.SHOW_PANEL).putExtra("section", "picture"));
        assertThat(started()).containsExactly("EyeCardActivity");
        KeyReceiver.openMenu(app, null);
        assertThat(started()).containsExactly("EyeCardActivity");
        new SourceReceiver().onReceive(app, new Intent(SourceReceiver.ACTION));
        assertThat(FocusActivity.open(app)).isFalse();
        assertThat(started()).isEmpty();
    }

    @Test public void aRequestOverAnUnknownAppOpensNothing() {
        screen((String) null);
        new PanelReceiver().onReceive(app, new Intent(MenuRequest.SHOW_PANEL).putExtra("section", "eye"));
        new SourceReceiver().onReceive(app, new Intent(SourceReceiver.ACTION));
        assertThat(started()).isEmpty();
    }

    /** A page is on top of the tasks when it asks, so the cover is the second one. */
    @Test public void aPageClosesAtOnceOverTheCover() {
        screen(own, HOME);
        assertThat(Robolectric.buildActivity(ColorUniformityActivity.class).create().get().isFinishing()).isFalse();
        screen(own, GUARD, HOME);
        assertThat(Robolectric.buildActivity(ColorUniformityActivity.class).create().get().isFinishing()).isTrue();
    }

    @Test public void theMenuWindowAsksTheSameRule() {
        Panel menu = new Panel() {
            @Override public View onCreateView(Context c) { return new View(c); }
        };
        screen(GUARD, HOME);
        assertThat(X50Menu.host(app).show(menu)).isFalse();
        assertThat(started()).isEmpty();
        screen(HOME);
        assertThat(X50Menu.host(app).show(menu)).isTrue();
        assertThat(started()).containsExactly("PanelActivity");
    }
}
