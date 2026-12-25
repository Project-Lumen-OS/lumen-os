// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.cec;

import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.os.PowerManager;

import java.util.ArrayList;
import java.util.List;

import org.junit.Before;
import org.junit.runner.RunWith;
import org.lumen.cec.CecWakeFlag;
import org.lumen.projector.R;
import org.lumen.projector.Ui;
import org.lumen.testkit.AppProcess;
import org.lumen.testkit.FakeCec;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowApplication;
import org.robolectric.shadows.ShadowPowerManager;

/** The process of a projector app in virtual time, over the HDMI-CEC service of Android and a vendor that the test plays. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = {NamedResources.class, NoVirtualDevices.class}, instrumentedPackages = AppProcess.OWN_CLASSES)
public abstract class CecSession {
    private static final AppProcess PROCESS = new AppProcess(CecVendorWake.class, HdmiWake.class, Ui.class);

    /** The vendor's wake flag. */
    static final class Vendor implements CecWakeFlag.Vendor {
        boolean flag, up = true;
        Integer source;
        final List<Boolean> writes = new ArrayList<>();

        @Override public boolean read() throws Exception {
            if (!up) throw new Exception("HAL not connected");
            return flag;
        }

        @Override public void write(boolean on) throws Exception {
            if (!up) throw new Exception("HAL not connected");
            flag = on;
            writes.add(on);
        }

        @Override public Integer wakeSource() throws Exception {
            if (!up) throw new Exception("HAL not connected");
            return source;
        }
    }

    final Vendor vendor = new Vendor();
    Application app;
    FakeCec cec;

    @Before public final void projector() {
        NamedResources.use(R.class);
        app = RuntimeEnvironment.getApplication();
        cec = new FakeCec(app);
        screen(true);
        process();
    }

    /** The app's process starts, also a second time: nothing is left of the one before but its preferences. */
    final void process() {
        for (ShadowApplication.Wrapper w : new ArrayList<>(shadowOf(app).getRegisteredReceivers())) app.unregisterReceiver(w.broadcastReceiver);
        PROCESS.end();
    }

    final void start(CecVendorWake.Writer writer) {
        process();
        CecVendorWake.install(app, vendor, writer, 0, null);
        AppProcess.settle();
    }

    final void screen(boolean on) { ((ShadowPowerManager) shadowOf(app.getSystemService(PowerManager.class))).turnScreenOn(on); }

    static void run(long ms) { AppProcess.run(ms, 100); }
}
