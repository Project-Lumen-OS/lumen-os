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
import org.lumen.core.ModuleRowValues;
import org.lumen.core.ModuleSettings;
import org.lumen.moduleapi.ModuleRows;
import org.lumen.moduleapi.CoreProtocol;
import org.lumen.moduleapi.ModuleLink;
import org.lumen.module.dynamiclight.CoreDynamicLight;

/**
 * Dynamic laser moved into its Store module: the same light calls as before. One scripted film (a dark scene, a cut to
 * a bright one, a slow dissolve, a pause for HDR, the user lowering his light, failed captures past the error limit and a
 * retry) drives the rule twice on one clock with every preset: once wired as the projector app had it (the family's light
 * called directly) and once as the module runs it now (CoreDynamicLight -> Lumen Core's "frames.stats" and "light" ->
 * LightGovernor -> the same family light). The call lists must be equal after every step and equal to
 * test/golden/dynamic_light_hal.txt (LUMEN_UPDATE=1 rewrites it). Then what only Core adds: a dim above the user's light
 * or below the floor is clamped, a dim too soon is limited, the kill switch, the lease, the preset from the module's own row ("rows.value", its default).
 */
public final class DynamicLightParityTest {
    static int failed, passed;

    static void ok(String what, boolean c) {
        if (c) passed++;
        else {
            failed++;
            System.out.println("FAIL " + what);
        }
    }

    static final class Hal implements LightGovernor.Hal {
        final List<String> calls = new ArrayList<>();
        int user = 800;
        boolean paused;

        @Override public int user() { calls.add("user"); return user; }

        @Override public void dim(int p) { calls.add("dim " + Math.max(0, Math.min(DynamicLight.FULL, p))); }

        @Override public void back() { calls.add("back"); }

        @Override public void off() { calls.add("off"); }

        @Override public void on() { calls.add("on"); }

        @Override public boolean userOff() { return false; }

        @Override public boolean paused() { calls.add("paused"); return paused; }
    }

    static final class Marks implements LightGovernor.Journal {
        final Map<String, Boolean> m = new HashMap<>();

        @Override public boolean owed(String k) { return m.getOrDefault(k, false); }

        @Override public void owe(String k, boolean v) { m.put(k, v); }
    }

    static final class Clock implements BlackFrameRun.Clock {
        long now = 50_000;

        @Override public long now() { return now; }

        @Override public void sleep(long ms) { now += ms; }
    }

    /** One frame of the film: its stats, or null for a failed capture; with the family's state at that frame. */
    static final class Frame {
        final FrameStats s;
        final boolean paused;
        final int user;

        Frame(FrameStats s, boolean paused, int user) {
            this.s = s;
            this.paused = paused;
            this.user = user;
        }
    }

    static List<Frame> film(DynamicLight.Tuning t) {
        List<Frame> f = new ArrayList<>();
        for (int k = 0; k < 40; k++) f.add(new Frame(FrameStats.flat(18 + (k % 3), 180), false, 800));   // a dark scene
        for (int k = 0; k < 25; k++) f.add(new Frame(FrameStats.flat(200, 180), false, 800));            // a cut: bright
        for (int k = 0; k < 30; k++) f.add(new Frame(FrameStats.flat(200 - k * 6, 180), false, 800));    // a dissolve
        for (int k = 0; k < 6; k++) f.add(new Frame(FrameStats.flat(30, 180), true, 800));               // HDR: pause
        for (int k = 0; k < 30; k++) f.add(new Frame(FrameStats.flat(25, 180), false, 600));             // he lowers it
        for (int k = 0; k < t.errors + 1; k++) f.add(new Frame(null, false, 600));                       // capture fails
        for (int k = 0; k < 25; k++) f.add(new Frame(FrameStats.flat(40, 180), false, 600));
        return f;
    }

