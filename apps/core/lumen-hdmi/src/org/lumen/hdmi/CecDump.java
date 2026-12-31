// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.hdmi;

import org.lumen.system.ServiceDump;

/**
 * The text of {@code dumpsys hdmi_control}: the framework's CEC state and its message history, the one
 * place a received CEC message is visible to an app on Android 14 (CecLog parses it). Lumen Core's capability cec reads it
 * when a module asks, never on a timer of its own. Call it off the main thread.
 */
public final class CecDump {
    private CecDump() {}

    /** The dump's text, null when it fails or takes too long. */
    public static String read() { return ServiceDump.read("hdmi_control"); }
}
