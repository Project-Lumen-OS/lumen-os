// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.audio;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import android.app.Application;
import android.media.AudioManager;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/** The sink of the vendor's audio HAL after the switches of the device logs (HB rig, November 2026): a late end never lands after a newer one. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = FakeAudio.class)
public final class HalSinkTest {
    private int route;
    private AudioManager am;
    private FakeAudio audio;

    @Before
    public void theRoute() {
        Application app = RuntimeEnvironment.getApplication();
        am = app.getSystemService(AudioManager.class);
        audio = FakeAudio.of(app);
        HalSink.routeFrom(() -> route);
    }

    @After
    public void unknownRoute() { HalSink.routeFrom(() -> SinkOrder.ROUTE_UNKNOWN); }

    private int decide(int path) {
        route = path;
        return HalSink.ticket();
    }

    private boolean end(int ticket, int path) { return HalSink.end(am, ticket, path, path, "test"); }

    /** The path the HAL plays on: its last switch_end. */
    private String sink() {
        String last = null;
        for (String s : audio.hal) if (s.startsWith(HalSink.END)) last = s.substring(HalSink.END.length());
        return last;
    }

    @Test
    public void theSpeakerEndThatCameAfterBluetooth() {                         // 14 November, 17:49:21
        int speaker = decide(MediaPath.SPEAKER), a2dp = decide(MediaPath.BT);
        assertThat(end(a2dp, MediaPath.BT)).isTrue();
        assertThat(end(speaker, MediaPath.SPEAKER)).isFalse();
        assertThat(audio.hal).containsExactly("xgimi_audiopath_switch_end=3");
    }

    @Test
    public void theSoundbarAfterAPassingSpeakerStep() {                         // 15 November, 15:02:54: the soundbar stayed silent
        for (boolean late : new boolean[] {false, true}) {
            assertThat(end(decide(MediaPath.BT), MediaPath.BT)).isTrue();
            int pass = decide(MediaPath.SPEAKER);
            if (!late) assertThat(end(pass, MediaPath.SPEAKER)).isTrue();
            int soundbar = decide(MediaPath.ARC);
            assertThat(end(soundbar, MediaPath.ARC)).isTrue();
            if (late) assertThat(end(pass, MediaPath.SPEAKER)).isFalse();
            assertWithMessage("speaker end late: " + late).that(sink()).isEqualTo("2");
        }
    }

    @Test
    public void everyLateStepBeforeTheSoundbarIsDropped() {
        int speaker = decide(MediaPath.SPEAKER), jack = decide(MediaPath.WIRED), arc = decide(MediaPath.ARC);
        assertThat(end(arc, MediaPath.ARC)).isTrue();
        assertThat(end(speaker, MediaPath.SPEAKER)).isFalse();
        assertThat(end(jack, MediaPath.WIRED)).isFalse();
        assertThat(sink()).isEqualTo("2");
    }

    @Test
    public void theSpeakerPairOnlyOnTheSpeakerRoute() {
        route = MediaPath.BT;
        assertThat(HalSink.startEnd(am, HalSink.ticket(), MediaPath.SPEAKER, MediaPath.SPEAKER, "test")).isFalse();
        assertThat(audio.hal).isEmpty();
        route = MediaPath.SPEAKER;
        assertThat(HalSink.startEnd(am, HalSink.ticket(), MediaPath.SPEAKER, MediaPath.SPEAKER, "test")).isTrue();
        assertThat(audio.hal).containsExactly("xgimi_audiopath_switch_start=0", "xgimi_audiopath_switch_end=0").inOrder();
    }
}
