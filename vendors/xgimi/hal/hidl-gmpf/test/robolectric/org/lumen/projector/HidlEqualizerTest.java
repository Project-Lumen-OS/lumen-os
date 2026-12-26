// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;
import static org.lumen.projector.PeqCalls.OFF;
import static org.lumen.projector.PeqCalls.writes;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.IntConsumer;

import org.junit.Before;
import org.junit.Test;
import org.lumen.projector.audio.GmpfPeq;
import org.lumen.projector.audio.HidlPeq;
import org.lumen.projector.audio.PeqEngine;
import org.lumen.projector.audio.PeqProfile;
import org.lumen.projector.audio.VendorSoundWatch;
import org.lumen.system.OldImage;
import org.lumen.xgimi.audio.MediaPath;
import org.lumen.xgimi.audio.PathSwitch;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowApplication;
import org.robolectric.shadows.ShadowProcess;
import org.robolectric.util.ReflectionHelpers;

/** The equalizer of the Z9X and the RS 20 line: what the vendor is sent when the user changes it, and when something took it away. */
@Config(shadows = {FakeHwBinder.class, FakeHwParcel.class, OldImage.class})
public final class HidlEqualizerTest extends GmpfSession {
    private static final int MOVIE = 1, MUSIC = 2;
    private static final int HARMAN = 2, DTS = 5;
    private static final int[] HZ = {60, 150, 400, 1000, 2400, 6000, 15000};
    private static final List<String> BASS = PeqCalls.curve(HZ, 0, 25, -5, -20, -20, -20, -15);
    private static final List<String> NIGHT = PeqCalls.curve(HZ, -40, -30, -10, 0, 15, 10, 0);

    private PeqEngine eq;

    @Before public void vendor() {
        ShadowProcess.setPid(4321);
        output(MediaPath.NONE);
        prop("vendor.xgimi.audio.current.effect_process", "");
        PeqCalls.taken();
        Vendor.ANSWERS.put("26", HARMAN);
        Vendor.ANSWERS.put("62", MOVIE);
        startApp();
    }

    /** The process of the app starts, with nothing of the one before but its preferences. */
    private void startApp() {
        for (ShadowApplication.Wrapper w : new ArrayList<>(shadowOf(app).getRegisteredReceivers())) app.unregisterReceiver(w.broadcastReceiver);
        ReflectionHelpers.setStaticField(PeqEngine.class, "sEngine", null);
        ReflectionHelpers.<Collection<?>>getStaticField(PathSwitch.class, "CONFIRMED").clear();
        ReflectionHelpers.<Collection<?>>getStaticField(VendorSoundWatch.class, "LISTENERS").clear();
        Hal.CONNECT_LISTENERS.clear();
        HidlPeq.install(app);
        eq = PeqEngine.get();
        boot();
    }

    @Override protected void boot() {
        prop("sys.boot_completed", "1");
        prop("vendor.xgimi.ledOn", "true");
        prop("init.svc.bootanim", "stopped");
        startProcess();
        Vendor.calls();
    }

    @Override protected void report(int type, String value) { FakeHwBinder.event(type, value); }

    /** What this process has told the vendor about the output. */
    private static void output(int path) { ReflectionHelpers.setStaticField(PathSwitch.class, "sConfirmed", path); }

    private void outputConfirmed(int path) {
        output(path);
        for (IntConsumer c : ReflectionHelpers.<Collection<IntConsumer>>getStaticField(PathSwitch.class, "CONFIRMED")) c.accept(path);
    }

    private void vendorRestoredItsSound() {
        for (VendorSoundWatch.Listener l : ReflectionHelpers.<Collection<VendorSoundWatch.Listener>>getStaticField(VendorSoundWatch.class, "LISTENERS")) {
            l.onVendorSoundWrite("vendor sound write");
        }
    }

    /** The user has chosen {@code preset} for Movie, and it has gone out. */
    private void chosen(int preset) {
        eq.choose(MOVIE, preset);
        run(5_000);
        Vendor.calls();
    }

