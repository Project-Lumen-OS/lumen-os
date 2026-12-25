// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tvinput;

import static com.google.common.truth.Truth.assertWithMessage;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * PlugTip against the stock XRMService automatic switch tip (HDMITipWindowManager + HDMITipView): 3 s tip then the
 * switch; Back (its UP, after its own DOWN) cancels into the 3 s cancel card; HOME / recent apps and a signal out
 * cancel; a newer plug replaces the tip; only Back is consumed. Virtual time.
 */
public final class PlugTipTest {
    private static final String h1 = "org.lumen.tvinput/.HdmiInputService/HW1", h2 = "org.lumen.tvinput/.HdmiInputService/HW2";
    private static final int back = PlugTip.KEYCODE_BACK, okKey = 23, up = 19, volUp = 24;

    /** The screen and the clock of the tip. */
    static final class Fake implements PlugTip.Out {
        final List<String> ev = new ArrayList<>();
        long now, due = -1;
        String screen = "none";

        @Override public void tip(String name) { screen = "tip " + name; ev.add("tip " + name); }
        @Override public void cancelled() { screen = "cancelled"; ev.add("cancelled"); }
        @Override public void hide() { screen = "none"; ev.add("hide"); }
        @Override public void post(long ms) { due = now + ms; }
        @Override public void unpost() { due = -1; }
        @Override public void switchTo(String inputId) { ev.add("switch " + inputId); }
        @Override public void log(String line) { }

        /** Advances the clock to {@code t}, firing the timer when it is due. */
        void at(PlugTip p, long t) {
            while (due >= 0 && due <= t) {
                now = due;
                due = -1;
                p.onTimer();
            }
            now = t;
        }

        boolean switched() {
            for (String e : ev) if (e.startsWith("switch")) return true;
            return false;
        }
    }

    @Test
    void theTipAndTheSwitch() {
        // the plain case: tip, 3 s, switch
        Fake f = new Fake();
        PlugTip p = new PlugTip(f);
        p.show(h1, "HDMI 1");
        assertWithMessage("the tip names the input").that("tip HDMI 1".equals(f.screen)).isTrue();
        assertWithMessage("the tip is up for the input").that(h1.equals(p.input())).isTrue();
        f.at(p, 2999);
        assertWithMessage("no switch before 3 s").that(!f.switched() && p.phase() == PlugTip.Phase.TIP).isTrue();
        f.at(p, 3000);
        assertWithMessage("the switch at 3 s").that(f.ev.contains("switch " + h1)).isTrue();
        assertWithMessage("the tip is gone at the switch").that("none".equals(f.screen) && p.phase() == PlugTip.Phase.NONE).isTrue();
        assertWithMessage("the window goes before the switch").that(f.ev.indexOf("hide") < f.ev.indexOf("switch " + h1)).isTrue();
    }

    @Test
    void backTakesItAway() {
        // Back: DOWN and UP consumed, the UP cancels; the cancel card 3 s; no switch ever
        Fake f = new Fake();
        PlugTip p = new PlugTip(f);
        p.show(h1, "HDMI 1");
        f.at(p, 1000);
        assertWithMessage("Back DOWN consumed").that(p.onKey(back, true, 0)).isTrue();
        assertWithMessage("Back DOWN alone does not cancel").that(p.phase()).isEqualTo(PlugTip.Phase.TIP);
        assertWithMessage("Back UP consumed").that(p.onKey(back, false, 0)).isTrue();
        assertWithMessage("Back UP cancels").that(p.phase() == PlugTip.Phase.CANCELLED && "cancelled".equals(f.screen)).isTrue();
        f.at(p, 3999);
        assertWithMessage("the cancel card stays 3 s").that("cancelled".equals(f.screen)).isTrue();
        f.at(p, 4000);
        assertWithMessage("the cancel card goes after 3 s").that("none".equals(f.screen) && p.phase() == PlugTip.Phase.NONE).isTrue();
        f.at(p, 20000);
        assertWithMessage("a cancelled tip never switches").that(f.switched()).isFalse();
    }

    @Test
    void aReleaseWithoutItsPress() {
        // a lone Back UP (its DOWN went to the screen below before the tip came) does nothing
        Fake f = new Fake();
        PlugTip p = new PlugTip(f);
        p.show(h1, "HDMI 1");
        assertWithMessage("a lone Back UP is consumed").that(p.onKey(back, false, 0)).isTrue();
        assertWithMessage("a lone Back UP does not cancel").that(p.phase()).isEqualTo(PlugTip.Phase.TIP);
        p.onKey(back, true, 0);
        p.onKey(back, true, 1);
        assertWithMessage("a held Back does not cancel").that(p.phase()).isEqualTo(PlugTip.Phase.TIP);
        p.onKey(back, false, 0);
        assertWithMessage("its release cancels").that(p.phase()).isEqualTo(PlugTip.Phase.CANCELLED);
    }

