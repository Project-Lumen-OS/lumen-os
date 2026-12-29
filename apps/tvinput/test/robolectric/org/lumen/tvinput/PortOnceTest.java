// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tvinput;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.os.Bundle;

import java.util.ArrayList;
import java.util.List;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.testkit.AppProcess;
import org.lumen.testkit.FakeInputs;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/** A socket of the projector is one port with its own state, however often the vendor's input service lists it. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = FakeInputs.Builder.class)
public final class PortOnceTest {
    private final Application app = RuntimeEnvironment.getApplication();
    private HdmiInputService service;
    private FakeInputs android;

    @Before public void aProjector() {
        shadowOf(app).grantPermissions(HdmiStateProvider.PERMISSION);
        service = Robolectric.buildService(HdmiInputService.class).get();
    }

    @After public void gone() {
        android.hardware.forEach(service::onHardwareRemoved);
        AppProcess.settle();
    }

    /** What the HDMI app says to every other app: "HDMI 2 is HW6: on". */
    private List<String> said(Integer... plugged) throws Exception {
        android.offer(service::onHardwareAdded, List.of(plugged));
        Bundle b = Robolectric.setupContentProvider(HdmiStateProvider.class, "org.lumen.tvinput.hdmistate").call("hdmi_state", null, null);
        List<String> out = new ArrayList<>();
        for (int port : b.getIntArray("port_ids")) {
            Bundle p = b.getBundle("port_" + port);
            String id = p.getString("input_id");
            out.add(p.getString("label") + " is " + id.substring(id.lastIndexOf('/') + 1) + ": " + p.getString("device_state"));
        }
        return out;
    }

    /** The JMGO N5S Ultra on its stock 1.1.31.16 (dumpsys tv_input): every source a second time for a second window. */
    @Test public void theSecondWindowIsNoPort() throws Exception {
        android = new FakeInputs(app, new int[][] {{5, 1}, {6, 2}, {16, 1}, {17, 2}});
        assertThat(said()).containsExactly("HDMI 1 is HW5: disconnected", "HDMI 2 is HW6: disconnected").inOrder();
        // Android lets the service go when nobody plays, and offers it everything again
        assertThat(said(2)).containsExactly("HDMI 1 is HW5: disconnected", "HDMI 2 is HW6: on").inOrder();
    }

    /** XGIMI: the number of the device is that of the port. */
    @Test public void aVendorThatListsEachPortOnce() throws Exception {
        android = new FakeInputs(app, new int[][] {{1, 1}, {2, 2}, {3, 3}});
        assertThat(said(1, 3)).containsExactly("HDMI 1 is HW1: on", "HDMI 2 is HW2: disconnected", "HDMI 3 is HW3: on").inOrder();
    }
}
