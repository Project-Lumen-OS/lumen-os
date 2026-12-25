// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.audio;

import static android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP;
import static android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER;
import static android.media.AudioDeviceInfo.TYPE_HDMI_ARC;
import static android.media.AudioDeviceInfo.TYPE_LINE_DIGITAL;
import static android.media.AudioDeviceInfo.TYPE_USB_DEVICE;
import static android.media.AudioDeviceInfo.TYPE_WIRED_HEADPHONES;
import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.lumen.audio.OutputDevice.ARC;
import static org.lumen.audio.OutputDevice.AUTO;
import static org.lumen.audio.OutputDevice.BT;
import static org.lumen.audio.OutputDevice.OPTICAL;
import static org.lumen.audio.OutputDevice.SPEAKER;
import static org.lumen.audio.OutputDevice.USB;
import static org.lumen.audio.OutputDevice.WIRED;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioDeviceInfo;
import android.os.Handler;
import android.os.Looper;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.testkit.FakeCec;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

/** Where the sound goes, what the rows say and what HDMI-CEC is told: SoundOutput over Android's own rules (FakeAudio, FakeCec). */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = FakeAudio.class)
public final class SoundOutputTest {
    /** The projector of a test. */
    private static final class Unit implements SoundOutput.Adapter {
        Jack jack = Jack.SENSED;
        boolean digital = true;
        long again;

        @Override public Jack jack() { return jack; }

        @Override public boolean digitalFormat() { return digital; }

        @Override public long reapplyAfterMs() { return again; }
    }

    private final Unit unit = new Unit();
    private Application app;
    private FakeAudio audio;
    private FakeCec cec;
    private SoundOutput sound;

    @Before
    public void aProjectorWithItsSpeaker() {
        app = RuntimeEnvironment.getApplication();
        audio = FakeAudio.of(app);
        cec = new FakeCec(app);
        audio.connect(TYPE_BUILTIN_SPEAKER, "", "speaker");
        audio.connect(TYPE_LINE_DIGITAL, "", "Spdif");          // the vendor policy lists it on every model
    }

    @After
    public void noModel() { model(null, MediaPath.NONE); }

    /** What PathSwitch knows: the model's chip table and the path the vendor confirmed. */
    private static void model(ChipTable t, int confirmed) {
        ReflectionHelpers.setStaticField(PathSwitch.class, "sTable", t);
        ReflectionHelpers.setStaticField(PathSwitch.class, "sConfirmed", confirmed);
    }

    private SharedPreferences stored() {
        return app.createDeviceProtectedStorageContext().getSharedPreferences("audio_output", Context.MODE_PRIVATE);
    }

    private void start() {
        sound = new SoundOutput(app, unit, new Handler(Looper.getMainLooper()));
        sound.start();
        settle(0);
    }

