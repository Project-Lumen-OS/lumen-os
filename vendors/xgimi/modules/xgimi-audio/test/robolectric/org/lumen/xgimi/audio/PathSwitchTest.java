// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.xgimi.audio;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.Context;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.Handler;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.chipvolume.ChipTable;
import org.lumen.chipvolume.StockVolume;
import org.lumen.testkit.FakeAudio;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemProperties;
import org.robolectric.util.ReflectionHelpers;

/**
 * The stock switch of the vendor's audio path (libxgimiaudiopolicy threadInit): what the HAL and the vendor get, and in which
 * order. One test: PathSwitch lives as long as the process.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = FakeAudio.class)
public final class PathSwitchTest {
    private FakeAudio audio;
    /** What the vendor holds. */
    private int held = MediaPath.SPEAKER;
    private Runnable connected;

    private final VendorAudio vendor = new VendorAudio() {
        @Override public boolean post(String what, VendorCall call, Runnable onSkipped) {
            try {
                call.run(new VendorOutput() {
                    @Override public void select(int path) {
                        audio.hal.add("59(" + path + ")");
                        held = path;
                    }

                    @Override public int read() { return held; }
                });
            } catch (Exception e) {
                throw new AssertionError(e);
            }
            return true;
        }

        @Override public boolean ready() { return true; }

        @Override public void onConnected(Runnable r) { connected = r; }

        @Override public void registerDevices(Context app, AudioDeviceCallback cb, Handler h) {
            app.getSystemService(AudioManager.class).registerAudioDeviceCallback(cb, h);
        }
    };

    private void after(long ms) {
        Handler h = ReflectionHelpers.getStaticField(PathSwitch.class, "sH");
        shadowOf(h.getLooper()).idleFor(Duration.ofMillis(ms));
    }

    /** What went out since the last look, each chip level without its value. */
    private List<String> sent() {
        List<String> out = new ArrayList<>();
        for (String s : audio.hal) out.add(s.contains("_volume=") ? s.substring(0, s.indexOf('=')) : s);
        audio.hal.clear();
        return out;
    }

    @Test
    public void theStockSwitch() {
        ShadowSystemProperties.override("sys.boot_completed", "1");
        ShadowSystemProperties.override("vender.xgimi.audio.ready", "1");
        ShadowSystemProperties.override("persist.bluetooth.disableabsvol", "true");
        Application app = RuntimeEnvironment.getApplication();
        audio = FakeAudio.of(app);
        ReflectionHelpers.setStaticField(StockVolume.class, "sTable", ChipTable.parse("out 2 spk_volume - 0\nout 8 bluetooth_volume 128 3\nout 10 - - 2\npath 0"));
        audio.connect(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, "", "speaker");
        PathSwitch.install(app, vendor);
        after(400);
        assertWithMessage("the vendor holds the path already: the level, the sink, no 59").that(sent())
                .containsAtLeast("spk_volume", "xgimi_audiopath_switch_end=0").inOrder();
        assertThat(PathSwitch.confirmed()).isEqualTo(MediaPath.SPEAKER);
        after(5_000);
        sent();

        AudioDeviceInfo bt = audio.connect(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, "AA:BB", "JBL");
        after(0);
        assertWithMessage("muted at once").that(sent()).containsExactly("xgimi_audiopath_switch_start=3", "59(100)").inOrder();
        after(300);
        assertWithMessage("the level before the sink opens").that(sent()).containsExactly("59(3)", "bluetooth_volume", "xgimi_audiopath_switch_end=3").inOrder();
        after(1_500);
        assertThat(PathSwitch.confirmed()).isEqualTo(MediaPath.BT);
        assertWithMessage("a speaker that comes back lost its sink in the HAL: once more, no vendor call").that(sent())
                .containsExactly("bluetooth_volume", "xgimi_audiopath_switch_end=3").inOrder();

        audio.disconnect(bt);
        audio.connect(AudioDeviceInfo.TYPE_HDMI_ARC, "", "arc");
        after(999);
        assertWithMessage("a digital output waits the stock second").that(sent()).doesNotContain("59(2)");
        after(1);
        assertThat(sent()).containsExactly("59(2)", "xgimi_audiopath_switch_end=2").inOrder();
        after(5_000);
        assertThat(PathSwitch.confirmed()).isEqualTo(MediaPath.ARC);

        held = MediaPath.SWITCHING;                                   // the vendor forgets its path in a standby
        PathSwitch.onScreenOn();
        after(3_000);
        assertWithMessage("reported again after a wake").that(sent()).containsExactly("59(2)", "xgimi_audiopath_switch_end=2").inOrder();
        after(5_000);
        assertThat(PathSwitch.confirmed()).isEqualTo(MediaPath.ARC);
    }
}
