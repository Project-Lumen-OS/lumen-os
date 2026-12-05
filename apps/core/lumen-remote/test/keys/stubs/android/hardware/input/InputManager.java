// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.hardware.input;

import android.view.InputEvent;

import java.util.ArrayList;
import java.util.List;

/** Host stub: injectInputEvent (hidden API, INJECT_EVENTS) records what a projector action pressed. */
public class InputManager {
    public static final int INJECT_INPUT_EVENT_MODE_ASYNC = 0;
    /** Not Android: every injected event, and a failing injector. */
    public final List<InputEvent> injected = new ArrayList<>();
    public boolean fail;

    public boolean injectInputEvent(InputEvent e, int mode) {
        if (fail) throw new SecurityException("INJECT_EVENTS");
        injected.add(e);
        return true;
    }
}