    @Test
    void otherKeysGoOn() {
        // other keys: left to the system (volume still works), never act
        Fake f = new Fake();
        PlugTip p = new PlugTip(f);
        p.show(h1, "HDMI 1");
        assertWithMessage("OK is not consumed").that(!p.onKey(okKey, true, 0) && !p.onKey(okKey, false, 0)).isTrue();
        assertWithMessage("D-pad is not consumed").that(!p.onKey(up, true, 0) && !p.onKey(up, false, 0)).isTrue();
        assertWithMessage("volume is not consumed").that(p.onKey(volUp, true, 0)).isFalse();
        assertWithMessage("other keys do not cancel").that(p.phase()).isEqualTo(PlugTip.Phase.TIP);
        f.at(p, 3000);
        assertWithMessage("other keys do not stop the switch").that(f.ev.contains("switch " + h1)).isTrue();
    }

    @Test
    void homeTakesItAway() {
        // HOME and recent apps cancel; other reasons do not
        for (String reason : new String[] {PlugTip.REASON_HOME, PlugTip.REASON_RECENTS}) {
            Fake f = new Fake();
            PlugTip p = new PlugTip(f);
            p.show(h1, "HDMI 1");
            p.onCloseSystemDialogs("assist");
            p.onCloseSystemDialogs("lumen_plug_tip");             // our own menu hide (PlugTipWindow)
            p.onCloseSystemDialogs(null);
            assertWithMessage(reason + ": other reasons keep the tip").that(p.phase()).isEqualTo(PlugTip.Phase.TIP);
            p.onCloseSystemDialogs(reason);
            assertWithMessage(reason + " cancels").that(p.phase()).isEqualTo(PlugTip.Phase.CANCELLED);
            p.onCloseSystemDialogs(reason);
            assertWithMessage(reason + " again takes the cancel card away").that(p.phase() == PlugTip.Phase.NONE && "none".equals(f.screen)).isTrue();
            f.at(p, 10000);
            assertWithMessage(reason + ": no switch").that(f.switched()).isFalse();
        }
    }

    @Test
    void theCableGoesOut() {
        // a signal out cancels (any input, as stock)
        Fake f = new Fake();
        PlugTip p = new PlugTip(f);
        p.show(h1, "HDMI 1");
        f.at(p, 2000);
        p.onSignalOut(h2);
        assertWithMessage("a signal out cancels").that(p.phase()).isEqualTo(PlugTip.Phase.CANCELLED);
        f.at(p, 9000);
        assertWithMessage("a signal out: no switch").that(f.switched()).isFalse();
        p.onSignalOut(h1);
        assertWithMessage("a signal out without a tip does nothing").that(p.phase() == PlugTip.Phase.NONE && "none".equals(f.screen)).isTrue();
    }

    @Test
    void aNewerPlug() {
        // a newer plug replaces the tip and starts the time again
        Fake f = new Fake();
        PlugTip p = new PlugTip(f);
        p.show(h1, "HDMI 1");
        f.at(p, 2000);
        p.show(h2, "HDMI 2");
        assertWithMessage("the newer plug's name").that("tip HDMI 2".equals(f.screen) && h2.equals(p.input())).isTrue();
        f.at(p, 4999);
        assertWithMessage("the time starts again").that(f.switched()).isFalse();
        f.at(p, 5000);
        assertWithMessage("the newer input wins").that(f.ev.contains("switch " + h2) && !f.ev.contains("switch " + h1)).isTrue();
    }

    @Test
    void aPlugOverTheCancelCard() {
        // a plug while the cancel card is up shows the tip again
        Fake f = new Fake();
        PlugTip p = new PlugTip(f);
        p.show(h1, "HDMI 1");
        p.onKey(back, true, 0);
        p.onKey(back, false, 0);
        f.at(p, 1000);
        p.show(h2, "HDMI 2");
        assertWithMessage("a plug over the cancel card").that(p.phase()).isEqualTo(PlugTip.Phase.TIP);
        f.at(p, 4000);
        assertWithMessage("its switch at 3 s").that(f.ev.contains("switch " + h2)).isTrue();
    }

    @Test
    void standbyTakesEverythingAway() {
        // Lumen: screen off / standby take everything away, no switch
        Fake f = new Fake();
        PlugTip p = new PlugTip(f);
        p.show(h1, "HDMI 1");
        p.dismiss("screen off");
        assertWithMessage("dismiss: nothing on screen").that("none".equals(f.screen) && p.phase() == PlugTip.Phase.NONE).isTrue();
        f.at(p, 10000);
        assertWithMessage("dismiss: no switch").that(f.switched()).isFalse();

        assertWithMessage("no tip: other keys are not consumed").that(p.onKey(okKey, true, 0)).isFalse();
    }
}
