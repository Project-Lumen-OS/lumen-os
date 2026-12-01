// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

/**
 * AllmGame against the stock xhplayer start (TV_ALLM_STATUS 19, TV_ALLM_SW_STATUS_CHANGE 20 -> GameModeService "auto")
 * on a vendor model whose getters answer what the setters did. The model's game picture is the vendor's data, not
 * Lumen's: setGameModeState(0) loads picture mode 4 (Game), whose xgimipq.db tbl_PicMode_Setting row (1.3.38, every
 * MT9681 DB read) has u8memc 0 and u8gameMode 1; setGameModeState(1) loads the mode of the signal's key again (here
 * Cinema 2 with u8memc 2 on HDR10). Then NonGameClose closes on "status:0" as before.
 */
public final class AllmGameTest {
    private static int fails, checks;

    private static void ok(String what, boolean cond) {
        checks++;
        if (!cond) {
            fails++;
            System.out.println("FAIL " + what);
        }
    }

    /** The vendor: game prop {state, type, option}, the ALLM switch and flag, the picture of the signal's key. */
    static class Model implements AllmGame.Vendor, NonGameClose.Vendor {
        int state = 1, type = 1, option = 0;
        boolean sw = true, allm;
        int hdr = 1;                     // getHdrType: HDR10
        int keyMode = 2, keyMemc = 2;    // the HDR10 key's own mode: Cinema with motion compensation
        int pictureMode = 2, memc = 2;
        String calls = "";

        @Override public int option() { calls += "77 "; return option; }
        @Override public int[] prop() { calls += "148 "; return new int[] {state, type, option}; }
        @Override public boolean allmSwitch() { calls += "130 "; return sw && type == 1; }   // vendor: false unless Auto
        @Override public boolean allm(int port) { calls += "131(" + port + ") "; return allm; }
        @Override public boolean on(int o) {
            calls += "76(" + o + ") 146(0) ";
            option = o;
            state = 0;
            pictureMode = 4;             // DispDispatchV4::_setGameModeState -> _setPictureMode(game)
            memc = 0;                    // tbl_PicMode_Setting picture mode 4: u8memc 0
            return true;
        }
        @Override public boolean close() {
            calls += "146(1) ";
            state = 1;
            pictureMode = keyMode;
            memc = keyMemc;
            return true;
        }
    }

    private static String check(Model m, int type, String msg, Boolean device) {
        try {
            return AllmGame.check(m, type, msg, 1, device);
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    public static void main(String[] a) throws Exception {
        final int A = AllmGame.EV_ALLM, S = AllmGame.EV_ALLM_SWITCH;

        // the user's case: HDR10 on Cinema, Auto, ALLM switch on, the console asks for ALLM
        Model m = new Model();
        String r = check(m, A, "status:1", false);
        ok("ALLM on, HDR10, Auto, switch on: game mode on (" + r + ")", r.startsWith("on") && m.state == 0);
        ok("ALLM on: the type stays Auto (no 147)", m.type == 1 && !m.calls.contains("147"));
        ok("ALLM on: the option read is sent again, then 146(0) (gmuiapi setGameModeOption)",
                m.calls.endsWith("76(0) 146(0) ") && m.option == 0);
        ok("ALLM on: the vendor's game picture, motion compensation 0", m.pictureMode == 4 && m.memc == 0);
        ok("ALLM on: no picture mode or MEMC write by Lumen", !m.calls.contains("picture") && !m.calls.contains("memc"));
        // the source leaves ALLM: NonGameClose closes, the type stays Auto, the vendor loads the key's mode again
        String c = NonGameClose.check(m, 1, null);
        ok("ALLM off: game mode closed (" + c + ")", c.startsWith("game mode closed") && m.state == 1 && m.type == 1);
        ok("ALLM off: the HDR10 key's picture is back", m.pictureMode == 2 && m.memc == 2);
        ok("ALLM off: no start on status:0 with the switch on", !check(m, A, "status:0", true).startsWith("on"));

        // the start rules, one by one
        m = new Model();
        m.sw = false;
        ok("status:1, switch off: kept", !check(m, A, "status:1", true).startsWith("on") && m.state == 1);
        ok("status:0, switch off, a game device: on", check(m, A, "status:0", true).startsWith("on"));
        m = new Model();
        m.sw = false;
        ok("status:0, switch off, not a game device: kept", !check(m, A, "status:0", false).startsWith("on"));
        ok("status:0, switch off, CEC list unreadable: kept", !check(m, A, "status:0", null).startsWith("on"));
        m = new Model();
        m.allm = true;
        ok("sw:1, the input sends ALLM: on", check(m, S, "sw:1", false).startsWith("on") && m.state == 0);
        m = new Model();
        ok("sw:1, no ALLM from the input: kept", !check(m, S, "sw:1", true).startsWith("on"));
        ok("sw:0, a game device: on", check(m, S, "sw:0", true).startsWith("on"));
        m = new Model();
        ok("sw:0, not a game device: kept", !check(m, S, "sw:0", false).startsWith("on"));
        ok("sw:0, CEC list unreadable: kept", !check(m, S, "sw:0", null).startsWith("on") && m.state == 1);

        // stock's own guards and Lumen's Auto guard
        m = new Model();
        m.type = 0;
        ok("type On / Off (manual): never started, nothing sent", !check(m, A, "status:1", true).startsWith("on")
                && !m.calls.contains("76("));
        m = new Model();
        m.type = 0;
        ok("manual type, sw:0, a game device: kept (Lumen's Auto guard)", !check(m, S, "sw:0", true).startsWith("on"));
        m = new Model();
        m.state = 0;
        ok("game mode runs already: nothing sent", !check(m, A, "status:1", true).startsWith("on") && !m.calls.contains("76("));
        m = new Model();
        m.option = -1;
        ok("option unreadable: nothing sent", !check(m, A, "status:1", true).startsWith("on") && !m.calls.contains("148"));
        Model odd = new Model() {
            @Override public int[] prop() { calls += "148 "; return new int[] {state, type, 3}; }
        };
        ok("148 option != 77: does not fit, nothing sent", !check(odd, A, "status:1", true).startsWith("on")
                && !odd.calls.contains("76("));
        m = new Model();
        ok("another event: nothing read", check(m, 5, "picturemode:2", true).startsWith("kept") && m.calls.isEmpty());
        ok("19 without a status: nothing read", check(m, A, "x", true).startsWith("kept") && m.calls.isEmpty());

        // when the game picture is sent again (stock afterGameModeApi 200 ms later)
        ok("re-send after a game mode event", AllmGame.reasserts(16, "1,0,0"));
        ok("re-send after an HDR type change", AllmGame.reasserts(13, "Hdrtype:1"));
        ok("re-send after a stable signal", AllmGame.reasserts(0, "status:3"));
        ok("no re-send when the signal is lost", !AllmGame.reasserts(0, "status:1") && !AllmGame.reasserts(0, "status:2"));
        ok("no re-send on a picture mode event (the re-send's own echo)", !AllmGame.reasserts(5, "picturemode:4"));
        ok("200 ms as stock afterGameModeApi", AllmGame.AFTER_MS == 200);
        ok("19 / 20 start, 16 does not", AllmGame.starts(19, "status:1") && AllmGame.starts(20, "sw:0")
                && !AllmGame.starts(16, "1,0,0"));

        System.out.println("AllmGameTest: " + (checks - fails) + " passed, " + fails + " failed");
        if (fails > 0) System.exit(1);
    }
}
