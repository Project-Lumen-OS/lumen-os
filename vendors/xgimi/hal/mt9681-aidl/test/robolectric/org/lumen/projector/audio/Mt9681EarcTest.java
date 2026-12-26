// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.audio;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import android.app.Application;
import android.media.AudioDeviceInfo;
import android.os.Handler;
import android.provider.Settings;

import java.util.ArrayList;
import java.util.List;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.audio.SoundOutput;
import org.lumen.projector.Mt9681Evening;
import org.lumen.projector.Mt9681Unit;
import org.lumen.projector.cec.EarcLink;
import org.lumen.projector.hal.FakeVendor;
import org.lumen.projector.hal.FakeVendor.Stock;
import org.lumen.projector.hal.VendorEvents;
import org.lumen.testkit.AppProcess;
import org.lumen.testkit.FakeAudio;
import org.lumen.testkit.WordParcel;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemProperties;
import org.robolectric.util.ReflectionHelpers;

/**
 * The eARC link of a soundbar on an MT9681 projector. With each change of the link the vendor starts its audio output anew, as PCM, so the
 * format that the user has chosen goes to the audio HAL once more. Without that a soundbar plays Dolby as stereo until the next choice.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = {FakeVendor.class, WordParcel.class, FakeAudio.class}, instrumentedPackages = AppProcess.OWN_CLASSES)
public final class Mt9681EarcTest {
    private static final String LINKED = "eARCstate:1", ENDED = "eARCstate:0";
    private static final int EARC = 11, ARC_ONLY = 1;

    private final Application app = RuntimeEnvironment.getApplication();
    private FakeAudio audio;

    @Before public void aSoundbarOnArc() {
        nobodyListens();
        ShadowSystemProperties.override("ro.boot.xgimi.modelname", "G0111");
        FakeVendor.start(Stock.X50_V1338);
        Mt9681Unit.newProcess();
        FakeVendor.answers("getEARCStatus", ARC_ONLY);
        audio = FakeAudio.of(app);
        audio.connect(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, "", "speaker");
        AudioDeviceInfo arc = audio.connect(AudioDeviceInfo.TYPE_HDMI_ARC, "", "arc");
        SoundOutput.install(app, new SoundOutput.Adapter() { });
        SoundOutput.chooseFormat("bypass");
        EarcLink.install(app);
        VendorEvents.install();
        AppProcess.settle();
        audio.hal.clear();
        this.arc = arc;
    }

    private AudioDeviceInfo arc;

    @After public void over() {
        nobodyListens();
        FakeVendor.gone();
    }

    /** The two that follow the link end. The threads of the app for its vendor stay, other tests go on with them. */
    private static void nobodyListens() {
        Handler link = ReflectionHelpers.getStaticField(EarcLink.class, "sH");
        if (link != null) link.getLooper().quit();
        Object sound = ReflectionHelpers.getStaticField(SoundOutput.class, "sOne");
        if (sound != null) ReflectionHelpers.<Handler>getField(sound, "h").getLooper().quit();
        for (String field : new String[] {"sH", "sApp"}) ReflectionHelpers.setStaticField(EarcLink.class, field, null);
        ReflectionHelpers.setStaticField(EarcLink.class, "sLastStatus", -1);
        ReflectionHelpers.setStaticField(EarcLink.class, "sOurs", false);
        ReflectionHelpers.setStaticField(SoundOutput.class, "sOne", null);
    }

    private List<String> formats(String event) {
        audio.hal.clear();
        EarcLink.onTvEvent(EARC, event);
        AppProcess.settle();
        List<String> out = new ArrayList<>(audio.hal);
        out.removeIf(p -> !p.startsWith("digital_output_format="));
        return out;
    }

    private int told() { return Settings.Global.getInt(app.getContentResolver(), "lumen_vendor_earc", -1); }

    @Test public void theFormatOfTheUserGoesOutAgainWithEachChangeOfTheLink() {
        assertThat(EarcLink.linked()).isFalse();
        assertThat(told()).isEqualTo(0);
        assertThat(Mt9681Evening.sentOf("getEARCStatus")).containsExactly("getEARCStatus");
        assertThat(formats(LINKED)).containsExactly("digital_output_format=bypass");
        assertThat(EarcLink.linked()).isTrue();
        assertThat(told()).isEqualTo(1);
        assertWithMessage("the vendor says it twice").that(formats(LINKED)).isEmpty();
        assertThat(formats(ENDED)).containsExactly("digital_output_format=bypass");
        assertThat(told()).isEqualTo(0);
        assertWithMessage("its event says it all, and nobody switches eARC").that(FakeVendor.asked()).isEmpty();
    }

    /** The copies of the EDID with multichannel PCM go with the link: without it the receiver gets a sound that it cannot play. */
    @Test public void whoeverListensHearsTheLinkComeAndGoOnce() {
        List<Boolean> heard = new ArrayList<>();
        EarcLink.listen(heard::add);
        assertThat(heard).isEmpty();
        for (String event : new String[] {LINKED, LINKED, ENDED, ENDED}) formats(event);
        assertThat(heard).containsExactly(true, false).inOrder();
        formats(LINKED);
        List<Boolean> late = new ArrayList<>();
        EarcLink.listen(late::add);
        assertThat(late).containsExactly(true);
    }

    @Test public void anotherEventIsNoneOfTheLink() {
        audio.hal.clear();
        EarcLink.onTvEvent(5, "picturemode:3");
        AppProcess.settle();
        assertThat(audio.hal).isEmpty();
        assertThat(EarcLink.linked()).isFalse();
    }

    /** Android takes the output away with plain ARC, and the soundbar would be silent. */
    @Test public void aLinkWithoutAnOutputOfAndroidGetsOne() {
        audio.disconnect(arc);
        AppProcess.settle();
        audio.plugs.clear();
        formats(LINKED);
        assertThat(audio.plugs).containsExactly(AudioDeviceInfo.TYPE_HDMI_ARC + "=1");
    }
}
