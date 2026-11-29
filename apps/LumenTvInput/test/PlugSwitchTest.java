// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tvinput;

/** PlugSwitch against the stock XRMService onSignalIn: no automatic switch while the HDMI player is in front. */
public final class PlugSwitchTest {
    private static int fails, checks;

    private static void ok(String what, boolean cond) {
        checks++;
        if (!cond) {
            fails++;
            System.out.println("FAIL " + what);
        }
    }

    public static void main(String[] a) {
        String h1 = "org.lumen.tvinput/.HdmiInputService/HW1";
        String h2 = "org.lumen.tvinput/.HdmiInputService/HW2";
        ok("home screen: the plug switches", PlugSwitch.skipReason(h2, null) == null);
        ok("HDMI 1 on screen: the plug of HDMI 2 does not switch", PlugSwitch.skipReason(h2, h1) != null);
        ok("the reason names the input on screen", String.valueOf(PlugSwitch.skipReason(h2, h1)).contains(h1));
        ok("the same input: no re-open", String.valueOf(PlugSwitch.skipReason(h1, h1)).startsWith("already showing"));
        ok("HDMI 2 on screen: the plug of HDMI 1 does not switch", PlugSwitch.skipReason(h1, h2) != null);
        System.out.println("PlugSwitchTest: " + (checks - fails) + " passed, " + fails + " failed");
        if (fails > 0) System.exit(1);
    }
}