    @Test public void theProcessAndTheModeAreAskedBeforeACurveGoesOut() {
        eq.choose(MOVIE, PeqProfile.BASS);
        run(300);
        List<String> calls = order();
        assertThat(calls.subList(0, 3)).containsExactly("43()", "26()", "62()").inOrder();
        assertThat(calls.subList(3, calls.size())).isEqualTo(BASS);
    }

    @Test public void aHeldArrowIsOneWrite() {
        eq.choose(MOVIE, PeqProfile.BASS);
        run(100);
        eq.choose(MOVIE, PeqProfile.VOICE);
        eq.choose(MOVIE, PeqProfile.NIGHT);
        run(3_000);
        assertThat(writes(order())).isEqualTo(NIGHT);
    }

    @Test public void aFlatCurveCostsNothingUntilTheUserAsksForIt() {
        run(5_000);
        vendorRestoredItsSound();
        outputConfirmed(MediaPath.SPEAKER);
        run(5_000);
        Hal.run((g, g2) -> GmpfPeq.afterVendorCall(g, "42(true)"));
        settle();
        assertThat(writes(order())).isEmpty();
        eq.choose(MOVIE, PeqProfile.FLAT);
        run(3_000);
        assertThat(writes(order())).containsExactly(OFF);
    }

    @Test public void everySoundModeHasItsOwn() {
        chosen(PeqProfile.BASS);
        eq.choose(MUSIC, PeqProfile.NIGHT);
        run(5_000);
        Vendor.calls();
        Vendor.ANSWERS.put("62", MUSIC);
        Hal.run((g, g2) -> GmpfPeq.afterVendorCall(g, "61(2)"));
        settle();
        assertThat(writes(order())).isEqualTo(NIGHT);
        Vendor.ANSWERS.put("62", 12);                            // Sports, flat: what Music had must go
        Hal.run((g, g2) -> GmpfPeq.afterVendorCall(g, "61(12)"));
        Hal.run((g, g2) -> GmpfPeq.afterVendorCall(g, "61(12)"));
        settle();
        assertThat(writes(order())).containsExactly(OFF);
    }

    @Test public void inDtsTheBandsAreTheVendors() {
        chosen(PeqProfile.BASS);
        Vendor.ANSWERS.put("26", DTS);
        Hal.run((g, g2) -> GmpfPeq.afterVendorCall(g, "27(5)"));
        eq.choose(MOVIE, PeqProfile.NIGHT);
        run(1_000);
        assertThat(writes(order())).isEmpty();
        Vendor.ANSWERS.put("26", HARMAN);
        Hal.run((g, g2) -> GmpfPeq.afterVendorCall(g, "27(2)"));
        settle();
        assertThat(writes(order())).isEqualTo(NIGHT);
    }

    @Test public void aModeWithoutASoundOfItsOwnIsLeftAlone() {
        Vendor.ANSWERS.put("62", 20);
        eq.choose(20, PeqProfile.BASS);
        eq.choose(MOVIE, PeqProfile.BASS);
        run(1_000);
        assertThat(writes(order())).isEmpty();
    }

    @Test public void whatTheVendorRestoredIsWrittenOverOnce() {
        chosen(PeqProfile.BASS);
        vendorRestoredItsSound();
        outputConfirmed(MediaPath.SPEAKER);
        run(3_000);
        assertThat(writes(order())).isEqualTo(BASS);
    }

    @Test public void aWakeIsOneWrite() {
        chosen(PeqProfile.BASS);
        app.sendBroadcast(new Intent(Intent.ACTION_SCREEN_ON));
        run(2_500);
        assertThat(order()).isEmpty();
        run(30_000);
        assertThat(writes(order())).isEqualTo(BASS);
    }

    @Test public void aRefusedCurveIsTriedOnceMoreAndNeverTurnedOnHalf() {
        chosen(PeqProfile.BASS);
        Vendor.ANSWERS.put("50", 0);
        app.sendBroadcast(new Intent(Intent.ACTION_SCREEN_ON));
        run(30_000);
        assertThat(writes(order())).containsExactly(BASS.get(0), BASS.get(0));
    }

