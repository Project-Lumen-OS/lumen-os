// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import org.lumen.hdmi.InputWindow;
import org.robolectric.util.ReflectionHelpers;

/** The video window of a gmpf projector in a test: two ports, the HDMI app shows none, so the vendor's own answer counts. */
final class TestWindow implements InputWindow.Host {
    private static final int PORTS = 2;

    private TestWindow() {}

    static void open() {
        close();
        InputWindow.get().install(new TestWindow());
    }

    static void close() { ReflectionHelpers.setField(InputWindow.get(), "host", null); }

    @Override public int sourceOf(int port) { return port <= PORTS ? port : -1; }

    @Override public void run(InputWindow.Job job, long ms) {}

    @Override public void onConnect(Runnable r) {}

    @Override public int[] shown() { return new int[0]; }

    @Override public boolean standby() { return false; }

    @Override public void log(String line, boolean problem) {}
}
