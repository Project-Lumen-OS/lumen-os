// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.aipq;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.lumen.core.CoreCalls;
import org.lumen.core.CoreEvents;
import org.lumen.core.LightGovernor;
import org.lumen.moduleapi.CoreProtocol;
import org.lumen.moduleapi.ModuleLink;
import org.lumen.module.blackframe.CoreBlackFrame;

/**
 * Turn off light on black frames moved into its Store module: the same light calls as before. One scripted scene
 * (pictures, black frames, noise under and over the allowance, failed captures past the error limit, a retry, a capture
 * that hangs while the light is off) drives the rule twice, step by step on one clock: once wired as the projector app
 * had it (the family's light called directly) and once as the module runs it now (CoreBlackFrame -> Lumen Core's
 * "frames.lit" and "light" -> LightGovernor -> the same family light). The family light's call lists must be equal
 * after every step, and equal to test/golden/black_frame_hal.txt (LUMEN_UPDATE=1 rewrites it). Then what only Core
 * adds: the kill switch (the module dies with the light off: on at once), the lease, the user's own Turn off screen.
 */
public final class BlackFrameParityTest {
    static int failed, passed;

    static void ok(String what, boolean c) {
        if (c) passed++;
        else {
            failed++;
            System.out.println("FAIL " + what);
        }
    }

    /** The family's light (X50CoreLight forwards 1:1 to the calls the app made before): a call list. */
    static final class Hal implements LightGovernor.Hal {
        final List<String> calls = new ArrayList<>();
        boolean userOff;

        @Override public int user() { calls.add("user"); return 1000; }

        @Override public void dim(int p) { calls.add("dim " + p); }

        @Override public void back() { calls.add("back"); }

        @Override public void off() { calls.add("off"); }

        @Override public void on() { calls.add("on"); }

        @Override public boolean userOff() { return userOff; }

        @Override public boolean paused() { return false; }
    }

    static final class Marks implements LightGovernor.Journal {
        final Map<String, Boolean> m = new HashMap<>();

        @Override public boolean owed(String k) { return m.getOrDefault(k, false); }

        @Override public void owe(String k, boolean v) { m.put(k, v); }
    }

    static final class Clock implements BlackFrameRun.Clock {
        long now = 10_000;

        @Override public long now() { return now; }

        @Override public void sleep(long ms) { now += ms; }
    }

    /** The scripted scene: the lit pixels per capture (-1 a failed capture). */
    static List<Integer> scene(BlackFrame.Tuning t) {
        List<Integer> s = new ArrayList<>();
        int P = BlackFrame.PICTURE, allow = t.allowance();
        for (int k = 0; k < 5; k++) s.add(P);
        for (int k = 0; k < 6; k++) s.add(0);                  // black: off after `frames` of them
        for (int k = 0; k < 3; k++) s.add(P);                  // a picture: on at once
        for (int k = 0; k < 2; k++) s.add(0);                  // too short for off
        s.add(P);
        for (int k = 0; k < 8; k++) s.add(allow);              // noise within the allowance is black
        s.add(allow + 1);                                      // over it: a picture
        for (int k = 0; k < 5; k++) s.add(0);
        for (int k = 0; k < t.errors + 1; k++) s.add(-1);      // failed captures: the light back, a retry later
        for (int k = 0; k < 4; k++) s.add(P);
        for (int k = 0; k < 5; k++) s.add(0);                  // off again: then the capture hangs (watchdog)
        return s;
    }

