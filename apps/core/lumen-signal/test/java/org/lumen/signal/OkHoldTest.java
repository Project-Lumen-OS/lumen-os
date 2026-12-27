// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.signal;

import static com.google.common.truth.Truth.assertWithMessage;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * Host test of holding OK or BACK on a developer card (OkHold, PanelToggle.expand / collapse / dismiss): a short press
 * passes exactly once and unchanged, a held OK opens the panel once, a held BACK hides the card, the timing edges, the
 * full panel's own OK, who has the keys (the full panel only with its own focus, the card never under a window of this
 * app), BACK on the home screen (the card's whole press, it goes on the release), and with no card on screen nothing at
 * all is taken.
 */
public final class OkHoldTest {
    private static final int OK = 23, ENTER = 66, UP_KEY = 19, BACK = 4;
    private static final OkHold.Shown NONE = OkHold.Shown.NONE, CARD = OkHold.Shown.CARD, SHEET = OkHold.Shown.SHEET,
            HOME = OkHold.Shown.HOME_CARD;

    /** One key event as the filter sees it. */
    static final class Ev {
        final int code, repeat;
        final boolean down;
        final long downTime;

        Ev(int code, boolean down, int repeat, long downTime) {
            this.code = code;
            this.down = down;
            this.repeat = repeat;
            this.downTime = downTime;
        }

        @Override public String toString() { return code + (down ? "v" : "^") + repeat + "@" + downTime; }
    }

    /** What the filter calls a key code. */
    static OkHold.Key key(int code) { return code == OK || code == ENTER ? OkHold.Key.OK : OkHold.Key.OTHER; }

    /** Feeds the events like the filter does; returns those it let through (the app's view), acts into {@code acts}. */
    static List<Ev> run(OkHold h, OkHold.Shown shown, List<Ev> evs, List<OkHold.Act> acts) {
        List<Ev> passed = new ArrayList<>();
        for (Ev e : evs) {
            OkHold.Step s = h.key(key(e.code), e.down, e.repeat, shown, e.downTime);
            if (!s.consume()) passed.add(e);
            if (s.act() != OkHold.Act.NONE) acts.add(s.act());
        }
        return passed;
    }

    private static final long t0 = 10_000;

    // nothing on screen: every key of every code passes, nothing is armed, the timer never acts
    @Test
    void nothingOnScreen() {
        OkHold h = new OkHold();
        boolean all = true;
        for (int code = 0; code < 320; code++) {
            OkHold.Step d = h.key(key(code), true, 0, NONE, t0);
            OkHold.Step r = h.key(key(code), true, 1, NONE, t0);
            OkHold.Step u = h.key(key(code), false, 0, NONE, t0);
            all &= !d.consume() && !r.consume() && !u.consume() && d.due() < 0 && d.act() == OkHold.Act.NONE
                    && u.act() == OkHold.Act.NONE;
        }
        assertWithMessage("card hidden: no key of codes 0..319 is taken or armed").that(all).isTrue();
        h.key(OkHold.Key.OK, true, 0, NONE, t0);
        assertWithMessage("card hidden: OK held 5 s opens nothing")
                .that(h.timer(NONE, t0 + 5_000) == OkHold.Act.NONE && h.due() < 0).isTrue();
        h.key(OkHold.Key.OK, false, 0, NONE, t0);
    }

    // a short OK on the small card: both events pass, in order, unchanged, once; nothing opens
    @Test
    void aShortOkOnTheSmallCard() {
        for (long held : new long[] {1, 80, 250, 599}) {
            OkHold h = new OkHold();
            List<OkHold.Act> acts = new ArrayList<>();
            List<Ev> evs = List.of(new Ev(OK, true, 0, t0), new Ev(OK, false, 0, t0));
            OkHold.Step d = h.key(OkHold.Key.OK, true, 0, CARD, t0);
            assertWithMessage("short " + held + " ms: DOWN passes at once (not held back)")
                    .that(!d.consume() && d.act() == OkHold.Act.NONE).isTrue();
            assertWithMessage("short " + held + " ms: the timer is due at DOWN + 600")
                    .that(d.due() == t0 + OkHold.LONG_MS).isTrue();
            assertWithMessage("short " + held + " ms: an early timer does nothing")
                    .that(h.timer(CARD, t0 + held) == OkHold.Act.NONE).isTrue();
            OkHold.Step u = h.key(OkHold.Key.OK, false, 0, CARD, t0);
            assertWithMessage("short " + held + " ms: UP passes")
                    .that(!u.consume() && u.act() == OkHold.Act.NONE && !h.busy()).isTrue();
            assertWithMessage("short " + held + " ms: the timer after the UP does nothing")
                    .that(h.timer(CARD, t0 + OkHold.LONG_MS) == OkHold.Act.NONE).isTrue();
            List<Ev> passed = run(new OkHold(), CARD, evs, acts);
            assertWithMessage("short " + held + " ms: the app sees exactly DOWN, UP")
                    .that(passed.equals(evs) && acts.isEmpty()).isTrue();
        }
    }

    // ten quick presses in a row (a console menu walk): all twenty events pass, nothing opens
    @Test
    void tenQuickPressesInARow() {
        OkHold h = new OkHold();
        List<Ev> evs = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            evs.add(new Ev(OK, true, 0, t0 + i * 150));
            evs.add(new Ev(OK, false, 0, t0 + i * 150));
        }
        List<OkHold.Act> acts = new ArrayList<>();
        List<Ev> passed = run(h, CARD, evs, acts);
        assertWithMessage("10 quick presses: 20 events through, same order, none twice")
                .that(passed.equals(evs) && acts.isEmpty()).isTrue();
        assertWithMessage("10 quick presses: no timer left")
                .that(h.due() < 0 && h.timer(CARD, t0 + 10_000) == OkHold.Act.NONE).isTrue();
    }

    // a held OK on the small card opens the panel once, at 600 ms; its events still pass (DOWN went on at once)
    @Test
    void aHeldOkOnTheSmallCard() {
        OkHold h = new OkHold();
        assertWithMessage("long: DOWN passes").that(!h.key(OkHold.Key.OK, true, 0, CARD, t0).consume()).isTrue();
        assertWithMessage("long: 599 ms opens nothing")
                .that(h.timer(CARD, t0 + 599) == OkHold.Act.NONE && h.due() == t0 + 600).isTrue();
        assertWithMessage("long: 600 ms opens the panel").that(h.timer(CARD, t0 + 600) == OkHold.Act.EXPAND).isTrue();
        assertWithMessage("long: only once").that(h.timer(SHEET, t0 + 900) == OkHold.Act.NONE && h.due() < 0).isTrue();
        assertWithMessage("long: a repeat of that press passes")
                .that(!h.key(OkHold.Key.OK, true, 3, SHEET, t0).consume()).isTrue();
        OkHold.Step u = h.key(OkHold.Key.OK, false, 0, SHEET, t0);
        assertWithMessage("long: its UP passes (stops Android's repeats) and does not act in the panel")
                .that(!u.consume() && u.act() == OkHold.Act.NONE && !h.busy()).isTrue();
    }

    // the same edge both ways: the UP and the timer at 600 ms, whichever the main loop runs first wins
    @Test
    void theSameEdgeBothWays() {
        OkHold h = new OkHold();
        h.key(OkHold.Key.OK, true, 0, CARD, t0);
        h.key(OkHold.Key.OK, false, 0, CARD, t0);
        assertWithMessage("edge: UP before the timer at 600 ms = a short press")
                .that(h.timer(CARD, t0 + 600) == OkHold.Act.NONE).isTrue();
        h = new OkHold();
        h.key(OkHold.Key.OK, true, 0, CARD, t0);
        assertWithMessage("edge: the timer before the UP at 600 ms = the panel")
                .that(h.timer(CARD, t0 + 600) == OkHold.Act.EXPAND).isTrue();
        assertWithMessage("edge: that UP passes").that(!h.key(OkHold.Key.OK, false, 0, SHEET, t0).consume()).isTrue();
    }

    // ENTER (a keyboard) is OK too
    @Test
    void enterIsOkToo() {
        OkHold h = new OkHold();
        h.key(OkHold.Key.OK, true, 0, CARD, t0);
        assertWithMessage("ENTER held opens the panel").that(h.timer(CARD, t0 + 700) == OkHold.Act.EXPAND).isTrue();
    }

    // another key while OK is held: no panel
    @Test
    void anotherKeyWhileOkIsHeld() {
        OkHold h = new OkHold();
        h.key(OkHold.Key.OK, true, 0, CARD, t0);
        assertWithMessage("another key passes").that(!h.key(OkHold.Key.OTHER, true, 0, CARD, t0 + 100).consume()).isTrue();
        assertWithMessage("another key while OK is held: no panel")
                .that(h.timer(CARD, t0 + 600) == OkHold.Act.NONE).isTrue();
        assertWithMessage("its OK UP passes").that(!h.key(OkHold.Key.OK, false, 0, CARD, t0).consume()).isTrue();
    }

    // the card goes away while OK is held (the popup's time, the pin): nothing opens, the UP passes
    @Test
    void theCardGoesAwayWhileOkIs() {
        OkHold h = new OkHold();
        h.key(OkHold.Key.OK, true, 0, CARD, t0);
        assertWithMessage("card gone at 600 ms: nothing opens")
                .that(h.timer(NONE, t0 + 600) == OkHold.Act.NONE).isTrue();
        assertWithMessage("card gone: the UP passes").that(!h.key(OkHold.Key.OK, false, 0, NONE, t0).consume()).isTrue();
    }

    // a press that began before the filter ran: its UP passes
    @Test
    void aPressThatBeganBeforeTheFilter() {
        assertWithMessage("a lone UP passes").that(!new OkHold().key(OkHold.Key.OK, false, 0, CARD, t0).consume()).isTrue();
    }

    // in the full panel OK is the panel's: short = its own OK, held = fold back; the app sees none of it
    @Test
    void inTheFullPanelOkIsThe() {
        OkHold h = new OkHold();
        OkHold.Step d = h.key(OkHold.Key.OK, true, 0, SHEET, t0);
        assertWithMessage("panel: DOWN taken, timer armed").that(d.consume() && d.due() == t0 + 600).isTrue();
        assertWithMessage("panel: a repeat taken").that(h.key(OkHold.Key.OK, true, 1, SHEET, t0).consume()).isTrue();
        OkHold.Step u = h.key(OkHold.Key.OK, false, 0, SHEET, t0);
        assertWithMessage("panel: short OK = its own OK, UP taken")
                .that(u.consume() && u.act() == OkHold.Act.SHEET_OK).isTrue();
        assertWithMessage("panel: no fold after a short OK").that(h.timer(SHEET, t0 + 600) == OkHold.Act.NONE).isTrue();
        h.key(OkHold.Key.OK, true, 0, SHEET, t0 + 1000);
        assertWithMessage("panel: 599 ms folds nothing").that(h.timer(SHEET, t0 + 1599) == OkHold.Act.NONE).isTrue();
        assertWithMessage("panel: OK held 600 ms folds back")
                .that(h.timer(SHEET, t0 + 1600) == OkHold.Act.COLLAPSE).isTrue();
        assertWithMessage("panel: the folding press's repeats taken")
                .that(h.key(OkHold.Key.OK, true, 2, CARD, t0 + 1000).consume()).isTrue();
        OkHold.Step u2 = h.key(OkHold.Key.OK, false, 0, CARD, t0 + 1000);
        assertWithMessage("panel: the folding press's UP taken, no second action")
                .that(u2.consume() && u2.act() == OkHold.Act.NONE).isTrue();
        assertWithMessage("panel: other keys pass (BACK, arrows go to the panel window)")
                .that(!h.key(OkHold.Key.OTHER, true, 0, SHEET, t0).consume() && !h.key(OkHold.Key.OTHER, false, 0, SHEET, t0).consume()).isTrue();
        h = new OkHold();
        h.key(OkHold.Key.OK, true, 0, SHEET, t0);
        OkHold.Step gone = h.key(OkHold.Key.OK, false, 0, NONE, t0);
        assertWithMessage("panel closed while its OK is held: the UP still taken, nothing runs")
                .that(gone.consume() && gone.act() == OkHold.Act.NONE).isTrue();
    }

    // the panel window's own OK (filter not running yet)
    @Test
    void thePanelWindowOwnOk() {
        assertWithMessage("window: the UP of the press that opened the panel does nothing")
                .that(OkHold.windowUp(false, false, 900) == OkHold.Act.NONE).isTrue();
        assertWithMessage("window: a cancelled press does nothing")
                .that(OkHold.windowUp(true, true, 100) == OkHold.Act.NONE).isTrue();
        assertWithMessage("window: short OK = its own OK")
                .that(OkHold.windowUp(true, false, 599) == OkHold.Act.SHEET_OK).isTrue();
        assertWithMessage("window: held OK folds back")
                .that(OkHold.windowUp(true, false, 600) == OkHold.Act.COLLAPSE).isTrue();
    }

    // who has the keys (2026-11-21): the card acts only on keys that are not another window's
    @Test
    void whoHasTheKeys() {
        assertWithMessage("route: full panel with its own focus takes OK")
                .that(OkHold.shown(PanelMode.DETAIL, true, false, false) == SHEET).isTrue();
        // 2026-11-23 (sensor card, quick menu over it, OK on the gear did nothing): one rule for every
        // overlay, a Lumen panel in front has the keys even while the overlay's window still has the focus
        assertWithMessage("route: full panel never takes OK while a Lumen panel is in front")
                .that(OkHold.shown(PanelMode.DETAIL, true, true, false) == NONE).isTrue();
        {
            OkHold h = new OkHold();
            List<OkHold.Act> acts = new ArrayList<>();
            List<Ev> evs = new ArrayList<>();
            evs.add(new Ev(OK, true, 0, t0));
            evs.add(new Ev(OK, false, 0, t0 + 80));
            List<Ev> passed = run(h, OkHold.shown(PanelMode.DETAIL, true, true, false), evs, acts);
            assertWithMessage("panel in front, sheet focus not yet gone: OK DOWN and UP reach the menu")
                    .that(passed.size() == 2).isTrue();
            assertWithMessage("panel in front, sheet focus not yet gone: the sheet does nothing")
                    .that(acts.isEmpty()).isTrue();
        }
        assertWithMessage("route: full panel under the quick menu takes nothing")
                .that(OkHold.shown(PanelMode.DETAIL, false, true, false) == NONE && OkHold.shown(PanelMode.DETAIL, false, false, false) == NONE)
                .isTrue();
        assertWithMessage("route: small card over another app")
                .that(OkHold.shown(PanelMode.COMPACT, false, false, false) == CARD
                && OkHold.shown(PanelMode.POPUP, false, false, false) == CARD).isTrue();
        assertWithMessage("route: small card while a window of this app has the keys takes nothing")
                .that(OkHold.shown(PanelMode.COMPACT, false, true, false) == NONE && OkHold.shown(PanelMode.POPUP, true, true, false) == NONE)
                .isTrue();
        assertWithMessage("route: nothing on screen")
                .that(OkHold.shown(PanelMode.HIDDEN, true, false, false) == NONE).isTrue();
        // the maintainer's case: full panel open, the gear key's quick menu over it, OK on the gear
        OkHold h = new OkHold();
        OkHold.Shown menu = OkHold.shown(PanelMode.DETAIL, false, true, false);
        List<OkHold.Act> acts = new ArrayList<>();
        List<Ev> evs = new ArrayList<>();
        evs.add(new Ev(OK, true, 0, t0));
        evs.add(new Ev(OK, false, 0, t0));
        List<Ev> passed = run(h, menu, evs, acts);
        assertWithMessage("gear under the menu: OK reaches the menu, DOWN and UP").that(passed.size() == 2).isTrue();
        assertWithMessage("gear under the menu: the panel's option does not switch").that(acts.isEmpty()).isTrue();
        assertWithMessage("gear under the menu: no fold or open later")
                .that(h.timer(menu, t0 + 5000) == OkHold.Act.NONE).isTrue();
        h.key(OkHold.Key.OK, true, 0, menu, t0 + 100);
        assertWithMessage("menu: a held OK on a tile opens nothing of the card")
                .that(h.timer(menu, t0 + 2000) == OkHold.Act.NONE).isTrue();
        assertWithMessage("menu: its repeats and UP pass").that(!h.key(OkHold.Key.OK, true, 3, menu, t0 + 100).consume()
                && !h.key(OkHold.Key.OK, false, 0, menu, t0 + 100).consume()).isTrue();
        // short OK and BACK always reach the window in front, whatever is on screen
        boolean shortOk = true;
        for (OkHold.Shown s : OkHold.Shown.values()) {
            for (OkHold.Key k : new OkHold.Key[] {OkHold.Key.BACK, OkHold.Key.OTHER}) {
                if (s == HOME && k == OkHold.Key.BACK) continue;     // the home screen's BACK: below
                OkHold g = new OkHold();
                shortOk &= !g.key(k, true, 0, s, t0).consume() && !g.key(k, false, 0, s, t0).consume()
                        && g.timer(s, t0 + 9000) == OkHold.Act.NONE;
            }
            if (s == SHEET) continue;
            OkHold g = new OkHold();
            shortOk &= !g.key(OkHold.Key.OK, true, 0, s, t0).consume() && !g.key(OkHold.Key.OK, false, 0, s, t0).consume()
                    && g.timer(s, t0 + 9000) == OkHold.Act.NONE;
        }
        assertWithMessage("short OK (no full panel with the keys) and short BACK (not over the home screen) pass unchanged, nothing acts")
                .that(shortOk).isTrue();
    }

    // hold BACK on the small card: it goes, the app's keys stay untouched (the card takes the press by focus)
    @Test
    void holdBackOnTheSmallCard() {
        OkHold h = new OkHold();
        OkHold.Step d = h.key(OkHold.Key.BACK, true, 0, CARD, t0);
        assertWithMessage("back: DOWN passes, armed").that(!d.consume() && d.due() == t0 + 600).isTrue();
        assertWithMessage("back: 599 ms hides nothing").that(h.timer(CARD, t0 + 599) == OkHold.Act.NONE).isTrue();
        assertWithMessage("back: held 600 ms hides the card").that(h.timer(CARD, t0 + 600) == OkHold.Act.HIDE).isTrue();
        assertWithMessage("back: once per press").that(h.timer(CARD, t0 + 900) == OkHold.Act.NONE).isTrue();
        assertWithMessage("back: repeats and UP pass (a taken UP would repeat forever)")
                .that(!h.key(OkHold.Key.BACK, true, 4, CARD, t0).consume() && !h.key(OkHold.Key.BACK, false, 0, CARD, t0).consume())
                .isTrue();
        h.key(OkHold.Key.BACK, true, 0, OkHold.shown(PanelMode.COMPACT, false, true, false), t0 + 2000);
        assertWithMessage("back: held in a Lumen window over the card hides nothing")
                .that(h.timer(OkHold.shown(PanelMode.COMPACT, false, true, false), t0 + 4000) == OkHold.Act.NONE).isTrue();
        h = new OkHold();
        h.key(OkHold.Key.BACK, true, 0, SHEET, t0);
        assertWithMessage("back: in the full panel the panel window's own BACK, the filter arms nothing")
                .that(h.due() < 0 && h.timer(SHEET, t0 + 900) == OkHold.Act.NONE).isTrue();
        h = new OkHold();
        h.key(OkHold.Key.BACK, true, 0, CARD, t0);
        h.key(OkHold.Key.OTHER, true, 0, CARD, t0 + 100);
        assertWithMessage("back: another key during the hold disarms it")
                .that(h.timer(CARD, t0 + 900) == OkHold.Act.NONE).isTrue();
        h = new OkHold();
        h.key(OkHold.Key.OK, true, 0, CARD, t0);
        assertWithMessage("back: the UP of BACK does not end an OK hold")
                .that(!h.key(OkHold.Key.BACK, false, 0, CARD, t0).consume()
                && h.timer(CARD, t0 + 600) == OkHold.Act.EXPAND).isTrue();
    }

    // BACK over the home screen (2026-11-30, X50 beta24: the sensor card stayed on Home, three BACK presses did
    // nothing): the home screen has no use for BACK, so the whole press is the card's and the card goes on its
    // release; everywhere else a short BACK stays the app's and only a held one hides the card (above)
    @Test
    void backOverTheHomeScreen() {
        assertWithMessage("home: the small card over the home screen")
                .that(OkHold.shown(PanelMode.COMPACT, false, false, true) == HOME
                && OkHold.shown(PanelMode.POPUP, false, false, true) == HOME).isTrue();
        assertWithMessage("home: a Lumen panel in front keeps every key its own")
                .that(OkHold.shown(PanelMode.COMPACT, false, true, true) == NONE).isTrue();
        assertWithMessage("home: the full panel stays its own window's")
                .that(OkHold.shown(PanelMode.DETAIL, true, false, true) == SHEET
                && OkHold.shown(PanelMode.DETAIL, false, false, true) == NONE).isTrue();
        assertWithMessage("home: no card, nothing")
                .that(OkHold.shown(PanelMode.HIDDEN, false, false, true) == NONE).isTrue();
        assertWithMessage("home: another screen in front, the card as before")
                .that(OkHold.shown(PanelMode.COMPACT, false, false, false) == CARD).isTrue();
        for (long held : new long[] {1, 120, 599, 600, 2500}) {
            OkHold h = new OkHold();
            List<OkHold.Act> acts = new ArrayList<>();
            OkHold.Step d = h.key(OkHold.Key.BACK, true, 0, HOME, t0);
            assertWithMessage("home BACK " + held + " ms: DOWN taken, nothing armed, nothing yet")
                    .that(d.consume() && d.due() < 0
                    && d.act() == OkHold.Act.NONE).isTrue();
            // the filter asks for the home screen only at a BACK press's first DOWN: later events see CARD
            boolean reps = true;
            for (int r = 1; r <= held / 50; r++) reps &= h.key(OkHold.Key.BACK, true, r, CARD, t0).consume();
            assertWithMessage("home BACK " + held + " ms: every repeat taken").that(reps).isTrue();
            assertWithMessage("home BACK " + held + " ms: no timer act")
                    .that(h.timer(CARD, t0 + held) == OkHold.Act.NONE
                    && h.timer(HOME, t0 + held) == OkHold.Act.NONE && h.due() < 0).isTrue();
            OkHold.Step u = h.key(OkHold.Key.BACK, false, 0, CARD, t0);
            if (u.act() != OkHold.Act.NONE) acts.add(u.act());
            assertWithMessage("home BACK " + held + " ms: UP taken, the card closes on it once").that(u.consume()
                    && acts.equals(List.of(OkHold.Act.CLOSE)) && !h.busy()).isTrue();
            assertWithMessage("home BACK " + held + " ms: the next key is no part of it")
                    .that(!h.key(OkHold.Key.BACK, false, 0, CARD, t0).consume()
                    && !h.key(OkHold.Key.OTHER, true, 0, NONE, t0 + 3000).consume()).isTrue();
        }
        {
            OkHold h = new OkHold();
            OkHold.Step d = h.key(OkHold.Key.OK, true, 0, HOME, t0);
            assertWithMessage("home: a short OK still reaches Home at once, armed for the hold")
                    .that(!d.consume() && d.due() == t0 + 600).isTrue();
            assertWithMessage("home: a held OK still opens the full panel")
                    .that(h.timer(CARD, t0 + 600) == OkHold.Act.EXPAND).isTrue();
            OkHold g = new OkHold();
            g.key(OkHold.Key.OK, true, 0, HOME, t0);
            assertWithMessage("home: a held OK opens it with the home screen seen at its timer too")
                    .that(g.timer(HOME, t0 + 600) == OkHold.Act.EXPAND).isTrue();
            assertWithMessage("home: that OK's repeats and UP pass").that(!h.key(OkHold.Key.OK, true, 2, CARD, t0).consume()
                    && !h.key(OkHold.Key.OK, false, 0, CARD, t0).consume()).isTrue();
            h = new OkHold();
            assertWithMessage("home: other keys pass (Home moves its focus)")
                    .that(!h.key(OkHold.Key.OTHER, true, 0, HOME, t0).consume()
                    && !h.key(OkHold.Key.OTHER, false, 0, HOME, t0).consume()).isTrue();
            h = new OkHold();
            h.key(OkHold.Key.BACK, true, 0, HOME, t0);
            assertWithMessage("home: an arrow during the BACK press passes, the press stays the card's")
                    .that(!h.key(OkHold.Key.OTHER, true, 0, CARD, t0 + 50).consume()
                    && h.key(OkHold.Key.BACK, false, 0, CARD, t0 + 90).act() == OkHold.Act.CLOSE).isTrue();
            h = new OkHold();
            assertWithMessage("home: a lone BACK UP (its DOWN went elsewhere) passes, closes nothing")
                    .that(!h.key(OkHold.Key.BACK, false, 0, CARD, t0).consume()).isTrue();
        }
    }

    // a filter that ran late (busy main loop): the timer never runs before the filter saw the press
    @Test
    void aFilterThatRanLate() {
        assertWithMessage("timer: due in the future stays")
                .that(OkHold.timerAt(t0 + 600, t0 + 10) == t0 + 600).isTrue();
        assertWithMessage("timer: due in the past waits for now (the queued UP goes first)")
                .that(OkHold.timerAt(t0 + 600, t0 + 700) == t0 + 700).isTrue();
        {
            OkHold h = new OkHold();
            h.key(OkHold.Key.OK, true, 0, CARD, t0);
            h.key(OkHold.Key.OK, false, 0, CARD, t0);
            assertWithMessage("timer: a short press seen late expands nothing")
                    .that(h.timer(CARD, OkHold.timerAt(t0 + 600, t0 + 700)) == OkHold.Act.NONE).isTrue();
        }
    }

    // PanelToggle: open by holding, fold back into the card it came from
    @Test
    void panelToggle() {
        PanelToggle t = new PanelToggle();
        assertWithMessage("toggle: nothing to open without a card")
                .that(t.expand() == PanelMode.HIDDEN && !t.held()).isTrue();
        t.press();
        assertWithMessage("toggle: card -> panel").that(t.expand() == PanelMode.DETAIL && t.held()).isTrue();
        assertWithMessage("toggle: held again -> the card")
                .that(t.collapse() == PanelMode.COMPACT && !t.held()).isTrue();
        t.expand();
        assertWithMessage("toggle: BACK folds a held-open panel back").that(t.back() == PanelMode.COMPACT).isTrue();
        assertWithMessage("toggle: the key from the card still opens the panel")
                .that(t.press() == PanelMode.DETAIL && !t.held()).isTrue();
        assertWithMessage("toggle: fold does nothing on a key-opened panel")
                .that(t.collapse() == PanelMode.DETAIL).isTrue();
        assertWithMessage("toggle: BACK still closes a key-opened panel").that(t.back() == PanelMode.HIDDEN).isTrue();
        t.press();
        t.expand();
        assertWithMessage("toggle: the key on a held-open panel hides all")
                .that(t.press() == PanelMode.HIDDEN && !t.held()).isTrue();
        t = new PanelToggle();
        t.signalChanged(true, true);
        t.expand();
        assertWithMessage("toggle: the popup's time does not close the open panel")
                .that(t.popupOver() == PanelMode.DETAIL).isTrue();
        assertWithMessage("toggle: a popup card folds back into a popup card")
                .that(t.collapse() == PanelMode.POPUP).isTrue();
        t = new PanelToggle();
        t.pin(true, true);
        t.expand();
        assertWithMessage("toggle: pinned card -> panel -> pinned card").that(t.pinTick(true, 1) == PanelMode.DETAIL
                && t.collapse() == PanelMode.COMPACT && t.pinTick(true, 2) == PanelMode.COMPACT).isTrue();
        t.expand();
        t.hide();
        assertWithMessage("toggle: hide forgets the hold").that(!t.held() && t.collapse() == PanelMode.HIDDEN).isTrue();
        t = new PanelToggle();
        t.press();
        assertWithMessage("toggle: BACK held hides the card")
                .that(t.dismiss() == PanelMode.HIDDEN && t.press() == PanelMode.COMPACT).isTrue();
        t.press();
        assertWithMessage("toggle: BACK held does nothing to the full panel")
                .that(t.dismiss() == PanelMode.DETAIL).isTrue();
        t = new PanelToggle();
        t.pin(true, true);
        assertWithMessage("toggle: a pinned card hides by BACK held")
                .that(t.dismiss() == PanelMode.HIDDEN && t.pinned()).isTrue();
        assertWithMessage("toggle: it stays away over the same input")
                .that(t.pinTick(true, 10) == PanelMode.HIDDEN).isTrue();
        t.pinTick(false, 20);
        t.pinTick(false, 20 + PanelToggle.PIN_LEAVE_MS);
        assertWithMessage("toggle: back on the next HDMI input")
                .that(t.pinTick(true, 9000) == PanelMode.COMPACT).isTrue();
        t = new PanelToggle();
        t.signalChanged(true, true);
        assertWithMessage("toggle: a popup card hides by BACK held")
                .that(t.dismiss() == PanelMode.HIDDEN && t.popupOver() == PanelMode.HIDDEN).isTrue();
    }
}
