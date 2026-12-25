// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;
import static org.lumen.projector.PeqCalls.OFF;
import static org.lumen.projector.PeqCalls.writes;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Looper;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.projector.audio.PeqEngine;
import org.lumen.projector.audio.PeqProfile;
import org.lumen.projector.audio.Play6Peq;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowApplication;
import org.robolectric.shadows.ShadowProcess;
import org.robolectric.shadows.ShadowSystemClock;
import org.robolectric.util.ReflectionHelpers;

/** The equalizer of the Play 6: one of four presets for every sound mode, written when the user picks it and when it got lost. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = {FakeHwBinder.class, FakeHwParcel.class, NamedResources.class, NoVirtualDevices.class})
public final class Play6EqualizerTest {
    private static final long STEP_MS = 100;
    private static final int[] HZ = {100, 150, 400, 1000, 2400, 6000, 12000};
    private static final List<String> BASS = PeqCalls.curve(HZ, 20, 5, -10, -10, -10, -10, -10);
    private static final List<String> VOICE = PeqCalls.curve(HZ, -25, -20, -10, 10, 25, 10, -5);
    private static final List<String> NIGHT = PeqCalls.curve(HZ, -40, -30, -10, 0, 15, 10, 0);

    private final Application app = RuntimeEnvironment.getApplication();
    private PeqEngine eq;

    @Before public void projector() {
        ShadowProcess.setPid(4321);
        NamedResources.use(R.class);
        ReflectionHelpers.setStaticField(Device.class, "sPlay6", true);
        Vendor.reset();
        PeqCalls.taken();
        Vendor.ANSWERS.put("26", 2);
        startApp();
    }

    /** The process of the app starts and comes through its gate. */
    private void startApp() {
        for (ShadowApplication.Wrapper w : new ArrayList<>(shadowOf(app).getRegisteredReceivers())) app.unregisterReceiver(w.broadcastReceiver);
        ReflectionHelpers.setStaticField(PeqEngine.class, "sEngine", null);
        ReflectionHelpers.<Collection<?>>getStaticField(Hal.class, "CONNECT_LISTENERS").clear();
        ReflectionHelpers.setStaticField(Hal.class, "sGateOpen", false);
        ReflectionHelpers.setStaticField(Hal.class, "sConnected", false);
        ReflectionHelpers.setStaticField(Hal.class, "sHal", null);
        Hal.init(app);
        Play6Peq.install(app);
        eq = PeqEngine.get();
        Hal.openGate(null);
        settle();
        Vendor.calls();
    }

    private void settle() {
        for (int i = 0; i < 4; i++) {
            shadowOf(Looper.getMainLooper()).idle();
            shadowOf(Hal.worker().getLooper()).idle();
        }
    }

    private void run(long ms) {
        for (long t = 0; t < ms; t += STEP_MS) {
            ShadowSystemClock.advanceBy(Duration.ofMillis(STEP_MS));
            settle();
        }
    }

    private static List<String> order() {
        List<String> out = new ArrayList<>();
        for (String c : Vendor.calls()) out.add(c.substring(c.indexOf(' ') + 1));
        return out;
    }

    /** The writes since the last look. */
    private static List<String> written() { return writes(order()); }

    private void chosen(int preset) {
        run(140_000);                                            // the looks after the connection are over
        eq.choose(0, preset);
        run(5_000);
        Vendor.calls();
    }

    @Test public void eachPresetGoesOutForThisSpeaker() {
        chosen(PeqProfile.FLAT);
        eq.choose(0, PeqProfile.BASS);
        run(1_000);
        List<String> calls = order();
        assertThat(calls.subList(0, 3)).containsExactly("26()", "43()", "60()").inOrder();
        assertThat(calls.subList(3, calls.size())).isEqualTo(BASS);
        eq.choose(0, PeqProfile.VOICE);
        run(1_000);
        assertThat(written()).isEqualTo(VOICE);
        eq.choose(0, PeqProfile.NIGHT);
        run(1_000);
        assertThat(written()).isEqualTo(NIGHT);
        eq.choose(0, PeqProfile.FLAT);
        run(1_000);
        assertThat(written()).containsExactly(OFF);
    }

    /** Most projectors: the equalizer was never touched, and the vendor hears nothing of it. */
    @Test public void withoutAChoiceNotEvenAReadIsSent() {
        run(140_000);
        app.sendBroadcast(new Intent(Intent.ACTION_SCREEN_ON));
        Play6Peq.afterSoundMode();
        run(10_000);
        assertThat(order()).containsNoneOf("26()", "43()", "60()", OFF);
    }

    @Test public void aConnectionIsFollowedByThreeLooks() {
        chosen(PeqProfile.BASS);
        startApp();
        run(6_000);
        assertThat(written()).isEqualTo(BASS);
        run(25_000);
        assertThat(written()).isEqualTo(BASS);
        run(100_000);
        assertThat(written()).isEqualTo(BASS);
        run(100_000);
        assertThat(written()).isEmpty();
    }

    @Test public void aWakeAndAnotherSoundModeAreOneWriteEach() {
        chosen(PeqProfile.BASS);
        app.sendBroadcast(new Intent(Intent.ACTION_SCREEN_ON));
        run(20_000);
        assertThat(written()).isEqualTo(BASS);
        Play6Peq.afterSoundMode();
        run(500);
        assertThat(written()).isEmpty();
        run(500);
        assertThat(written()).isEqualTo(BASS);
    }

    @Test public void onAnotherOutputNothingIsWritten() {
        chosen(PeqProfile.BASS);
        Vendor.ANSWERS.put("60", 3);                             // Bluetooth
        eq.choose(0, PeqProfile.NIGHT);
        run(3_000);
        assertThat(written()).isEmpty();
        Vendor.ANSWERS.put("60", 0);
        app.sendBroadcast(new Intent(Intent.ACTION_SCREEN_ON));
        run(5_000);
        assertThat(written()).isEqualTo(NIGHT);
    }

    /** Flat was chosen while the headphones played: the speaker still has the old curve. */
    @Test public void whatStayedOnGoesOffWhenTheSpeakerIsBack() {
        chosen(PeqProfile.BASS);
        Vendor.ANSWERS.put("60", 3);
        eq.choose(0, PeqProfile.FLAT);
        run(3_000);
        startApp();
        Vendor.ANSWERS.put("60", 0);
        run(6_000);
        assertThat(written()).containsExactly(OFF);
        run(30_000);
        assertThat(order()).containsNoneOf("26()", "43()", "60()", OFF);
    }

    @Test public void theMenuAsksWhetherItCanWork() {
        boolean[] can = new boolean[1];
        for (int[] c : new int[][] {{2, 0, 0, 1}, {5, 0, 0, 0}, {2, 1, 0, 0}, {2, 0, 2, 0}}) {
            Vendor.ANSWERS.put("26", c[0]);
            Vendor.ANSWERS.put("43", c[1]);
            Vendor.ANSWERS.put("60", c[2]);
            Hal.run((g, g2) -> can[0] = Play6Peq.usable(g));
            settle();
            assertThat(can[0]).isEqualTo(c[3] == 1);
        }
    }

    @Test public void theChoiceOfAnOlderVersionIsKept() {
        SharedPreferences p = app.createDeviceProtectedStorageContext().getSharedPreferences("p6_eq", Context.MODE_PRIVATE);
        p.edit().putInt("preset", 2).commit();
        assertThat(eq.setting(0).preset).isEqualTo(PeqProfile.VOICE);
        eq.choose(0, PeqProfile.NIGHT);
        assertThat(p.getInt("preset", -1)).isEqualTo(3);
        eq.choose(0, 4);                                         // no curve of the user's own here
        assertThat(eq.setting(0).preset).isEqualTo(PeqProfile.NIGHT);
    }
}
