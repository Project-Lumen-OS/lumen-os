// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.modules;

import static com.google.common.truth.Truth.assertThat;

import android.os.Handler;
import android.os.HandlerThread;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.core.HdmiAudioCap;
import org.lumen.testkit.AppProcess;
import org.robolectric.RobolectricTestRunner;

/**
 * An input whose EDID has changed reads it again when it comes on screen. That relink takes the picture away for a second, so it waits until the user has
 * stayed on the input, and comes once.
 */
@RunWith(RobolectricTestRunner.class)
public final class EarcPcmTest {
    private final HandlerThread thread = new HandlerThread("bridge");
    private final List<Integer> read = new ArrayList<>();
    private EarcPcm.Watch watch;

    @After public void over() { thread.quit(); }

    private void start() {
        thread.start();
        Handler h = new Handler(thread.getLooper());
        HdmiAudioCap cap = new HdmiAudioCap(new HdmiAudioCap.Unit() {
            @Override public boolean earcLinked() { return false; }
            @Override public Map<String, byte[]> stock() { return Map.of(); }
            @Override public boolean bind(Map<String, byte[]> files) { return true; }
            @Override public boolean unbind() { return true; }
            @Override public Boolean unbindLeft() { return true; }
            @Override public int shownPort() { return 0; }
            @Override public boolean reload(int port, String why) { return read.add(port); }
            @Override public String route() { return "dsp"; }
        }, h::postDelayed);
        cap.startup();                  // an earlier run of the app: each of them holds another EDID than the stock one
        watch = new EarcPcm.Watch(h, cap);
    }

    @Test public void anInputReadsItsEdidOnceItHasStayedOnScreen() {
        start();
        watch.onPort(1);
        AppProcess.run(2_000, 100);
        watch.onPort(2);                // only passed through the first one
        AppProcess.run(EarcPcm.SETTLE_MS - 200, 100);
        watch.onPort(2);                // the window says it after every decision
        assertThat(read).isEmpty();
        AppProcess.run(400, 100);
        assertThat(read).containsExactly(2);
        watch.onPort(0);
        AppProcess.run(10_000, 500);
        watch.onPort(2);
        AppProcess.run(10_000, 500);
        assertThat(read).containsExactly(2);
        watch.onPort(3);
        AppProcess.run(10_000, 500);
        assertThat(read).containsExactly(2, 3).inOrder();
    }
}
