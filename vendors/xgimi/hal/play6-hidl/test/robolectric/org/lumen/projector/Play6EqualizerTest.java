// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;
import static org.lumen.projector.PeqCalls.OFF;
import static org.lumen.projector.PeqCalls.writes;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

import java.util.List;

import org.junit.Test;
import org.lumen.projector.audio.PeqEngine;
import org.lumen.projector.audio.PeqProfile;
import org.lumen.projector.audio.Play6Peq;
import org.robolectric.util.ReflectionHelpers;

/** The equalizer of the Play 6: one of four presets for every sound mode, written when the user picks it and when it got lost. */
public final class Play6EqualizerTest extends Play6Session {
    private static final int[] HZ = {100, 150, 400, 1000, 2400, 6000, 12000};
    private static final List<String> BASS = PeqCalls.curve(HZ, 20, 5, -10, -10, -10, -10, -10);
    private static final List<String> VOICE = PeqCalls.curve(HZ, -25, -20, -10, 10, 25, 10, -5);
    private static final List<String> NIGHT = PeqCalls.curve(HZ, -40, -30, -10, 0, 15, 10, 0);

    private PeqEngine eq;

    @Override protected void vendor() {
        PeqCalls.taken();
        Vendor.ANSWERS.put("26", 2);
    }

    @Override protected void install() {
        ReflectionHelpers.setStaticField(PeqEngine.class, "sEngine", null);
        Play6Peq.install(app);
        eq = PeqEngine.get();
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
