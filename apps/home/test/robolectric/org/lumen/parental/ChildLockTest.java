// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.parental;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.ProviderInfo;
import android.os.Looper;
import android.view.KeyEvent;

import java.time.Duration;
import java.util.stream.IntStream;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowContentResolver;

/** The child lock of a projector: every way to an app meets it, and what the parent has set is not lost. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = Application.class, qualifiers = "w1920dp-h1080dp-mdpi", shadows = {NamedResources.class, NoVirtualDevices.class})
public final class ChildLockTest {
    private static final String KIDS = "com.kids.app", FILMS = "com.films.app";
    private final Application app = RuntimeEnvironment.getApplication();

    @Before
    public void aProjectorWithHome() {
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
