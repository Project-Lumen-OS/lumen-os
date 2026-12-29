// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.chipvolume;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import android.app.Application;
import android.content.Intent;
import android.media.AudioDeviceAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioDeviceVolumeManager;
import android.media.AudioManager;
import android.media.VolumeInfo;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.testkit.AppProcess;
import org.lumen.testkit.FakeAudio;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.util.ReflectionHelpers;

/** What the audio HAL of the chip gets from the start of the app on (StockVolume). One test: the split lives as long as the process. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = {FakeAudio.class, StockVolumeTest.Volumes.class}, instrumentedPackages = AppProcess.OWN_CLASSES)
public final class StockVolumeTest {
    private static final int MAX = 100;
    /** AudioService's index of the music on each type of output. */
    private static final Map<Integer, Integer> INDEX = new HashMap<>();
    private static boolean muted;
    private static List<String> hal;

    @Implements(AudioDeviceVolumeManager.class)
    public static class Volumes {
        @Implementation
        protected void setDeviceAbsoluteVolumeBehavior(AudioDeviceAttributes d, VolumeInfo v, Executor e,
                AudioDeviceVolumeManager.OnAudioDeviceVolumeChangedListener l, boolean adjusts) {
            hal.add("Android at full on " + d.getType());
        }

        @Implementation
        protected VolumeInfo getDeviceVolume(VolumeInfo v, AudioDeviceAttributes d) {
            return new VolumeInfo.Builder(AudioManager.STREAM_MUSIC).setMinVolumeIndex(0).setMaxVolumeIndex(MAX).setVolumeIndex(INDEX.get(d.getType())).setMuted(muted).build();
        }
    }

    private final Application app = RuntimeEnvironment.getApplication();

    private static List<String> sent() {
        AppProcess.run(1_000, 100);
        List<String> out = new ArrayList<>(hal);
        hal.clear();
        return out;
    }

    private void volume(int type, int index) {
        INDEX.put(type, index);
        app.sendBroadcast(new Intent(StockVolume.ACTION_VOLUME).putExtra(StockVolume.EXTRA_STREAM, AudioManager.STREAM_MUSIC));
    }

    @Test
    public void theChipFollowsTheVolume() {
        FakeAudio audio = FakeAudio.of(app);
        hal = audio.hal;
        audio.connect(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, "", "speaker");
        INDEX.put(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, 16);
        INDEX.put(AudioDeviceInfo.TYPE_WIRED_HEADPHONES, 32);
        ReflectionHelpers.setStaticField(StockVolume.class, "sTable", ChipTable.parse("out 2 spk_volume - -\nout 4 headphone_volume - -"));
        StockVolume.install(app);
        assertWithMessage("a HAL that starts at full never plays with Android at full").that(sent())
                .containsExactly("spk_volume=16", "headphone_volume=32", "Android at full on 2", "Android at full on 4").inOrder();

        volume(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, 17);
        assertWithMessage("only what has changed").that(sent()).containsExactly("spk_volume=17");
        app.sendBroadcast(new Intent(StockVolume.ACTION_VOLUME).putExtra(StockVolume.EXTRA_STREAM, AudioManager.STREAM_ALARM));
        assertThat(sent()).isEmpty();
        muted = true;
        app.sendBroadcast(new Intent(StockVolume.ACTION_MUTE));
        assertThat(sent()).containsExactly("spk_volume=0", "headphone_volume=0");
        muted = false;
        app.sendBroadcast(new Intent(StockVolume.ACTION_MUTE));
        assertThat(sent()).containsExactly("spk_volume=17", "headphone_volume=32");

        StockVolume.onBootCompleted(app);
        assertWithMessage("the HAL may have been opened again since").that(sent()).containsExactly("spk_volume=17", "headphone_volume=32");
    }
}