    public static void main(String[] a) throws Exception {
        // the parity of the move into the module: the hard switch the projector app had (the fade, which only the
        // module has, is checked on Core below)
        BlackFrame.Tuning t = BlackFrame.Tuning.parse(List.of("fade_out_ms 0", "fade_in_ms 0"), null);
        List<Integer> scene = scene(t);

        // before: the projector app's wiring, the family light called directly
        Hal oldHal = new Hal();
        Clock oldClock = new Clock();
        int[] oldAt = {0};
        BlackFrameRun before = new BlackFrameRun(new BlackFrame(t), new BlackFrameRun.Frames() {
            @Override public boolean open() { return true; }

            @Override public int next() { return scene.get(Math.min(oldAt[0]++, scene.size() - 1)); }

            @Override public void close() {}
        }, new BlackFrameRun.Light() {
            @Override public void off() { oldHal.off(); }

            @Override public void on() { oldHal.on(); }

            @Override public boolean userOff() { return oldHal.userOff(); }
        }, new BlackFrameRun.Owed() {
            boolean o;

            @Override public boolean owed() { return o; }

            @Override public void owe(boolean v) { o = v; }
        }, oldClock, line -> { });

        // now: the module on Lumen Core
        Hal hal = new Hal();
        Clock clock = new Clock();
        CoreEvents events = new CoreEvents();
        LightGovernor light = new LightGovernor(hal, new LightGovernor.Limits(0, 1000, 80, 40, 1500, 2000), new Marks(),
                clock::now, events);
        int[] at = {0};
        Map<String, CoreCalls.Capability> caps = new LinkedHashMap<>();
        caps.put(CoreProtocol.CAP_LIGHT, light);
        caps.put(CoreProtocol.CAP_FRAMES, (verb, args, client) -> {
            Map<String, Object> r = new HashMap<>();
            if ("info".equals(verb) || "close".equals(verb)) return r;
            if (!"lit".equals(verb)) return null;
            int lit = scene.get(Math.min(at[0]++, scene.size() - 1));
            if (lit >= 0) light.renew(client);
            r.put(CoreProtocol.KEY_LIT, lit);
            r.put(CoreProtocol.KEY_USER_OFF, hal.userOff());
            return r;
        });
        CoreCalls core = new CoreCalls(() -> null, () -> "", () -> 0L, caps);
        CoreCalls.Caller module = new CoreCalls.Caller(true, false, "uid:10090 blackframe", 10090, "org.lumen.module.blackframe");
        ModuleLink link = new ModuleLink((op, args) -> core.call(module, op, args));
        CoreBlackFrame.Frames frames = new CoreBlackFrame.Frames(link, t);
        BlackFrameRun now = new BlackFrameRun(new BlackFrame(t), frames, new CoreBlackFrame.Light(link, frames),
                new CoreBlackFrame.Owed(), clock, line -> { });

        int steps = 0;
        boolean same = true;
        while (oldAt[0] < scene.size()) {
            long w1 = before.step(), w2 = now.step();
            steps++;
            if (w1 != w2 || !oldHal.calls.equals(hal.calls)) {
                same = false;
                System.out.println("step " + steps + ": before " + oldHal.calls + " (" + w1 + " ms), now " + hal.calls + " (" + w2 + " ms)");
                break;
            }
            oldClock.now += w1;
            clock.now += w2;
        }
        ok("scene: the module on Core makes the same light calls after every step (" + steps + " steps)", same);
        ok("scene: the light went off and on several times", count(hal.calls, "off") >= 3 && count(hal.calls, "on") >= 3);
        // the capture hangs with the light off: each side's watchdog gives it back once
        oldClock.now += t.staleMs + 1;
        clock.now += t.staleMs + 1;
        before.watch();
        now.watch();
        light.tick();
        ok("hang: the watchdog gives the light back once, as before", oldHal.calls.equals(hal.calls)
                && hal.calls.get(hal.calls.size() - 1).equals("on"));
        before.stop(true);
        now.stop(true);
        ok("option off: the same calls (nothing held: nothing sent)", oldHal.calls.equals(hal.calls));

        Path gold = Paths.get(a[0]);
        String trace = String.join("\n", hal.calls) + "\n";
        if ("1".equals(System.getenv("LUMEN_UPDATE"))) Files.writeString(gold, trace);
        ok("trace equals " + gold.getFileName(), Files.exists(gold) && Files.readString(gold).equals(trace));

        // what Core adds
        int n = hal.calls.size();
        clock.now += 100;
        link.call("light.off");
        core.clientGone(module);                               // the module's process died (its session token)
        ok("kill switch: the module dies with the light off, the light is on at once",
                hal.calls.subList(n, hal.calls.size()).equals(List.of("off", "on")));
        clock.now += 100;
        link.call("light.off");
        clock.now += 1501;
        light.tick();
        ok("lease: a module silent for 1.5 s with the light off gets it back",
                hal.calls.get(hal.calls.size() - 1).equals("on"));
        hal.userOff = true;
        clock.now += 100;
        int m = hal.calls.size();
        ok("the user's own Turn off screen: Core switches nothing", link.call("light.off").get(CoreProtocol.KEY_USER_OFF)
                .equals(true) && hal.calls.size() == m);
        fadeOnCore();
        System.out.println("black frame module parity: " + passed + " passed, " + failed + " failed");
        if (failed > 0) System.exit(1);
    }

