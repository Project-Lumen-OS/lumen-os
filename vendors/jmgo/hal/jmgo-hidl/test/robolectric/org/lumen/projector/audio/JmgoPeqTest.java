// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.audio;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import android.app.Application;
import android.media.AudioDeviceInfo;
import android.media.audiofx.AudioEffect;
import android.media.audiofx.DynamicsProcessing;

import java.util.List;
import java.util.UUID;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.testkit.AppProcess;
import org.lumen.testkit.FakeAudio;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowAudioEffect;

/** The equalizer of a JMGO projector over Android's own effect: what it does to the sound, and when it is not there. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = FakeAudio.class)
public final class JmgoPeqTest {
    private static final AppProcess PROCESS = new AppProcess(JmgoPeq.class, PeqEngine.class);

    private final Application app = RuntimeEnvironment.getApplication();

    /** Android's sound service lists the effect, as the vendor's file says. */
    public static void theVendorHasTheEffect() {
        ShadowAudioEffect.addEffect(new AudioEffect.Descriptor(AudioEffect.EFFECT_TYPE_DYNAMICS_PROCESSING.toString(), UUID.randomUUID().toString(), AudioEffect.EFFECT_INSERT,
                "Dynamics Processing", "The Android Open Source Project"));
    }

    private void starts() {
        PROCESS.end();
        JmgoPeq.install(app);
        AppProcess.run(5_000, 500);
    }

    @After public void over() { PROCESS.end(); }

    private static void chooses(int preset) {
        PeqEngine.get().choose(PeqProfile.ANY_MODE, preset);
        AppProcess.run(1_000, 100);
    }

    private static DynamicsProcessing effect() {
        List<AudioEffect> all = ShadowAudioEffect.getAudioEffects();
        assertThat(all).hasSize(1);
        return (DynamicsProcessing) all.get(0);
    }

    private static void nothingIsThere(String why) { assertWithMessage(why).that(ShadowAudioEffect.getAudioEffects()).isEmpty(); }

    @Test public void aCurveLowersFirstWhatItLifts() {
        theVendorHasTheEffect();
        starts();
        assertThat(JmgoPeq.usable()).isTrue();
        nothingIsThere("most projectors: nobody has touched it");
        for (int preset : new int[] {PeqProfile.BASS, PeqProfile.VOICE, PeqProfile.NIGHT}) {
            chooses(preset);
            DynamicsProcessing e = effect();
            assertThat(e.getEnabled()).isTrue();
            float most = 0, before = 0;
            for (int band = 0; band < PeqProfile.drawn("").bands(); band++) {
                DynamicsProcessing.EqBand b = e.getPreEqBandByChannelIndex(0, band);
                most = Math.max(most, b.getGain());
                assertWithMessage("each band goes on where the one before it ends").that(b.getCutoffFrequency()).isGreaterThan(before);
                before = b.getCutoffFrequency();
            }
            assertWithMessage("preset " + preset).that(most).isGreaterThan(0f);
            assertThat(e.getInputGainByChannelIndex(0)).isEqualTo(-most);
        }
        chooses(PeqProfile.FLAT);
        nothingIsThere("a flat curve");
    }

    /** It lies on everything that Android mixes, and headphones have a sound of their own. */
    @Test public void itGoesWhileTheSoundIsElsewhere() {
        theVendorHasTheEffect();
        starts();
        chooses(PeqProfile.VOICE);
        FakeAudio audio = FakeAudio.of(app);
        AudioDeviceInfo headphones = audio.connect(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, "00:11:22:33:44:55", "Headphones");
        AppProcess.run(1_000, 100);
        nothingIsThere("the headphones play");
        assertThat(JmgoPeq.usable()).isFalse();
        audio.disconnect(headphones);
        AppProcess.run(1_000, 100);
        assertThat(effect().getEnabled()).isTrue();
    }

    /** Android's sound service has started again: the effect of before is dead. */
    @Test public void aDeadEffectIsMadeAnew() {
        theVendorHasTheEffect();
        starts();
        chooses(PeqProfile.BASS);
        AudioEffect dead = effect();
        Shadow.<ShadowAudioEffect>extract(dead).setErrorCode(AudioEffect.ERROR_DEAD_OBJECT);
        chooses(PeqProfile.VOICE);
        AppProcess.run(5_000, 500);
        assertThat(effect()).isNotSameInstanceAs(dead);
        assertThat(effect().getEnabled()).isTrue();
    }

    @Test public void theCurveOutlivesTheApp() {
        theVendorHasTheEffect();
        starts();
        chooses(PeqProfile.NIGHT);
        effect().release();                                                     // it goes with the process
        starts();
        assertThat(effect().getEnabled()).isTrue();
    }

    @Test public void withoutTheEffectThereIsNoEqualizer() {
        starts();
        assertThat(PeqEngine.get()).isNull();
        assertThat(JmgoPeq.usable()).isFalse();
    }
}