    public static void main(String[] a) throws Exception {
        DynamicLight.Tuning t = DynamicLight.Tuning.DEFAULT;
        List<Frame> film = film(t);
        StringBuilder golden = new StringBuilder();
        for (DynamicLight.Preset preset : t.presets) {
            // before: the projector app's wiring
            Hal oldHal = new Hal();
            Clock oldClock = new Clock();
            int[] oldAt = {0};
            DynamicLight r1 = new DynamicLight(t, null);
            r1.preset(preset);
            DynamicLightRun before = new DynamicLightRun(r1, new DynamicLightRun.Frames() {
                @Override public boolean open() { return true; }

                @Override public FrameStats next() {
                    Frame f = film.get(Math.min(oldAt[0]++, film.size() - 1));
                    oldHal.paused = f.paused;
                    oldHal.user = f.user;
                    return f.s;
                }

                @Override public void close() {}
            }, new DynamicLightRun.Light() {
                @Override public int user() { return oldHal.user(); }

                @Override public void set(int p) { oldHal.dim(p); }

                @Override public void restore() { oldHal.back(); }

                @Override public boolean paused() { return oldHal.paused(); }
            }, new DynamicLightRun.Journal() {
                boolean o;

                @Override public boolean owed() { return o; }

                @Override public void owe(boolean v) { o = v; }
            }, oldClock, line -> { });

            // now: the module on Lumen Core
            Hal hal = new Hal();
            Clock clock = new Clock();
            LightGovernor light = new LightGovernor(hal, new LightGovernor.Limits(0, 1000, 80, 40, 1500, 2000), new Marks(),
                    clock::now, new CoreEvents());
            ModuleRows rows = ModuleRows.parse("row picture dynamic_light choice t off=o " + preset.name + "=p\n"
                    + "default dynamic_light " + preset.name + "\nrun dynamic_light\n");
            ModuleRowValues served = new ModuleRowValues(new ModuleSettings.Store() {
                @Override public Map<String, String> all(String pkg) { return new HashMap<>(); }

                @Override public boolean put(String pkg, String key, String value) { return true; }

                @Override public boolean remove(String pkg, String key) { return true; }
            }, pkg -> rows, (k, v) -> { });
            int[] at = {0};
            Map<String, CoreCalls.Capability> caps = new LinkedHashMap<>();
            caps.put(CoreProtocol.CAP_LIGHT, light);
            caps.put(CoreProtocol.CAP_ROWS, served);
            caps.put(CoreProtocol.CAP_FRAMES, (verb, args, client) -> {
                Map<String, Object> r = new HashMap<>();
                if ("info".equals(verb) || "close".equals(verb)) return r;
                if (!"stats".equals(verb)) return null;
                Frame f = film.get(Math.min(at[0]++, film.size() - 1));
                hal.paused = f.paused;
                hal.user = f.user;
                if (f.s == null) return r;
                light.renew(client);
                r.put(CoreProtocol.KEY_MEAN, f.s.mean);
                r.put(CoreProtocol.KEY_HIGH, f.s.high);
                r.put(CoreProtocol.KEY_TOP, f.s.top);
                r.put(CoreProtocol.KEY_BOTTOM, f.s.bottom);
                r.put(CoreProtocol.KEY_HIST, f.s.hist.clone());
                r.put(CoreProtocol.KEY_PIXELS, f.s.pixels);
                return r;
            });
            CoreCalls core = new CoreCalls(() -> null, () -> "", () -> 0L, caps);
            CoreCalls.Caller module = new CoreCalls.Caller(true, false, "uid:10091 dynamiclight", 10091,
                    "org.lumen.module.dynamiclight");
            ModuleLink link = new ModuleLink((op, args) -> core.call(module, op, args));
            DynamicLight r2 = new DynamicLight(t, null);
            DynamicLight.Preset p = CoreDynamicLight.preset(link, t, "dynamic_light");
            ok(preset.name + ": the module reads its preset from Core", p == preset);
            r2.preset(p);
            DynamicLightRun now = new DynamicLightRun(r2, new CoreDynamicLight.Frames(link, t),
                    new CoreDynamicLight.Light(link), new CoreDynamicLight.Journal(), clock, line -> { });

            int steps = 0;
            boolean same = true;
            while (oldAt[0] < film.size()) {
                long w1 = before.step(), w2 = now.step();
                steps++;
                if (w1 != w2 || !oldHal.calls.equals(hal.calls)) {
                    same = false;
                    System.out.println(preset.name + " step " + steps + ": before " + tail(oldHal.calls) + " (" + w1
                            + " ms), now " + tail(hal.calls) + " (" + w2 + " ms)");
                    break;
                }
                oldClock.now += w1;
                clock.now += w2;
            }
            ok(preset.name + ": the module on Core makes the same light calls after every step (" + steps + " steps)", same);
            ok(preset.name + ": it dimmed and came back", hal.calls.stream().anyMatch(c -> c.startsWith("dim "))
                    && hal.calls.contains("back"));
            before.stop(true);
            now.stop(true);
            ok(preset.name + ": option off, the same calls", oldHal.calls.equals(hal.calls));
            golden.append("# preset ").append(preset.name).append('\n').append(String.join("\n", hal.calls)).append('\n');

            if (preset == t.presets.get(0)) {
                // what Core adds
                int n = hal.calls.size();
                clock.now += 5000;
                Map<String, Object> up = link.call("light.dim", CoreProtocol.KEY_PERMILLE, 5000);
                ok("limit: a dim far above the user's light is clamped to it", Boolean.TRUE.equals(up.get(CoreProtocol.KEY_CLAMPED))
                        && hal.calls.get(hal.calls.size() - 1).equals("dim " + hal.user));
                clock.now += 100;
                Map<String, Object> down = link.call("light.dim", CoreProtocol.KEY_PERMILLE, -300);
                ok("limit: a dim below the floor is clamped to the floor", Boolean.TRUE.equals(down.get(CoreProtocol.KEY_CLAMPED))
                        && hal.calls.get(hal.calls.size() - 1).equals("dim 0"));
                clock.now += 10;
                int m = hal.calls.size();
                ok("limit: a dim 10 ms later is not written", Boolean.TRUE.equals(link.call("light.dim",
                        CoreProtocol.KEY_PERMILLE, 100).get(CoreProtocol.KEY_LIMITED)) && hal.calls.size() == m);
                core.clientGone(module);
                ok("kill switch: the module dies dimmed, the user's light is back at once",
                        hal.calls.get(hal.calls.size() - 1).equals("back"));
                clock.now += 100;
                link.call("light.dim", CoreProtocol.KEY_PERMILLE, 200);
                clock.now += 1501;
                light.tick();
                ok("lease: a module silent for 1.5 s while dimmed gets the user's light back",
                        hal.calls.get(hal.calls.size() - 1).equals("back") && hal.calls.size() > n);
            }
        }
        dbleHold(t);
        Path gold = Paths.get(a[0]);
        if ("1".equals(System.getenv("LUMEN_UPDATE"))) Files.writeString(gold, golden.toString());
        ok("trace equals " + gold.getFileName(), Files.exists(gold) && Files.readString(gold).equals(golden.toString()));
        System.out.println("dynamic light module parity: " + passed + " passed, " + failed + " failed");
        if (failed > 0) System.exit(1);
    }

