// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.signal;

import android.app.Application;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

import org.lumen.hdmi.InputWindow;
import org.robolectric.util.ReflectionHelpers;

/** The signal panel of the app on a projector whose HDMI 1 and 2 are the receiver's ports 0 and 1. The image's bridge only counts here. */
public final class ReceiverLooks {
    /** The ports that the bridge heard nothing comes on, in the order of its looks. */
    public final List<Integer> ports = new ArrayList<>();

    public ReceiverLooks(Application app) {
        SignalHost host = new SignalHost(app);
        SignalReader reader = new SignalReader() {
            @Override public Set<SignalItem> items() { return Set.of(SignalItem.HDMI_INFO); }

            @Override public int hdmiPort() { return InputWindow.get().session(); }

            @Override public void read(List<SignalItem> items, int port, Consumer<SignalValues> cb) { }
        };
        use(new SignalState(reader, "hdmi_info\tx\tn\nhdmi_format\tbridge ports=1:0,2:1\tn\n", (silent, cb) -> {
            if (silent != ReceiverReport.NO_PORT) ports.add(silent);
            host.post(() -> cb.accept(ReceiverReport.Answer.NONE));
        }, host));
    }

    /** The next test has a panel of its own. */
    public static void gone() { use(null); }

    private static void use(SignalState s) { ReflectionHelpers.setStaticField(SignalPanel.class, "sState", s); }
}
