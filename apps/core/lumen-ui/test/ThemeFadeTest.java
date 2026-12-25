// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ui;

import org.lumen.testkit.Check;

import java.util.ArrayList;
import java.util.List;

/**
 * Host checks of the live theme switch: the cross fade rules of {@link ThemeFollow} driven by a recording screen (the
 * observer's reports, the app's own apply, a hidden screen, removed animations, a change during a fade, a stop, a
 * failed snapshot).
 */
public final class ThemeFadeTest {
    private static final Palette L = Palette.light(), D = Palette.dark();
    private static Check c;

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

    static String name(Palette p) { return p == D ? "dark" : p == L ? "light" : "?"; }

    public static void main(String[] a) throws Exception {
        c = new Check("lumen-ui ThemeFadeTest");
        visibleFades();
        echoIsNothing();
        hiddenIsInstant();
        reducedIsInstant();
        changeDuringFade();
        staleEndIgnored();
        stopEndsFade();
        snapshotFails();
        backAndForth();
        c.done();
    }

    static void visibleFades() {
        Rec r = new Rec(L);
        ThemeFollow f = new ThemeFollow(r, L);
        f.target(D);
        c.eq("visible: freeze first, then the new look under it, then the fade",
                "[freeze:light, restyle:dark:under, fade]", r.log.toString());
        c.ok("visible: fading", f.state() == ThemeFollow.State.FADING);
        c.ok("visible: the views are dark at once (under the picture)", r.drawn == D && f.shown() == D);
        f.faded(r.lastToken);
        c.ok("visible: fade end drops the picture", !r.frozen && f.state() == ThemeFollow.State.IDLE);
    }

    static void echoIsNothing() {
        Rec r = new Rec(L);
        ThemeFollow f = new ThemeFollow(r, L);
        f.target(D);            // the app that stored the choice
        f.target(D);            // the observer's echo of the same write
        f.target(null);
        c.eq("echo: one switch for the app's apply plus the observer", 1, r.freezes);
        c.eq("echo: one restyle", 1, count(r.log, "restyle"));
        Rec r2 = new Rec(L);
        new ThemeFollow(r2, L).target(L);
        c.ok("same palette: nothing at all", r2.log.isEmpty());
    }

    static void hiddenIsInstant() {
        Rec r = new Rec(L);
        r.visible = false;
        ThemeFollow f = new ThemeFollow(r, L);
        f.target(D);
        c.eq("hidden (stopped, not attached): restyle at once, no picture", "[restyle:dark:bare]", r.log.toString());
        c.ok("hidden: idle", f.state() == ThemeFollow.State.IDLE);
    }

    static void reducedIsInstant() {
        Rec r = new Rec(D);
        r.animations = false;
        ThemeFollow f = new ThemeFollow(r, D);
        f.target(L);
        c.eq("animations removed: instant", "[restyle:light:bare]", r.log.toString());
    }

    static void changeDuringFade() {
        Rec r = new Rec(L);
        ThemeFollow f = new ThemeFollow(r, L);
        f.target(D);
        int first = r.lastToken;
        f.target(L);
        c.eq("mid fade: the mixed picture on screen is frozen again, no unfreeze jump",
                "[freeze:light, restyle:dark:under, fade, freeze:dark, restyle:light:under, fade]", r.log.toString());
        c.ok("mid fade: a new token", r.lastToken != first);
        f.faded(first);
        c.ok("mid fade: the replaced fade's end changes nothing", r.frozen && f.state() == ThemeFollow.State.FADING);
        f.faded(r.lastToken);
        c.ok("mid fade: the last fade ends it", !r.frozen && f.shown() == L);
    }

    static void staleEndIgnored() {
        Rec r = new Rec(L);
        ThemeFollow f = new ThemeFollow(r, L);
        f.faded(0);
        f.faded(7);
        c.ok("no fade: an end report does nothing", r.log.isEmpty());
    }

    static void stopEndsFade() {
        Rec r = new Rec(L);
        ThemeFollow f = new ThemeFollow(r, L);
        f.target(D);
        int t = r.lastToken;
        f.stop();
        c.ok("stop: picture dropped at once", !r.frozen && f.state() == ThemeFollow.State.IDLE);
        int n = r.log.size();
        f.faded(t);
        f.stop();
        c.eq("stop: the cancelled animator's end report and a second stop do nothing", n, r.log.size());
        r.visible = false;
        f.target(L);
        c.ok("stopped then changed: instant", r.log.get(r.log.size() - 1).equals("restyle:light:bare"));
    }

    static void snapshotFails() {
        Rec r = new Rec(L);
        r.freezeOk = false;
        ThemeFollow f = new ThemeFollow(r, L);
        f.target(D);
        c.eq("snapshot failed: instant switch, never a half state", "[freeze-failed, restyle:dark:bare]", r.log.toString());
        Rec r2 = new Rec(L);
        ThemeFollow f2 = new ThemeFollow(r2, L);
        f2.target(D);
        r2.freezeOk = false;
        f2.target(L);
        c.ok("snapshot failed mid fade: the old picture goes, the new look is bare",
                !r2.frozen && f2.state() == ThemeFollow.State.IDLE && r2.drawn == L);
    }

    static void backAndForth() {
        Rec r = new Rec(L);
        ThemeFollow f = new ThemeFollow(r, L);
        for (int i = 0; i < 6; i++) f.target(i % 2 == 0 ? D : L);
        c.ok("six presses in a row: one picture at a time", r.frozen && r.freezes == 6 && count(r.log, "unfreeze") == 0);
        f.faded(r.lastToken);
        c.ok("six presses: ends light and idle", f.shown() == L && !r.frozen);
    }

    static int count(List<String> log, String prefix) {
        int n = 0;
        for (String s : log) if (s.startsWith(prefix)) n++;
        return n;
    }
}
