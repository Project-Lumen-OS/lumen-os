// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

import static com.google.common.truth.Truth.assertWithMessage;

import org.junit.jupiter.api.Test;

/**
 * AllmGame against the stock xhplayer start (TV_ALLM_STATUS 19, TV_ALLM_SW_STATUS_CHANGE 20 -> GameModeService "auto")
 * on a vendor model whose getters answer what the setters did. The model's game picture is the vendor's data, not
 * Lumen's: setGameModeState(0) loads picture mode 4 (Game), whose xgimipq.db tbl_PicMode_Setting row (1.3.38, every
 * MT9681 DB read) has u8memc 0 and u8gameMode 1; setGameModeState(1) loads the mode of the signal's key again (here
 * Cinema 2 with u8memc 2 on HDR10). Then NonGameClose closes on "status:0" as before.
 */
public final class AllmGameTest {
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

    private static final int A = AllmGame.EV_ALLM, S = AllmGame.EV_ALLM_SWITCH;

    // the user's case: HDR10 on Cinema, Auto, ALLM switch on, the console asks for ALLM
    @Test
    void theUserCase() {
        Model m = new Model();
        String r = check(m, A, "status:1", false);
        assertWithMessage("ALLM on, HDR10, Auto, switch on: game mode on (" + r + ")")
                .that(r.startsWith("on") && m.state == 0).isTrue();
        assertWithMessage("ALLM on: the type stays Auto (no 147)")
                .that(m.type == 1 && !m.calls.contains("147")).isTrue();
        assertWithMessage("ALLM on: the option read is sent again, then 146(0) (gmuiapi setGameModeOption)")
                .that(m.calls.endsWith("76(0) 146(0) ") && m.option == 0).isTrue();
        assertWithMessage("ALLM on: the vendor's game picture, motion compensation 0")
                .that(m.pictureMode == 4 && m.memc == 0).isTrue();
        assertWithMessage("ALLM on: no picture mode or MEMC write by Lumen")
                .that(!m.calls.contains("picture") && !m.calls.contains("memc")).isTrue();
    }

    // the source leaves ALLM: NonGameClose closes, the type stays Auto, the vendor loads the key's mode again
    @Test
    void theSourceLeavesAllm() throws Exception {
        Model m = new Model();
        check(m, A, "status:1", false);
        String c = NonGameClose.check(m, 1, null);
        assertWithMessage("ALLM off: game mode closed (" + c + ")")
                .that(c.startsWith("game mode closed") && m.state == 1 && m.type == 1).isTrue();
        assertWithMessage("ALLM off: the HDR10 key's picture is back").that(m.pictureMode == 2 && m.memc == 2).isTrue();
        assertWithMessage("ALLM off: no start on status:0 with the switch on")
                .that(!check(m, A, "status:0", true).startsWith("on")).isTrue();
    }

    // the start rules, one by one
    @Test
    void theStartRules() {
        Model m = new Model();
        m.sw = false;
        assertWithMessage("status:1, switch off: kept")
                .that(!check(m, A, "status:1", true).startsWith("on") && m.state == 1).isTrue();
        assertWithMessage("status:0, switch off, a game device: on")
                .that(check(m, A, "status:0", true).startsWith("on")).isTrue();
        m = new Model();
        m.sw = false;
        assertWithMessage("status:0, switch off, not a game device: kept")
                .that(!check(m, A, "status:0", false).startsWith("on")).isTrue();
        assertWithMessage("status:0, switch off, CEC list unreadable: kept")
                .that(!check(m, A, "status:0", null).startsWith("on")).isTrue();
        m = new Model();
        m.allm = true;
        assertWithMessage("sw:1, the input sends ALLM: on")
                .that(check(m, S, "sw:1", false).startsWith("on") && m.state == 0).isTrue();
        m = new Model();
        assertWithMessage("sw:1, no ALLM from the input: kept")
                .that(!check(m, S, "sw:1", true).startsWith("on")).isTrue();
        assertWithMessage("sw:0, a game device: on").that(check(m, S, "sw:0", true).startsWith("on")).isTrue();
        m = new Model();
        assertWithMessage("sw:0, not a game device: kept").that(!check(m, S, "sw:0", false).startsWith("on")).isTrue();
        assertWithMessage("sw:0, CEC list unreadable: kept")
                .that(!check(m, S, "sw:0", null).startsWith("on") && m.state == 1).isTrue();
    }

    // stock's own guards and Lumen's Auto guard
    @Test
    void stockOwnGuardsAndLumenAutoGuard() {
        Model m = new Model();
        m.type = 0;
        assertWithMessage("type On / Off (manual): never started, nothing sent")
                .that(!check(m, A, "status:1", true).startsWith("on")
                && !m.calls.contains("76(")).isTrue();
        m = new Model();
        m.type = 0;
        assertWithMessage("manual type, sw:0, a game device: kept (Lumen's Auto guard)")
                .that(!check(m, S, "sw:0", true).startsWith("on")).isTrue();
        m = new Model();
        m.state = 0;
        assertWithMessage("game mode runs already: nothing sent")
                .that(!check(m, A, "status:1", true).startsWith("on") && !m.calls.contains("76(")).isTrue();
        m = new Model();
        m.option = -1;
        assertWithMessage("option unreadable: nothing sent")
                .that(!check(m, A, "status:1", true).startsWith("on") && !m.calls.contains("148")).isTrue();
        Model odd = new Model() {
            @Override public int[] prop() { calls += "148 "; return new int[] {state, type, 3}; }
        };
        assertWithMessage("148 option != 77: does not fit, nothing sent")
                .that(!check(odd, A, "status:1", true).startsWith("on")
                && !odd.calls.contains("76(")).isTrue();
        m = new Model();
        assertWithMessage("another event: nothing read")
                .that(check(m, 5, "picturemode:2", true).startsWith("kept") && m.calls.isEmpty()).isTrue();
        assertWithMessage("19 without a status: nothing read")
                .that(check(m, A, "x", true).startsWith("kept") && m.calls.isEmpty()).isTrue();
    }

    // when the game picture is sent again (stock afterGameModeApi 200 ms later)
    @Test
    void whenTheGamePictureIsSentAgain() {
        assertWithMessage("re-send after a game mode event").that(AllmGame.reasserts(16, "1,0,0")).isTrue();
        assertWithMessage("re-send after an HDR type change").that(AllmGame.reasserts(13, "Hdrtype:1")).isTrue();
        assertWithMessage("re-send after a stable signal").that(AllmGame.reasserts(0, "status:3")).isTrue();
        assertWithMessage("no re-send when the signal is lost")
                .that(!AllmGame.reasserts(0, "status:1") && !AllmGame.reasserts(0, "status:2")).isTrue();
        assertWithMessage("no re-send on a picture mode event (the re-send's own echo)")
                .that(!AllmGame.reasserts(5, "picturemode:4")).isTrue();
        assertWithMessage("200 ms as stock afterGameModeApi").that(AllmGame.AFTER_MS == 200).isTrue();
        assertWithMessage("19 / 20 start, 16 does not")
                .that(AllmGame.starts(19, "status:1") && AllmGame.starts(20, "sw:0")
                && !AllmGame.starts(16, "1,0,0")).isTrue();
    }
}
