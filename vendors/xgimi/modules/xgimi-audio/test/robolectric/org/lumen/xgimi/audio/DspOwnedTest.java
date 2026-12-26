// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.xgimi.audio;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import android.media.AudioDeviceAttributes;
import android.media.AudioDeviceVolumeManager;
import android.media.AudioManager;
import android.media.AudioSystem;
import android.media.VolumeInfo;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowAudioSystem;

/** Android plays at full scale where the vendor's chip sets the level (DspOwned). One test: it registers once in a process. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = {DspOwnedTest.Volumes.class, DspOwnedTest.Policy.class})
public final class DspOwnedTest {
    private static final List<String> OWNED = new ArrayList<>(), INDEX = new ArrayList<>();
    private static int refused;

    @Implements(AudioDeviceVolumeManager.class)
    public static class Volumes {
        @Implementation
        protected void setDeviceAbsoluteVolumeBehavior(AudioDeviceAttributes d, VolumeInfo v, Executor e,
                AudioDeviceVolumeManager.OnAudioDeviceVolumeChangedListener l, boolean adjusts) {
            if (d.getType() == refused) throw new IllegalStateException("AudioService is busy");
            OWNED.add(d.getType() + " stream " + v.getStreamType() + (adjusts ? " adjusts" : ""));
        }
    }

    @Implements(AudioSystem.class)
    public static class Policy extends ShadowAudioSystem {
        @Implementation
        protected static int setStreamVolumeIndexAS(int stream, int index, int device) {
            INDEX.add(stream + "=" + index + "@" + Integer.toHexString(device));
            return 0;
        }
    }

    @Test
    public void everyStreamAtTheMaximumAtOnce() {
        AudioManager am = RuntimeEnvironment.getApplication().getSystemService(AudioManager.class);
        am.adjustStreamVolume(AudioManager.STREAM_SYSTEM, AudioManager.ADJUST_MUTE, 0);
        DspOwned.apply(RuntimeEnvironment.getApplication(), new int[] {2, 8}, "test");
        assertWithMessage("music, the index goes on moving with the keys").that(OWNED).containsExactly("2 stream 3", "8 stream 3").inOrder();
        List<String> want = new ArrayList<>();
        for (String dev : new String[] {"2", "80"}) {
            for (int s = 0; s <= 10; s++) if (!am.isStreamMute(s)) want.add(s + "=" + am.getStreamMaxVolume(s) + "@" + dev);
        }
        assertWithMessage("clicks too, a muted stream stays as it is").that(INDEX).containsExactlyElementsIn(want).inOrder();
        assertThat(want).hasSize(20);
        refused = 3;
        DspOwned.apply(RuntimeEnvironment.getApplication(), new int[] {2, 8, 3}, "again");
        assertThat(OWNED).hasSize(2);
        refused = 0;
        DspOwned.apply(RuntimeEnvironment.getApplication(), new int[] {2, 8, 3}, "boot completed");
        assertWithMessage("only the one that was refused").that(OWNED).containsExactly("2 stream 3", "8 stream 3", "3 stream 3").inOrder();
    }
}