    /**
     * The fade (2026-12-15) as the module runs it on Lumen Core: the user's light read through Core, the dims
     * under Core's pace and floor, the off at the fade's end, the light on at the first picture and the user's own
     * light given back by Core's "back". Another module holding a dim (Dynamic laser): the hard switch. A pause of the
     * family (HDR, 3D, game, the stock DBLE): the hard switch.
     */
    static void fadeOnCore() {
        for (String c : new String[] {"free", "busy", "paused"}) {
            Hal hal = new Hal();
            Clock clock = new Clock();
            boolean paused = c.equals("paused");
            LightGovernor.Hal family = new LightGovernor.Hal() {
                @Override public int user() { return hal.user(); }

                @Override public void dim(int p) { hal.dim(p); }

                @Override public void back() { hal.back(); }

                @Override public void off() { hal.off(); }

                @Override public void on() { hal.on(); }

                @Override public boolean userOff() { return false; }

                @Override public boolean paused() { return paused; }
            };
            LightGovernor gov = new LightGovernor(family, new LightGovernor.Limits(0, 1000, 80, 40, 1500, 2000),
                    new Marks(), clock::now, new CoreEvents());
            int P = BlackFrame.PICTURE;
            List<Integer> scene = List.of(P, 0, 0, 0, 0, 0, 0, 0, P, P, P, P);
            int[] at = {0};
            Map<String, CoreCalls.Capability> caps = new LinkedHashMap<>();
            caps.put(CoreProtocol.CAP_LIGHT, gov);
            caps.put(CoreProtocol.CAP_FRAMES, (verb, args, client) -> {
                Map<String, Object> r = new HashMap<>();
                if ("info".equals(verb) || "close".equals(verb)) return r;
                if (!"lit".equals(verb)) return null;
                gov.renew(client);
                r.put(CoreProtocol.KEY_LIT, scene.get(Math.min(at[0]++, scene.size() - 1)));
                r.put(CoreProtocol.KEY_USER_OFF, false);
                return r;
            });
            CoreCalls core = new CoreCalls(() -> null, () -> "", () -> 0L, caps);
            CoreCalls.Caller module = new CoreCalls.Caller(true, false, "uid:10090 blackframe", 10090,
                    "org.lumen.module.blackframe");
            ModuleLink link = new ModuleLink((op, args) -> core.call(module, op, args));
            if (c.equals("busy")) {                         // Dynamic laser holds a dim
                CoreCalls.Caller dl = new CoreCalls.Caller(true, false, "uid:10091 dynamiclight", 10091,
                        "org.lumen.module.dynamiclight");
                Map<String, Object> d = new HashMap<>();
                d.put(CoreProtocol.KEY_PERMILLE, 700);
                core.call(dl, "light.dim", d);
                clock.now += 100;
            }
            hal.calls.clear();
            BlackFrame.Tuning t = BlackFrame.Tuning.DEFAULT;
            CoreBlackFrame.Frames frames = new CoreBlackFrame.Frames(link, t);
            BlackFrameRun run = new BlackFrameRun(new BlackFrame(t), frames, new CoreBlackFrame.Light(link, frames),
                    new CoreBlackFrame.Owed(), clock, line -> { });
            while (at[0] < scene.size()) {
                run.step();
                clock.now += 100;                          // a frame per 100 ms: one fade step per frame
            }
            String want = c.equals("free") ? "[user, dim 500, dim 250, dim 125, off, on, dim 354, back]"
                    : c.equals("busy") ? "[user, off, on]" : "[off, on]";
            ok("fade on Core (" + c + "): " + hal.calls, hal.calls.toString().equals(want));
        }
    }

    static int count(List<String> l, String s) {
        int n = 0;
        for (String x : l) if (x.equals(s)) n++;
        return n;
    }
}
