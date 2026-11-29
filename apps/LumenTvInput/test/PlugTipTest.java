// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tvinput;

import java.util.ArrayList;
import java.util.List;

/**
 * PlugTip against the stock XRMService automatic switch tip (HDMITipWindowManager + HDMITipView): 3 s tip then the
 * switch; Back (its UP, after its own DOWN) cancels into the 3 s cancel card; HOME / recent apps and a signal out
 * cancel; a newer plug replaces the tip; only Back is consumed. Virtual time.
 */
public final class PlugTipTest {
    private static int fails, checks;

    private static void ok(String what, boolean cond) {
        checks++;
        if (!cond) {
            fails++;
            System.out.println("FAIL " + what);
        }
    }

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

    public static void main(String[] a) {
        final String h1 = "org.lumen.tvinput/.HdmiInputService/HW1";
        final String h2 = "org.lumen.tvinput/.HdmiInputService/HW2";
        final int back = PlugTip.KEYCODE_BACK, ok = 23, up = 19, volUp = 24;

        // the plain case: tip, 3 s, switch
        Fake f = new Fake();
        PlugTip p = new PlugTip(f);
        p.show(h1, "HDMI 1");
        ok("the tip names the input", "tip HDMI 1".equals(f.screen));
        ok("the tip is up for the input", h1.equals(p.input()));
        f.at(p, 2999);
        ok("no switch before 3 s", !f.switched() && p.phase() == PlugTip.Phase.TIP);
        f.at(p, 3000);
        ok("the switch at 3 s", f.ev.contains("switch " + h1));
        ok("the tip is gone at the switch", "none".equals(f.screen) && p.phase() == PlugTip.Phase.NONE);
        ok("the window goes before the switch", f.ev.indexOf("hide") < f.ev.indexOf("switch " + h1));

        // Back: DOWN and UP consumed, the UP cancels; the cancel card 3 s; no switch ever
        f = new Fake();
        p = new PlugTip(f);
        p.show(h1, "HDMI 1");
        f.at(p, 1000);
        ok("Back DOWN consumed", p.onKey(back, true, 0));
        ok("Back DOWN alone does not cancel", p.phase() == PlugTip.Phase.TIP);
        ok("Back UP consumed", p.onKey(back, false, 0));
        ok("Back UP cancels", p.phase() == PlugTip.Phase.CANCELLED && "cancelled".equals(f.screen));
        f.at(p, 3999);
        ok("the cancel card stays 3 s", "cancelled".equals(f.screen));
        f.at(p, 4000);
        ok("the cancel card goes after 3 s", "none".equals(f.screen) && p.phase() == PlugTip.Phase.NONE);
        f.at(p, 20000);
        ok("a cancelled tip never switches", !f.switched());

        // a lone Back UP (its DOWN went to the screen below before the tip came) does nothing
        f = new Fake();
        p = new PlugTip(f);
        p.show(h1, "HDMI 1");
        ok("a lone Back UP is consumed", p.onKey(back, false, 0));
        ok("a lone Back UP does not cancel", p.phase() == PlugTip.Phase.TIP);
        p.onKey(back, true, 0);
        p.onKey(back, true, 1);
        ok("a held Back does not cancel", p.phase() == PlugTip.Phase.TIP);
        p.onKey(back, false, 0);
        ok("its release cancels", p.phase() == PlugTip.Phase.CANCELLED);

        // other keys: left to the system (volume still works), never act
        f = new Fake();
        p = new PlugTip(f);
        p.show(h1, "HDMI 1");
        ok("OK is not consumed", !p.onKey(ok, true, 0) && !p.onKey(ok, false, 0));
        ok("D-pad is not consumed", !p.onKey(up, true, 0) && !p.onKey(up, false, 0));
        ok("volume is not consumed", !p.onKey(volUp, true, 0));
        ok("other keys do not cancel", p.phase() == PlugTip.Phase.TIP);
        f.at(p, 3000);
        ok("other keys do not stop the switch", f.ev.contains("switch " + h1));

        // HOME and recent apps cancel; other reasons do not
        for (String reason : new String[] {PlugTip.REASON_HOME, PlugTip.REASON_RECENTS}) {
            f = new Fake();
            p = new PlugTip(f);
            p.show(h1, "HDMI 1");
            p.onCloseSystemDialogs("assist");
            p.onCloseSystemDialogs("lumen_plug_tip");             // our own menu hide (PlugTipWindow)
            p.onCloseSystemDialogs(null);
            ok(reason + ": other reasons keep the tip", p.phase() == PlugTip.Phase.TIP);
            p.onCloseSystemDialogs(reason);
            ok(reason + " cancels", p.phase() == PlugTip.Phase.CANCELLED);
            p.onCloseSystemDialogs(reason);
            ok(reason + " again takes the cancel card away", p.phase() == PlugTip.Phase.NONE && "none".equals(f.screen));
            f.at(p, 10000);
            ok(reason + ": no switch", !f.switched());
        }

        // a signal out cancels (any input, as stock)
        f = new Fake();
        p = new PlugTip(f);
        p.show(h1, "HDMI 1");
        f.at(p, 2000);
        p.onSignalOut(h2);
        ok("a signal out cancels", p.phase() == PlugTip.Phase.CANCELLED);
        f.at(p, 9000);
        ok("a signal out: no switch", !f.switched());
        p.onSignalOut(h1);
        ok("a signal out without a tip does nothing", p.phase() == PlugTip.Phase.NONE && "none".equals(f.screen));

        // a newer plug replaces the tip and starts the time again
        f = new Fake();
        p = new PlugTip(f);
        p.show(h1, "HDMI 1");
        f.at(p, 2000);
        p.show(h2, "HDMI 2");
        ok("the newer plug's name", "tip HDMI 2".equals(f.screen) && h2.equals(p.input()));
        f.at(p, 4999);
        ok("the time starts again", !f.switched());
        f.at(p, 5000);
        ok("the newer input wins", f.ev.contains("switch " + h2) && !f.ev.contains("switch " + h1));

        // a plug while the cancel card is up shows the tip again
        f = new Fake();
        p = new PlugTip(f);
        p.show(h1, "HDMI 1");
        p.onKey(back, true, 0);
        p.onKey(back, false, 0);
        f.at(p, 1000);
        p.show(h2, "HDMI 2");
        ok("a plug over the cancel card", p.phase() == PlugTip.Phase.TIP);
        f.at(p, 4000);
        ok("its switch at 3 s", f.ev.contains("switch " + h2));

        // Lumen: screen off / standby take everything away, no switch
        f = new Fake();
        p = new PlugTip(f);
        p.show(h1, "HDMI 1");
        p.dismiss("screen off");
        ok("dismiss: nothing on screen", "none".equals(f.screen) && p.phase() == PlugTip.Phase.NONE);
        f.at(p, 10000);
        ok("dismiss: no switch", !f.switched());

        // keys after the tip is gone are not the tip's
        ok("no tip: other keys are not consumed", !p.onKey(ok, true, 0));

        ok("the stock times", PlugTip.SWITCH_MS == 3000 && PlugTip.CANCELLED_MS == 3000);

        System.out.println("PlugTipTest: " + (checks - fails) + " passed, " + fails + " failed");
        if (fails > 0) System.exit(1);
    }
}
