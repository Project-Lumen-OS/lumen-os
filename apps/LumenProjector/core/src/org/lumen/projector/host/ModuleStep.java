// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.host;

import android.util.Log;

/** One part of the projector app that starts with it, or hears of the display. A part that fails is logged and stops no other one. */
public final class ModuleStep {
    private static final String TAG = "LumenProjector";

    /** What the part does. */
    public interface Body { void run() throws Throwable; }

    public final String name;
    private final Body body;

    private ModuleStep(String name, Body body) {
        this.name = name;
        this.body = body;
    }

    public static ModuleStep of(String name, Body body) { return new ModuleStep(name, body); }

    public void run() { run(name, body); }

    /** {@code body} now, as a step of its own. */
    public static void run(String name, Body body) {
        try {
            body.run();
        } catch (Throwable t) {
            Log.e(TAG, name, t);
        }
    }
}