    @Test public void overArcOnlyTheUserWrites() {
        chosen(PeqProfile.BASS);
        outputConfirmed(MediaPath.ARC);
        run(1_000);
        assertThat(order()).isEmpty();
        eq.choose(MOVIE, PeqProfile.NIGHT);
        run(3_000);
        assertThat(writes(order())).isEqualTo(NIGHT);
        outputConfirmed(MediaPath.SPEAKER);
        run(3_000);
        assertThat(writes(order())).isEqualTo(NIGHT);
    }

    @Test public void aVendorThatDiedGetsTheCurveAgain() {
        chosen(PeqProfile.BASS);
        Vendor.die(true);
        settle();
        run(2_500);
        assertThat(writes(order())).isEmpty();
        run(2_000);
        assertThat(writes(order())).isEqualTo(BASS);
    }

    @Test public void afterAStartTheCurveFollowsTheVendorsOwnRestore() {
        chosen(PeqProfile.BASS);
        prop("sys.boot_completed", "");
        startApp();
        app.sendBroadcast(new Intent(Intent.ACTION_BOOT_COMPLETED));
        run(10_000);
        assertThat(order()).isEmpty();
        prop("vendor.xgimi.audio.current.effect_process", "2");
        run(5_000);
        assertThat(writes(order())).isEqualTo(BASS);
        for (int ms : new int[] {10_000, 110_000, 50_000}) {
            run(ms);
            assertThat(writes(order())).isEqualTo(BASS);
        }
        run(100_000);
        assertThat(order()).isEmpty();
    }

    /** The vendor's process outlives the app's: what the old one turned on is known to the new one. */
    @Test public void anAppThatStartedAgainTurnsOffWhatItHadTurnedOn() {
        chosen(PeqProfile.BASS);
        startApp();
        Vendor.ANSWERS.put("62", MUSIC);
        Hal.run((g, g2) -> GmpfPeq.afterVendorCall(g, "61(2)"));
        settle();
        assertThat(writes(order())).containsExactly(OFF);
    }

    private SharedPreferences store() {
        return app.createDeviceProtectedStorageContext().getSharedPreferences("lumen_eq", Context.MODE_PRIVATE);
    }

    /** The names and the form of the older versions, both ways: an update and its way back keep the curves. */
    @Test public void theCurvesOfAnOlderVersionAreKept() {
        app.createDeviceProtectedStorageContext().getSharedPreferences("z9x_eq", Context.MODE_PRIVATE).edit()
                .putInt("preset_1", 4).putString("custom_1", "2,-3,0,0,0,0,1").putInt("preset_2", 3).commit();
        OldImage.replaced();
        Family.modules().oldPreferences(app);
        assertThat(eq.setting(MOVIE).curve()).isEqualTo(new int[] {2, -3, 0, 0, 0, 0, 1});
        assertThat(eq.setting(MOVIE).preset).isEqualTo(eq.profile.custom());
        assertThat(eq.setting(MUSIC).preset).isEqualTo(PeqProfile.NIGHT);
        eq.draw(MUSIC, new int[] {0, 0, 0, 4, 0, 0, 0});
        assertThat(store().getString("custom_2", null)).isEqualTo("0,0,0,4,0,0,0");
        assertThat(store().getInt("preset_2", -1)).isEqualTo(4);
        eq.draw(MUSIC, new int[7]);
        assertThat(store().getInt("preset_2", -1)).isEqualTo(0);
    }

    @Test public void aBrokenStoreIsFlat() {
        store().edit().putInt("preset_1", 9).putInt("preset_2", 4).putString("custom_2", "12,x").putInt("preset_4", 4)
                .putString("custom_4", "6,12,12,12,12,12,12").commit();
        assertThat(eq.setting(MOVIE).preset).isEqualTo(PeqProfile.FLAT);
        assertThat(eq.setting(MUSIC).curve()).isEqualTo(new int[7]);
        assertThat(eq.setting(4).curve()).isEqualTo(new int[7]);
        eq.draw(MOVIE, eq.profile.highest());                    // more than the bands may lift together
        assertThat(eq.setting(MOVIE).preset).isEqualTo(PeqProfile.FLAT);
    }
}
