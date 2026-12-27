// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.remote;

import static com.google.common.truth.Truth.assertThat;

import android.app.Application;
import android.media.AudioDeviceInfo;

import java.util.List;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.testkit.FakeAudio;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/** When Android hears that the microphone of a JMGO remote is there, and when that it has gone. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = FakeAudio.class)
public final class JmgoRemoteMicTest {
    private static final int KEYBOARD = JmgoRemoteMic.id(0x046d, 0xc31c), CONTROLLER = JmgoRemoteMic.id(0x1d5a, 0xc081), OTHER_MAKER = JmgoRemoteMic.id(0x2b54, 0x1600);
    private static final String THERE = AudioDeviceInfo.TYPE_BUILTIN_MIC + "=1", GONE = AudioDeviceInfo.TYPE_BUILTIN_MIC + "=0";

    private final Application app = RuntimeEnvironment.getApplication();
    private final JmgoRemoteMic mic = new JmgoRemoteMic(app);

    /** What Android's sound service has heard since the last look. */
    private List<String> heard(Integer... connected) {
        FakeAudio audio = FakeAudio.of(app);
        audio.plugs.clear();
        mic.look(List.of(connected));
        return List.copyOf(audio.plugs);
    }

    @Test public void theInputComesAndGoesWithTheRemote() {
        assertThat(heard(KEYBOARD)).isEmpty();
        assertThat(heard(KEYBOARD, CONTROLLER)).containsExactly(THERE);
        assertThat(heard(CONTROLLER)).isEmpty();
        assertThat(heard(KEYBOARD)).containsExactly(GONE);
        assertThat(heard()).isEmpty();
    }

    /** The vendor reads each maker's remotes in another way, and learns by the address which one it is. */
    @Test public void aRemoteOfAnotherMakerIsAnotherInput() {
        heard(CONTROLLER);
        assertThat(heard(OTHER_MAKER)).containsExactly(GONE, THERE).inOrder();
    }
}