    static List<String> tail(List<String> l) { return l.subList(Math.max(0, l.size() - 6), l.size()); }

    /**
     * The vendor's dynamic black follows the rule's state (CoreDynamicLight.DbleHold over DynamicLightRun.active, as the
     * module's service ticks it): held off as Core's dble owner while the rule acts, given back at an HDR event (the rule
     * paused: the user's DBLE works in HDR), taken off again when the HDR ends, given back at the stop.
     */
    static void dbleHold(DynamicLight.Tuning t) throws Exception {
        List<String> dble = new ArrayList<>();
        Hal hal = new Hal();
        Clock clock = new Clock();
        LightGovernor light = new LightGovernor(hal, new LightGovernor.Limits(0, 1000, 80, 40, 1500, 2000), new Marks(),
                clock::now, new CoreEvents());
        Map<String, CoreCalls.Capability> caps = new LinkedHashMap<>();
        caps.put(CoreProtocol.CAP_LIGHT, light);
        caps.put(CoreProtocol.CAP_FRAMES, (verb, args, client) -> {
            Map<String, Object> r = new HashMap<>();
            if (!"stats".equals(verb)) return r;
            FrameStats f = FrameStats.flat(20, 180);
            r.put(CoreProtocol.KEY_MEAN, f.mean);
            r.put(CoreProtocol.KEY_HIGH, f.high);
            r.put(CoreProtocol.KEY_TOP, f.top);
            r.put(CoreProtocol.KEY_BOTTOM, f.bottom);
            r.put(CoreProtocol.KEY_HIST, f.hist.clone());
            r.put(CoreProtocol.KEY_PIXELS, f.pixels);
            return r;
        });
        caps.put(CoreProtocol.CAP_DBLE, (verb, args, client) -> {
            dble.add(verb + (args != null && Integer.valueOf(1).equals(args.get(CoreProtocol.KEY_OWNER)) ? " owner" : ""));
            Map<String, Object> r = new HashMap<>();
            r.put(CoreProtocol.KEY_BUSY, false);
            return r;
        });
        CoreCalls core = new CoreCalls(() -> null, () -> "", () -> 0L, caps);
        CoreCalls.Caller module = new CoreCalls.Caller(true, false, "uid:10091 dynamiclight", 10091, "org.lumen.module.dynamiclight");
        ModuleLink link = new ModuleLink((op, args) -> core.call(module, op, args));
        Thread test = Thread.currentThread();
        CoreDynamicLight.Frames frames = new CoreDynamicLight.Frames(link, t);
        DynamicLight rule = new DynamicLight(t, null);
        rule.preset(t.presets.get(1));
        DynamicLightRun run = new DynamicLightRun(rule, new DynamicLightRun.Frames() {
            @Override public boolean open() throws Exception {
                if (Thread.currentThread() != test) {               // the session's own thread: parked until the stop
                    try {
                        Thread.sleep(Long.MAX_VALUE);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        throw e;
                    }
                }
                return frames.open();
            }

            @Override public FrameStats next() { return frames.next(); }

            @Override public void close() { frames.close(); }
        }, new CoreDynamicLight.Light(link), new CoreDynamicLight.Journal(), new BlackFrameRun.Clock() {
            @Override public long now() { return clock.now; }

            @Override public void sleep(long ms) throws InterruptedException { Thread.sleep(Long.MAX_VALUE); }
        }, line -> { });
        CoreDynamicLight.DbleHold hold = new CoreDynamicLight.DbleHold(link);
        run.start();
        hal.user = 800;
        for (int i = 0; i < 5; i++) {
            clock.now += run.step();
            hold.tick(run.active(), clock.now);
        }
        ok("dble: the rule acts: DBLE off as Core's owner, once (renewed at most once a second)",
                dble.equals(List.of("off owner")) && hold.held());
        hal.paused = true;                                          // an HDR event
        clock.now += run.step();
        hold.tick(run.active(), clock.now);
        ok("dble: an HDR event pauses the rule: DBLE back at once", dble.equals(List.of("off owner", "back")) && !hold.held());
        for (int i = 0; i < 3; i++) {
            clock.now += run.step();
            hold.tick(run.active(), clock.now);
        }
        ok("dble: in HDR nothing more (the user's DBLE works)", dble.size() == 2);
        hal.paused = false;                                         // the HDR ends
        clock.now += run.step();
        hold.tick(run.active(), clock.now);
        ok("dble: the HDR ends: DBLE off again", dble.equals(List.of("off owner", "back", "off owner")) && hold.held());
        clock.now += 1000;
        hold.tick(run.active(), clock.now);
        ok("dble: the lease renewed after a second", dble.size() == 4);
        run.stop(true);
        hold.tick(run.active(), clock.now);
        ok("dble: the stop gives DBLE back", dble.get(dble.size() - 1).equals("back") && !hold.held());
    }
}