    private void settle(long ms) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms)); }

    private void choose(String kind) {
        assertWithMessage("offered: " + kind).that(sound.chose(kind)).isTrue();
        settle(0);
    }

    private List<String> rows() {
        List<String> out = new ArrayList<>();
        for (OutputDevice d : sound.read().rows) out.add(d.kind);
        return out;
    }

    private List<String> formats() {
        List<String> out = new ArrayList<>();
        for (String s : audio.hal) if (s.startsWith("digital_output_format=")) out.add(s.substring(s.indexOf('=') + 1));
        return out;
    }

    // ------------------------------------------------------------------ where it plays
    @Test
    public void autoFollowsTheOutputConnectedLast() {
        start();
        assertThat(audio.route()).containsExactly(TYPE_BUILTIN_SPEAKER);
        AudioDeviceInfo bt = audio.connect(TYPE_BLUETOOTH_A2DP, "AA:BB", "JBL");
        settle(0);
        assertThat(audio.route()).containsExactly(TYPE_BLUETOOTH_A2DP);
        audio.connect(TYPE_HDMI_ARC, "", "arc");
        settle(0);
        assertThat(audio.route()).containsExactly(TYPE_HDMI_ARC);
        assertThat(sound.read().shown).isEqualTo(AUTO);
        assertThat(sound.read().routed).isEqualTo(ARC);
        audio.disconnect(bt);
        settle(0);
        assertThat(audio.route()).containsExactly(TYPE_HDMI_ARC);
    }

    @Test
    public void aChoicePlaysUntilItsOutputIsGoneAndAgainWhenItIsBack() {
        start();
        AudioDeviceInfo usb = audio.connect(TYPE_USB_DEVICE, "card=1", "DAC");
        choose(SPEAKER);
        assertThat(audio.route()).containsExactly(TYPE_BUILTIN_SPEAKER);
        choose(USB);
        assertThat(audio.route()).containsExactly(TYPE_USB_DEVICE);
        audio.disconnect(usb);
        settle(6_000);
        assertThat(audio.route()).containsExactly(TYPE_BUILTIN_SPEAKER);
        assertWithMessage("the row says what plays").that(sound.read().shown).isEqualTo(AUTO);
        assertWithMessage("the choice stays").that(sound.read().chosen).isEqualTo(USB);
        audio.connect(TYPE_USB_DEVICE, "card=1", "DAC");
        settle(0);
        assertThat(audio.route()).containsExactly(TYPE_USB_DEVICE);
        assertThat(sound.read().shown).isEqualTo(USB);
    }

    @Test
    public void aRefusedChoiceDoesNotStayMarked() {
        start();
        audio.connect(TYPE_USB_DEVICE, "card=1", "DAC");
        choose(SPEAKER);
        audio.refuses = true;
        choose(USB);
        assertWithMessage("on its way").that(sound.read().shown).isEqualTo(USB);
        settle(OutputRules.SETTLE_MS);
        assertThat(sound.read().routed).isEqualTo(SPEAKER);
        assertThat(sound.read().shown).isEqualTo(AUTO);
    }

    @Test
    public void anOutputThatIsNotOfferedIsNotStored() {
        start();
        assertThat(sound.chose(BT)).isFalse();
        assertThat(sound.chose("HDMI")).isFalse();
        assertThat(sound.chose(null)).isFalse();
        assertThat(stored().contains("kind")).isFalse();
    }

    @Test
    public void theChoiceOfTheLastRunIsAppliedAtTheStart() {
        stored().edit().putString("kind", USB).putString("addr", "card=2").commit();
        audio.connect(TYPE_USB_DEVICE, "card=1", "one");
        audio.connect(TYPE_USB_DEVICE, "card=2", "two");
        start();
        assertThat(audio.preferred.getAddress()).isEqualTo("card=2");
        assertThat(sound.read().row(USB).name).isEqualTo("two");
    }

    @Test
    public void whereNoBootSignalComesTheChoiceIsAppliedOnceMoreByTime() {
        unit.again = 30_000;
        start();
        audio.preferred = null;                                   // AudioService forgot it
        settle(30_000);
        assertThat(audio.preferred).isNotNull();
    }

    // ------------------------------------------------------------------ what must not play by itself
    @Test
    public void spdifIsNoMediaOutput_soTheVolumeKeysMoveTheRealOne() {
        assertWithMessage("Android's own rule").that(audio.route()).contains(TYPE_LINE_DIGITAL);
        start();
        audio.preferred = null;
        assertThat(audio.route()).containsExactly(TYPE_BUILTIN_SPEAKER);
    }

    @Test
    public void theOpticalJackPlaysOnlyAsTheChoice() {
        model(ChipTable.parse("out 6 xgimi_pcm_volume - 1"), MediaPath.NONE);
        cec.soundbar = false;
        start();
        assertThat(rows()).containsExactly(AUTO, SPEAKER, OPTICAL).inOrder();
        assertThat(audio.route()).containsExactly(TYPE_BUILTIN_SPEAKER);
        choose(OPTICAL);
        assertThat(audio.route()).containsExactly(TYPE_LINE_DIGITAL);
        assertThat(sound.read().shown).isEqualTo(OPTICAL);
        assertThat(sound.read().formatShown).isTrue();
        choose(AUTO);
        assertThat(audio.route()).containsExactly(TYPE_BUILTIN_SPEAKER);
        assertThat(audio.aside).contains(TYPE_LINE_DIGITAL);
    }

    @Test
    public void aJackWithoutAPlugSensorIsConnectedOnceAndNeverRemoved() {
        unit.jack = Jack.MANUAL;
        start();
        assertThat(audio.plugs).containsExactly(TYPE_WIRED_HEADPHONES + "=1");
        assertWithMessage("Auto never takes it").that(audio.route()).containsExactly(TYPE_BUILTIN_SPEAKER);
        assertThat(rows()).contains(WIRED);
        choose(WIRED);
        assertThat(audio.route()).containsExactly(TYPE_WIRED_HEADPHONES);
        assertThat(audio.aside).doesNotContain(TYPE_WIRED_HEADPHONES);
        choose(SPEAKER);
        assertThat(audio.route()).containsExactly(TYPE_BUILTIN_SPEAKER);
        assertThat(audio.aside).contains(TYPE_WIRED_HEADPHONES);
        assertWithMessage("a removal pauses every player").that(audio.plugs).hasSize(1);
    }

    @Test
    public void aJackTheProjectorDoesNotHaveTakesNoSound() {
        unit.jack = Jack.NONE;
        start();
        audio.connect(TYPE_WIRED_HEADPHONES, "", "h2w");
        settle(0);
        assertThat(audio.route()).containsExactly(TYPE_BUILTIN_SPEAKER);
        assertThat(rows()).containsExactly(AUTO, SPEAKER, ARC).inOrder();
    }

    // ------------------------------------------------------------------ the soundbar
    @Test
    public void theSoundbarIsAskedBackAlsoWhileSystemAudioIsOn() {
        audio.connect(TYPE_HDMI_ARC, "", "arc");
        start();
        choose(ARC);
        assertThat(cec.changes).containsExactly("system audio true");
        assertThat(audio.route()).containsExactly(TYPE_HDMI_ARC);
    }

    @Test
    public void theVolumeKeysStayAtTheProjectorWhileItPlaysItself() throws Exception {
        audio.connect(TYPE_HDMI_ARC, "", "arc");
        start();
        choose(SPEAKER);
        assertWithMessage("System Audio and ARC stay").that(cec.changes).containsExactly(FakeCec.VOLUME + "=0");
        cec.setVolume(1);
        settle(0);
        assertWithMessage("somebody turned it on").that(cec.settings.get(FakeCec.VOLUME)).isEqualTo(0);
        choose(ARC);
        assertWithMessage("the soundbar's switch is on").that(cec.settings.get(FakeCec.VOLUME)).isEqualTo(1);
        cec.settings.put(FakeCec.SWITCH, 0);
        cec.changes.clear();
        choose(AUTO);
        assertWithMessage("the switch is off: nothing is asked").that(cec.changes).containsExactly(FakeCec.VOLUME + "=0");
    }

    @Test
    public void cecIsCheckedOnceAfterTheStartAndNotWhenArcComes() {
        stored().edit().putString("kind", SPEAKER).commit();
        start();
        audio.connect(TYPE_HDMI_ARC, "", "arc");
        settle(9_000);
        assertWithMessage("the window where the framework brings ARC up").that(cec.changes).isEmpty();
        settle(1_000);
        assertThat(cec.changes).containsExactly(FakeCec.VOLUME + "=0");
        cec.settings.put(FakeCec.VOLUME, 1);                      // unheard, to see a second check
        settle(60_000);
        assertThat(cec.changes).hasSize(1);
    }

    @Test
    public void theSoundbarKeepsItsRowWhileArcIsAway() {
        cec.soundbar = false;
        start();
        assertThat(rows()).containsExactly(AUTO, SPEAKER).inOrder();
        AudioDeviceInfo arc = audio.connect(TYPE_HDMI_ARC, "", "arc");
        settle(0);
        audio.disconnect(arc);
        settle(0);
        assertThat(rows()).containsExactly(AUTO, SPEAKER, ARC).inOrder();
        choose(ARC);
        assertWithMessage("asked, ARC is four seconds away").that(sound.read().shown).isEqualTo(ARC);
        settle(4_000);
        audio.connect(TYPE_HDMI_ARC, "", "arc");
        settle(4_000);
        assertThat(sound.read().shown).isEqualTo(ARC);
        assertThat(audio.route()).containsExactly(TYPE_HDMI_ARC);
    }

    @Test
    public void withoutACecServiceTheChoiceStillWorks() {
        shadowOf(app).setSystemService(Context.HDMI_CONTROL_SERVICE, null);
        start();
        audio.connect(TYPE_USB_DEVICE, "card=1", "DAC");
        choose(USB);
        settle(20_000);
        assertThat(audio.route()).containsExactly(TYPE_USB_DEVICE);
    }

    // ------------------------------------------------------------------ the audio format
    @Test
    public void neverChosenIsPcm_andItGoesOutWhenTheSystemHasStarted() {
        start();
        assertThat(formats()).isEmpty();
        sound.booted();
        settle(0);
        assertThat(formats()).containsExactly("pcm");
    }

    @Test
    public void theFormatStoredByAnOlderLumenIsRead_andTheNewSpellingWritten() {
        stored().edit().putString("digital_format", "PASSTHROUGH").commit();
        start();
        assertThat(sound.read().format).isEqualTo("bypass");
        sound.booted();
        settle(0);
        assertThat(sound.choseFormat("auto")).isTrue();
        settle(0);
        assertThat(formats()).containsExactly("bypass", "auto").inOrder();
        assertThat(stored().getString("digital_format", null)).isEqualTo("auto");
        assertWithMessage("no format").that(sound.choseFormat("AUTO")).isFalse();
    }

    @Test
    public void arcGetsTheFormatOnceWhenItComesBackUnderTheSound() {
        start();
        model(null, MediaPath.ARC);
        AudioDeviceInfo arc = audio.connect(TYPE_HDMI_ARC, "", "arc");
        settle(0);
        audio.connect(TYPE_USB_DEVICE, "card=1", "DAC");
        settle(0);
        assertThat(formats()).containsExactly("pcm");
        audio.disconnect(arc);
        audio.connect(TYPE_HDMI_ARC, "", "arc");
        settle(0);
        assertThat(formats()).containsExactly("pcm", "pcm");
    }

    @Test
    public void aProjectorThatDoesNotTakeTheFormatGetsNone() {
        unit.digital = false;
        audio.connect(TYPE_HDMI_ARC, "", "arc");
        start();
        model(null, MediaPath.ARC);
        sound.booted();
        assertThat(sound.choseFormat("bypass")).isFalse();
        settle(0);
        assertThat(formats()).isEmpty();
        assertThat(sound.read().format).isNull();
        assertThat(sound.read().formatShown).isFalse();
    }
}
