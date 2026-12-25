// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ui;

import static com.google.common.truth.Truth.assertWithMessage;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * The switch of the theme on a screen that is open: the cross fade, the echo of the observer, a hidden screen, removed animations, a change
 * during a fade, a stop, a picture that failed. ThemeLiveTest has the same on an activity of Android.
 */
final class ThemeFollowTest {
    private static final Palette L = Palette.light(), D = Palette.dark();

    /** A window that records what it was asked to do. */
    static final class Rec implements ThemeFollow.Screen {
        boolean visible = true, animations = true, freezeOk = true, frozen;
        int lastToken, freezes;
        Palette drawn;
        final List<String> log = new ArrayList<>();

        Rec(Palette p) { drawn = p; }

        @Override public boolean visible() { return visible; }
        @Override public boolean animations() { return animations; }
        @Override public boolean freeze() {
            if (!freezeOk) { log.add("freeze-failed"); return false; }
            freezes++;
            frozen = true;
            log.add("freeze:" + name(drawn));
            return true;
        }
        @Override public void restyle(Palette p) { drawn = p; log.add("restyle:" + name(p) + (frozen ? ":under" : ":bare")); }
        @Override public void fade(int token) { lastToken = token; log.add("fade"); }
        @Override public void unfreeze() { frozen = false; log.add("unfreeze"); }
    }

    private static void ok(String what, boolean v) {
        assertWithMessage(what).that(v).isTrue();
    }

    private static void eq(String what, Object want, Object got) {
        assertWithMessage(what).that(got).isEqualTo(want);
    }

    static String name(Palette p) { return p == D ? "dark" : p == L ? "light" : "?"; }

    @Test void aVisibleScreenFades() {
        Rec r = new Rec(L);
        ThemeFollow f = new ThemeFollow(r, L);
        f.target(D);
        eq("visible: freeze first, then the new look under it, then the fade",
                "[freeze:light, restyle:dark:under, fade]", r.log.toString());
        ok("visible: fading", f.state() == ThemeFollow.State.FADING);
        ok("visible: the views are dark at once (under the picture)", r.drawn == D && f.shown() == D);
        f.faded(r.lastToken);
        ok("visible: fade end drops the picture", !r.frozen && f.state() == ThemeFollow.State.IDLE);
    }

    @Test void theEchoOfTheObserverIsNothing() {
        Rec r = new Rec(L);
        ThemeFollow f = new ThemeFollow(r, L);
        f.target(D);            // the app that stored the choice
        f.target(D);            // the observer's echo of the same write
        f.target(null);
        eq("echo: one switch for the app's apply plus the observer", 1, r.freezes);
        eq("echo: one restyle", 1, count(r.log, "restyle"));
        Rec r2 = new Rec(L);
        new ThemeFollow(r2, L).target(L);
        ok("same palette: nothing at all", r2.log.isEmpty());
    }

    @Test void aHiddenScreenSwitchesAtOnce() {
        Rec r = new Rec(L);
        r.visible = false;
        ThemeFollow f = new ThemeFollow(r, L);
        f.target(D);
        eq("hidden (stopped, not attached): restyle at once, no picture", "[restyle:dark:bare]", r.log.toString());
        ok("hidden: idle", f.state() == ThemeFollow.State.IDLE);
    }

    @Test void withoutAnimationsItSwitchesAtOnce() {
        Rec r = new Rec(D);
        r.animations = false;
        ThemeFollow f = new ThemeFollow(r, D);
        f.target(L);
        eq("animations removed: instant", "[restyle:light:bare]", r.log.toString());
    }

    @Test void aChangeDuringAFade() {
        Rec r = new Rec(L);
        ThemeFollow f = new ThemeFollow(r, L);
        f.target(D);
        int first = r.lastToken;
        f.target(L);
        eq("mid fade: the mixed picture on screen is frozen again, no unfreeze jump",
                "[freeze:light, restyle:dark:under, fade, freeze:dark, restyle:light:under, fade]", r.log.toString());
        ok("mid fade: a new token", r.lastToken != first);
        f.faded(first);
        ok("mid fade: the replaced fade's end changes nothing", r.frozen && f.state() == ThemeFollow.State.FADING);
        f.faded(r.lastToken);
        ok("mid fade: the last fade ends it", !r.frozen && f.shown() == L);
    }

    @Test void theEndOfNoFadeIsNothing() {
        Rec r = new Rec(L);
        ThemeFollow f = new ThemeFollow(r, L);
        f.faded(0);
        f.faded(7);
        ok("no fade: an end report does nothing", r.log.isEmpty());
    }

    @Test void aStopEndsTheFade() {
        Rec r = new Rec(L);
        ThemeFollow f = new ThemeFollow(r, L);
        f.target(D);
        int t = r.lastToken;
        f.stop();
        ok("stop: picture dropped at once", !r.frozen && f.state() == ThemeFollow.State.IDLE);
        int n = r.log.size();
        f.faded(t);
        f.stop();
        eq("stop: the cancelled animator's end report and a second stop do nothing", n, r.log.size());
        r.visible = false;
        f.target(L);
        ok("stopped then changed: instant", r.log.get(r.log.size() - 1).equals("restyle:light:bare"));
    }

    @Test void withoutAPictureItSwitchesAtOnce() {
        Rec r = new Rec(L);
        r.freezeOk = false;
        ThemeFollow f = new ThemeFollow(r, L);
        f.target(D);
        eq("snapshot failed: instant switch, never a half state", "[freeze-failed, restyle:dark:bare]", r.log.toString());
        Rec r2 = new Rec(L);
        ThemeFollow f2 = new ThemeFollow(r2, L);
        f2.target(D);
        r2.freezeOk = false;
        f2.target(L);
        ok("snapshot failed mid fade: the old picture goes, the new look is bare",
                !r2.frozen && f2.state() == ThemeFollow.State.IDLE && r2.drawn == L);
    }

    @Test void sixPressesInARow() {
        Rec r = new Rec(L);
        ThemeFollow f = new ThemeFollow(r, L);
        for (int i = 0; i < 6; i++) f.target(i % 2 == 0 ? D : L);
        ok("six presses in a row: one picture at a time", r.frozen && r.freezes == 6 && count(r.log, "unfreeze") == 0);
        f.faded(r.lastToken);
        ok("six presses: ends light and idle", f.shown() == L && !r.frozen);
    }

    static int count(List<String> log, String prefix) {
        int n = 0;
        for (String s : log) if (s.startsWith(prefix)) n++;
        return n;
    }
}
