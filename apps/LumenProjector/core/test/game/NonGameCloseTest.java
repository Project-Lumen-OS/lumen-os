// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

/**
 * NonGameClose against the stock xhplayer close (dealGameModeChange, TV_ALLM_STATUS "status:0", TV_ALLM_SW_STATUS_CHANGE):
 * only type Auto with the state on; with the ALLM switch the input's ALLM decides, without it the game device check.
 */
public final class NonGameCloseTest {
    private static int fails, checks;

    private static void ok(String what, boolean cond) {
        checks++;
        if (!cond) {
            fails++;
            System.out.println("FAIL " + what);
        }
    }

    /** A vendor that records its calls. */
    private static final class Fake implements NonGameClose.Vendor {
        final int option;
        final int[] prop;
        final boolean sw, allm;
        String calls = "";

        Fake(int option, int[] prop, boolean sw, boolean allm) {
            this.option = option;
            this.prop = prop;
            this.sw = sw;
            this.allm = allm;
        }

        @Override public int option() { calls += "option "; return option; }
        @Override public int[] prop() { calls += "prop "; return prop; }
        @Override public boolean allmSwitch() { calls += "switch "; return sw; }
        @Override public boolean allm(int port) { calls += "allm(" + port + ") "; return allm; }
        @Override public boolean close() { calls += "close "; return true; }
    }

    private static String check(Fake f, int port, Boolean gameDevice) {
        try {
            return NonGameClose.check(f, port, gameDevice);
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    public static void main(String[] a) {
        int[] autoOn = {0, 1, 0};        // state 0 (on), type 1 (Auto), option 0
        int[] autoOff = {1, 1, 0};       // Auto, game mode not running
        int[] manualOn = {0, 0, 0};      // the Game mode row on On
        int[] manualOff = {1, 0, 0};     // the Game mode row on Off

        // ALLM switch on: the input's ALLM decides, the device name does not
        ok("Auto on, switch on, no ALLM: close", NonGameClose.closes(autoOn, 0, true, false, false));
        ok("Auto on, switch on, no ALLM, a console by name: still close (stock tests ALLM only)",
                NonGameClose.closes(autoOn, 0, true, false, true));
        ok("Auto on, switch on, ALLM: keep", !NonGameClose.closes(autoOn, 0, true, true, false));
        // ALLM switch off: the game device check decides
        ok("Auto on, switch off, not a game device: close", NonGameClose.closes(autoOn, 0, false, false, false));
        ok("Auto on, switch off, a game device: keep", !NonGameClose.closes(autoOn, 0, false, false, true));
        ok("Auto on, switch off, ALLM read true but switch off, not a game device: close",
                NonGameClose.closes(autoOn, 0, false, true, false));
        // only Auto with the state on
        ok("Auto, state off: nothing", !NonGameClose.closes(autoOff, 0, true, false, false));
        ok("On (manual): never closed", !NonGameClose.closes(manualOn, 0, true, false, false)
                && !NonGameClose.closes(manualOn, 0, false, false, false));
        ok("Off (manual): nothing", !NonGameClose.closes(manualOff, 0, false, false, false));
        // a reply that does not fit is never acted on
        ok("55 option differs from 647: nothing", !NonGameClose.closes(new int[] {0, 1, 2}, 0, true, false, false));
        ok("55 option equal to 647 (top speed): close", NonGameClose.closes(new int[] {0, 1, 3}, 3, true, false, false));
        ok("55 null: nothing", !NonGameClose.closes(null, 0, true, false, false));
        ok("55 short: nothing", !NonGameClose.closes(new int[] {0, 1}, 0, true, false, false));
        ok("55 type 2: nothing", !NonGameClose.closes(new int[] {0, 2, 0}, 0, true, false, false));
        ok("55 state 2: nothing", !NonGameClose.closes(new int[] {2, 1, 0}, 0, true, false, false));
        // the windows: after the last CEC re-poll (+6 s) and the ALLM hold
        ok("the check waits for the CEC and ALLM windows", NonGameClose.AFTER_MS == 7_000);
        ok("the log line", NonGameClose.describe(autoOn, 0, true, false, false)
                .equals("prop={0,1,0} option=0 ALLM switch on, ALLM off, game device false"));

        // check(): the calls of one check against a fake vendor, in the stock order
        Fake f = new Fake(0, autoOn, true, false);
        String line = check(f, 2, false);
        ok("switch on, no ALLM: the reads in order, then the close", f.calls.equals("option prop switch allm(2) close "));
        ok("its log line", line.equals("game mode closed as stock -> true: prop={0,1,0} option=0 ALLM switch on, ALLM off,"
                + " game device false"));
        f = new Fake(0, autoOn, true, true);
        ok("switch on, ALLM: kept, no close", check(f, 1, false).startsWith("kept: ") && !f.calls.contains("close"));
        f = new Fake(0, autoOn, false, true);
        check(f, 1, true);
        ok("switch off: the input's ALLM is never read (stock reads it only with the switch on)",
                f.calls.equals("option prop switch "));
        f = new Fake(0, autoOn, false, false);
        ok("switch off, not a game device: close", check(f, 1, false).startsWith("game mode closed as stock")
                && f.calls.endsWith("close "));
        f = new Fake(0, autoOn, false, false);
        ok("switch off, the CEC list unreadable: kept", check(f, 1, null).startsWith("kept (the CEC device list is unreadable)")
                && !f.calls.contains("close"));
        f = new Fake(0, autoOn, true, false);
        ok("switch on, the CEC list unreadable: the ALLM decides, close", check(f, 1, null).startsWith("game mode closed")
                && f.calls.endsWith("close "));
        f = new Fake(-1, autoOn, true, false);
        ok("option unreadable: nothing more read, nothing sent", check(f, 1, false).equals("option unreadable, nothing sent")
                && f.calls.equals("option "));
        f = new Fake(0, manualOn, true, false);
        ok("On (manual): kept, no close", check(f, 1, false).startsWith("kept: ") && !f.calls.contains("close"));

        System.out.println("NonGameCloseTest: " + (checks - fails) + " passed, " + fails + " failed");
        if (fails > 0) System.exit(1);
    }
}
