// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.audio;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.IntConsumer;

import org.junit.After;
import org.junit.Test;
import org.lumen.menu.FeatureId;
import org.lumen.projector.Mt9681Evening;
import org.lumen.projector.Mt9681Unit;
import org.lumen.projector.hal.FakeVendor;
import org.lumen.projector.hal.VendorEvents;
import org.lumen.projector.panel.MenuHost;
import org.lumen.xgimi.audio.MediaPath;
import org.lumen.xgimi.audio.PathSwitch;
import org.lumen.xgimi.audio.VendorAudioEvents;
import org.robolectric.util.ReflectionHelpers;

/** The equalizer of an MT9681 projector: what the vendor gets when the user chooses a curve, and when it has changed its own sound. */
public final class Mt9681PeqTest extends Mt9681Evening {
    private static final int STANDARD = 20, MOVIE = 1, HARMAN = 2, DTS = 5;
    private static final int[] HZ = {60, 150, 400, 1000, 2400, 6000, 15000}, BASS = {0, 25, -5, -20, -20, -20, -15}, NIGHT = {-40, -30, -10, 0, 15, 10, 0};
    private static final String OFF = "SetPEQEnable 0";

    private PeqEngine eq;

    /** The app of {@code model} starts and hears its vendor; what it writes then is over. */
    private void starts(String model) {
        on(model);
        again();
        app.createDeviceProtectedStorageContext().getSharedPreferences("lumen_eq", 0).edit().clear().commit();
        menu = MenuHost.newFeatures(app);
        FakeVendor.asked();
    }

    private void again() {
        ReflectionHelpers.setStaticField(PeqEngine.class, "sEngine", null);
        ReflectionHelpers.<Collection<?>>getStaticField(PathSwitch.class, "CONFIRMED").clear();
        Mt9681Unit.nothingWaits();
        Mt9681Unit.newProcess();
        output(MediaPath.NONE);
        Mt9681Peq.install(app);
        eq = PeqEngine.get();
        VendorEvents.install();
        settle();
    }

    @After public void noEngine() {
        ReflectionHelpers.setStaticField(PeqEngine.class, "sEngine", null);
        ReflectionHelpers.<Collection<?>>getStaticField(PathSwitch.class, "CONFIRMED").clear();
        output(MediaPath.NONE);
    }

    private static void output(int path) { ReflectionHelpers.setStaticField(PathSwitch.class, "sConfirmed", path); }

    private static void outputConfirmed(int path) {
        output(path);
        for (IntConsumer c : ReflectionHelpers.<Collection<IntConsumer>>getStaticField(PathSwitch.class, "CONFIRMED")) c.accept(path);
    }

    private static List<String> curve(int... tenths) {
        List<String> out = new ArrayList<>();
        for (int b = 0; b < 13; b++) out.add("SetPEQ " + (b + 1) + "," + (b < HZ.length ? tenths[b] + "," + HZ[b] : "0,1000") + ",10");
        out.add("SetPEQEnable 1");
        return out;
    }

    private static List<String> written() { return sentOf("SetPEQ", "SetPEQEnable"); }

    private void chosen(int mode, int preset) {
        eq.choose(mode, preset);
        pass(1_000);
        written();
    }

    @Test public void aChosenCurveGoesOutOnEveryModel() {
        everyModelWith(FeatureId.SOUND_EQ, m -> {
            starts(m);
            eq.choose(STANDARD, PeqProfile.BASS);
            pass(1_000);
            assertWithMessage(m).that(written()).isEqualTo(curve(BASS));
            assertWithMessage(m).that(shows(FeatureId.SOUND_EQ)).isNotEmpty();
        });
    }

    /** A projector whose owner never opened the page sounds as its stock does. */
    @Test public void withoutACurveNothingIsEverWritten() {
        starts("g0111");
        pass(6_000);
        outputConfirmed(MediaPath.SPEAKER);
        Mt9681Peq.onAudioEvent(VendorAudioEvents.EVENT_EQ_CHANGE);
        choose(FeatureId.SOUND_MODE, "movie");
        pass(4_000);
        assertThat(sentOf("SetPEQ")).isEmpty();
    }

    /** The vendor says that its sound changes before it changes it, and turns the filters off then. */
    @Test public void theCurveComesBackWhenTheVendorIsDone() {
        starts("g0111");
        pass(6_000);                                                               // the look after the start is over
        chosen(STANDARD, PeqProfile.BASS);
        for (int i = 0; i < 3; i++) {
            Mt9681Peq.onAudioEvent(VendorAudioEvents.EVENT_EQ_CHANGE);
            pass(500);
        }
        assertWithMessage("not while it still changes").that(written()).isEmpty();
        pass(1_000);
        assertWithMessage("once for all three").that(written()).isEqualTo(curve(BASS));
        Mt9681Peq.onAudioEvent(VendorAudioEvents.EVENT_EQ_CHANGE + 1);
        pass(2_000);
        assertThat(written()).isEmpty();
    }

