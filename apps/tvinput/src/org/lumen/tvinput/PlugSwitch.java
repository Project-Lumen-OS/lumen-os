// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tvinput;

/**
 * The automatic switch to a newly plugged HDMI source while an HDMI picture is on screen, as the stock XRMService of
 * every XGIMI family decides it (SignalChangeReceiver.onSignalIn: MiddleWareUtils.isAppOnForeground(the HDMI player)
 * = no switch tip and no switch; Z9X V6.15.62 :169-215 (:207), HB G0148 :176-222, X50 1.3.38 :175-221 (:213)). A
 * console plugged into HDMI 2 while HDMI 1 is watched does not take the screen; from the home screen it does.
 *
 * <p>Plain Java (host-tested); HdmiWatcher passes the input the viewer shows (PassthroughActivity.sShowingInputId).
 */
final class PlugSwitch {
    private PlugSwitch() {}

    /** Null when the plug of {@code inputId} may switch, else why not. {@code showing}: the input on screen or null. */
    static String skipReason(String inputId, String showing) {
        if (showing == null) return null;
        if (showing.equals(inputId)) return "already showing " + inputId;
        return "an HDMI input is on screen (" + showing + "), stock switches only from outside the HDMI player";
    }
}