    /** No firmware is known to do it, and one that did would get the curve every second. */
    @Test public void anEventBehindOurOwnWriteIsNotAnswered() {
        starts("g0111");
        also("SetPEQEnable", () -> Mt9681Peq.onAudioEvent(VendorAudioEvents.EVENT_EQ_CHANGE));
        eq.choose(STANDARD, PeqProfile.BASS);
        pass(4_000);
        assertThat(written()).isEqualTo(curve(BASS));
    }

    /** What the user picks is tried once more, as the curve after a wake: the page said Bass, and nobody heard it. */
    @Test public void aChoiceThatTheVendorRefusesIsTriedOnceMore() {
        starts("g0111");
        pass(6_000);
        written();
        FakeVendor.answers("SetPEQ", 0);
        eq.choose(STANDARD, PeqProfile.BASS);
        pass(1_000);
        assertThat(written()).containsExactly(curve(BASS).get(0));
        FakeVendor.answers("SetPEQ", 1);
        pass(4_000);
        assertThat(written()).isEqualTo(curve(BASS));
    }

    @Test public void everySoundModeHasItsOwn() {
        starts("g0111");
        chosen(STANDARD, PeqProfile.BASS);
        chosen(MOVIE, PeqProfile.NIGHT);
        choose(FeatureId.SOUND_MODE, "movie");
        written();
        pass(4_000);
        assertWithMessage("also when the vendor did not say so").that(written()).isEqualTo(curve(NIGHT));
    }

    /** In DTS Virtual:X the vendor has its tuning of the speaker in the same filters. */
    @Test public void nothingIsWrittenOverTheTuningOfTheVendor() {
        starts("g0111");
        chosen(STANDARD, PeqProfile.BASS);
        choose(FeatureId.SOUND_ENHANCEMENT, "dts_vx");
        written();
        Mt9681Peq.onAudioEvent(VendorAudioEvents.EVENT_EQ_CHANGE);
        eq.choose(STANDARD, PeqProfile.NIGHT);
        pass(5_000);
        assertThat(written()).isEmpty();
        FakeVendor.answers("getDtsEffectsEnable", 1);
        FakeVendor.answers("getSoundProcessType", HARMAN);
        eq.choose(STANDARD, PeqProfile.VOICE);
        pass(1_000);
        assertWithMessage("DTS alone").that(written()).isEmpty();
        FakeVendor.answers("getDtsEffectsEnable", 0);
        Mt9681Peq.onAudioEvent(VendorAudioEvents.EVENT_EQ_CHANGE);
        pass(2_000);
        assertThat(written()).hasSize(14);
    }

    @Test public void aReceiverGetsTheSoundAsItIs() {
        starts("g0111");
        chosen(STANDARD, PeqProfile.BASS);
        output(MediaPath.ARC);
        Mt9681Peq.onAudioEvent(VendorAudioEvents.EVENT_EQ_CHANGE);
        pass(2_000);
        assertThat(written()).isEmpty();
        outputConfirmed(MediaPath.SPEAKER);
        pass(2_000);
        assertThat(written()).isEqualTo(curve(BASS));
    }

    @Test public void flatTurnsTheFiltersOff() {
        starts("g0111");
        chosen(STANDARD, PeqProfile.BASS);
        eq.choose(STANDARD, PeqProfile.FLAT);
        pass(1_000);
        assertThat(written()).containsExactly(OFF);
    }

    /** The choice is stored, and the vendor's start has turned the filters off. */
    @Test public void theCurveIsThereAfterARestart() {
        starts("g0111");
        chosen(STANDARD, PeqProfile.BASS);
        again();
        pass(6_000);
        assertThat(written()).isEqualTo(curve(BASS));
    }

    @Test public void theRowSaysWhoHasTheEqualizer() {
        starts("g0111");
        String flat = shows(FeatureId.SOUND_EQ);
        chosen(STANDARD, PeqProfile.BASS);
        String bass = shows(FeatureId.SOUND_EQ);
        FakeVendor.answers("getSoundProcessType", DTS);
        String dts = shows(FeatureId.SOUND_EQ);
        assertThat(List.of(flat, bass, dts)).containsNoDuplicates();
        assertThat(flat).isNotEmpty();
    }
}
