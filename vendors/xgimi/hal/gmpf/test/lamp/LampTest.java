// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import android.content.Context;
import android.content.Intent;

import org.lumen.projector.Hal;
import org.lumen.projector.SafeHandler;
import org.lumen.projector.dream.DreamDrive;
import org.lumen.projector.dream.DreamLamp;
import org.lumen.projector.hal.GmpfClient;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Scenarios of the two places where Lumen lowers the lamp level by itself on the gmpf families, the core classes
 * dream/DreamLamp (the screensaver light) and power/TimerLamp (the fade before the sleep timer fires), and their way back
 * (power/LampRules), over a fake gmpf client in virtual time (shim/: the rules of the core Hal). Each one runs in a JVM of its own (run.sh), so the static
 * state of the classes is fresh: java org.lumen.projector.power.LampTest NAME, or no argument for the list.
 * The user's level is 8, the screensaver level 2, the sleep timer fades to 1.
 */
public final class LampTest {
    private static final int USER = 8;
    private static final Context C = new Context();
    private static final GmpfClient G = Hal.G;
    private static final Map<String, Runnable> ALL = new LinkedHashMap<>();
    private static int fails;

    /** What SleepTimer, PowerUi and the lamp-off task do to TimerLamp. */
    private static final class TimerDrive {
        static void install(Context c) { TimerLamp.install(c, SafeHandler.newThread("lumen-powerui")); }
        static void fade(Context c) { TimerLamp.fadeDown(c, 1, 18_000); }
        static void abort() { TimerLamp.restore(); }
        static void beforeLampOff(GmpfClient g) { TimerLamp.restoreOnHalThread(g); }
        static void lampOn() { TimerLamp.onLampOn(); }
    }

    private static void eq(String what, int want, int got) {
        if (want == got) return;
        fails++;
        System.out.println("  FAIL " + what + ": want " + want + ", got " + got);
    }

    private static void run(long ms) { SafeHandler.advance(ms); }

    private static int marker(String prefs) {
        Map<String, Long> m = Context.PREFS.get(prefs);
        Long v = m == null ? null : m.get("saved");
        return v == null ? 0 : (int) (long) v;
    }

    /** The app process dies and starts again: static state gone, prefs and the lamp level stay. */
    private static void restart(String... classes) {
        try {
            for (String n : classes) {
                for (Field f : Class.forName(n).getDeclaredFields()) {
                    int m = f.getModifiers();
                    if (!Modifier.isStatic(m) || Modifier.isFinal(m)) continue;
                    f.setAccessible(true);
                    Class<?> t = f.getType();
                    if (t == int.class) f.setInt(null, 0);
                    else if (t == boolean.class) f.setBoolean(null, false);
                    else if (t == long.class) f.setLong(null, 0);
                    else f.set(null, null);
                }
            }
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        SafeHandler.advance(0);
        Hal.forget();
        Context.RECEIVERS.clear();
        Context.FILTERS.clear();
    }

    private static final String DREAM = "org.lumen.projector.dream.DreamLamp";
    private static final String TIMER = "org.lumen.projector.power.TimerLamp";

    private static void dreamDimmed() {
        DreamDrive.start(C);
        run(1_000);
        eq("the screensaver dims to 2", 2, G.level);
    }

    private static void fadeHalfWay() {
        TimerDrive.install(C);
        run(10);
        TimerDrive.fade(C);
        run(9_000);
        if (G.level >= USER || G.level < 1) eq("the fade is under way", 5, G.level);
    }

    static {
        // ---------------------------------------------------------------- screensaver
        ALL.put("dream: dim, end, level back", () -> {
            dreamDimmed();
            eq("marker written", USER, marker("lumen_lamp"));
            DreamDrive.end(C);
            run(1_000);
            eq("level back", USER, G.level);
            eq("marker gone", 0, marker("lumen_lamp"));
        });
        ALL.put("dream: screen off gives the level back", () -> {
            dreamDimmed();
            C.send(Intent.ACTION_SCREEN_OFF);
            run(1_000);
            eq("level back", USER, G.level);
        });
        ALL.put("dream: lamp-off task gives the level back", () -> {
            dreamDimmed();
            DreamLamp.restoreOnHalThread(G);
            eq("level back", USER, G.level);
        });
        ALL.put("dream: a level raised meanwhile is kept", () -> {
            dreamDimmed();
            G.level = 5;
            DreamDrive.end(C);
            run(1_000);
            eq("level kept", 5, G.level);
            eq("marker gone", 0, marker("lumen_lamp"));
        });
        ALL.put("dream: a level lowered further is given back", () -> {
            dreamDimmed();
            G.level = 1;
            DreamDrive.end(C);
            run(1_000);
            eq("level back", USER, G.level);
        });
        ALL.put("dream: end while the HAL is down, back on the reconnect", () -> {
            dreamDimmed();
            Hal.connected = false;
            DreamDrive.end(C);
            run(1_000);
            eq("still dim while the HAL is down", 2, G.level);
            Hal.reconnect();
            run(1_000);
            eq("level back", USER, G.level);
        });
        ALL.put("dream: end with the lamp off, back at lamp-on", () -> {
            dreamDimmed();
            G.screenOn = false;
            DreamDrive.end(C);
            run(1_000);
            eq("no 176 with the lamp off", 2, G.level);
            G.screenOn = true;
            DreamLamp.onLampOn();
            run(1_000);
            eq("level back", USER, G.level);
        });
        ALL.put("dream: end with the lamp off, back after screen on", () -> {
            dreamDimmed();
            G.screenOn = false;
            C.send(Intent.ACTION_SCREEN_OFF);
            run(1_000);
            eq("no 176 with the lamp off", 2, G.level);
            C.send(Intent.ACTION_SCREEN_ON);
            run(3_000);
            G.screenOn = true;
            run(3_000);
            eq("level back", USER, G.level);
        });
        ALL.put("dream: process dies while dimmed, marker gives the level back", () -> {
            dreamDimmed();
            restart(DREAM);
            DreamLamp.install(C);
            Hal.reconnect();
            run(1_000);
            eq("level back", USER, G.level);
            eq("marker gone", 0, marker("lumen_lamp"));
        });
        ALL.put("dream: 176 fails once at the end, retried", () -> {
            dreamDimmed();
            G.failSet = 1;
            DreamDrive.end(C);
            run(2_000);
            eq("level back", USER, G.level);
        });
        // fault paths (failed before the fix)
        ALL.put("dream: 177 fails once at the end, retried", () -> {
            dreamDimmed();
            G.failGet = 1;
            DreamDrive.end(C);
            run(2_000);
            eq("level back", USER, G.level);
            eq("marker gone", 0, marker("lumen_lamp"));
        });
        ALL.put("dream: the dim 176 is applied but its reply is lost, level back at the end", () -> {
            G.failSetAfterApply = 1;
            DreamDrive.start(C);
            run(1_000);
            eq("the vendor took the level", 2, G.level);
            DreamDrive.end(C);
            run(1_000);
            eq("level back", USER, G.level);
            eq("marker gone", 0, marker("lumen_lamp"));
        });
        ALL.put("dream: the dim 176 fails unapplied, nothing is written back later", () -> {
            G.failSet = 1;
            DreamDrive.start(C);
            run(1_000);
            eq("not dimmed", USER, G.level);
            DreamDrive.end(C);
            run(1_000);
            eq("level untouched", USER, G.level);
            eq("marker gone", 0, marker("lumen_lamp"));
            eq("no 176 at all", 0, G.writes.size());
        });
        ALL.put("dream: HAL drops between the marker and the 176, no stale marker raises a later user level", () -> {
            DreamLamp.install(C);
            run(10);
            Context.afterCommit = () -> Hal.connected = false;      // the marker commit is the last step before the 176
            DreamDrive.start(C);
            run(1_000);
            eq("not dimmed", USER, G.level);
            eq("marker gone with the dropped dim", 0, marker("lumen_lamp"));
            eq("the dropped dim is over", 0, DreamDrive.inFlight() ? 1 : 0);
            Hal.reconnect();
            run(1_000);
            DreamDrive.end(C);
            run(1_000);
            eq("marker gone", 0, marker("lumen_lamp"));
            G.level = 2;                                            // the user lowers the level in the menu
            restart(DREAM);
            DreamLamp.install(C);
            Hal.reconnect();
            run(1_000);
            eq("the user's low level stays", 2, G.level);
        });
        // ---------------------------------------------------------------- sleep timer
        ALL.put("timer: full fade, lamp-off task gives the level back", () -> {
            TimerDrive.install(C);
            run(10);
            TimerDrive.fade(C);
            run(20_000);
            eq("faded to 1", 1, G.level);
            eq("marker written", USER, marker("lumen_timer_lamp"));
            TimerDrive.beforeLampOff(G);
            run(100);
            eq("level back", USER, G.level);
            eq("marker gone", 0, marker("lumen_timer_lamp"));
        });
        ALL.put("timer: at most 5 steps, never below 1", () -> {
            TimerDrive.install(C);
            run(10);
            TimerDrive.fade(C);
            run(20_000);
            eq("steps", 5, G.writes.size());
            eq("last step", 1, G.writes.get(G.writes.size() - 1));
        });
        ALL.put("timer: fade aborted by a key, level back", () -> {
            fadeHalfWay();
            TimerDrive.abort();
            run(1_000);
            eq("level back", USER, G.level);
            run(20_000);
            eq("no later step", USER, G.level);
            eq("marker gone", 0, marker("lumen_timer_lamp"));
        });
        ALL.put("timer: a level set from outside is kept", () -> {
            fadeHalfWay();
            G.level = 9;
            TimerDrive.abort();
            run(1_000);
            eq("level kept", 9, G.level);
        });
        ALL.put("timer: abort with the lamp off, back at lamp-on", () -> {
            fadeHalfWay();
            int dim = G.level;
            G.screenOn = false;
            TimerDrive.abort();
            run(1_000);
            eq("no 176 with the lamp off", dim, G.level);
            G.screenOn = true;
            TimerDrive.lampOn();
            run(1_000);
            eq("level back", USER, G.level);
        });
        ALL.put("timer: process dies while faded, marker gives the level back", () -> {
            TimerDrive.install(C);
            run(10);
            TimerDrive.fade(C);
            run(20_000);
            restart(TIMER);
            TimerDrive.install(C);
            run(10);
            Hal.reconnect();
            run(1_000);
            eq("level back", USER, G.level);
            eq("marker gone", 0, marker("lumen_timer_lamp"));
        });
        ALL.put("timer: a reconnect during the fade does not end it", () -> {
            fadeHalfWay();
            int mid = G.level;
            Hal.reconnect();
            run(100);
            eq("fade level kept", mid, G.level);
            run(20_000);
            eq("faded to 1", 1, G.level);
        });
        // fault paths (failed before the fix)
        ALL.put("timer: abort while the HAL is down, back on the reconnect", () -> {
            fadeHalfWay();
            int dim = G.level;
            Hal.connected = false;
            TimerDrive.abort();
            run(1_000);
            eq("still dim while the HAL is down", dim, G.level);
            Hal.reconnect();
            run(1_000);
            eq("level back", USER, G.level);
            eq("marker gone", 0, marker("lumen_timer_lamp"));
        });
        ALL.put("timer: 177 fails once at the abort, retried", () -> {
            fadeHalfWay();
            G.failGet = 1;
            TimerDrive.abort();
            run(2_000);
            eq("level back", USER, G.level);
        });
        ALL.put("timer: 176 fails once at the abort, retried", () -> {
            fadeHalfWay();
            G.failSet = 1;
            TimerDrive.abort();
            run(2_000);
            eq("level back", USER, G.level);
            eq("marker gone", 0, marker("lumen_timer_lamp"));
        });
        ALL.put("timer: 196 fails once at the abort, retried", () -> {
            fadeHalfWay();
            G.failScreen = 1;
            TimerDrive.abort();
            run(2_000);
            eq("level back", USER, G.level);
        });
        ALL.put("timer: 176 fails once at lamp-on, retried", () -> {
            fadeHalfWay();
            G.screenOn = false;
            TimerDrive.abort();
            run(1_000);
            G.screenOn = true;
            G.failSet = 1;
            TimerDrive.lampOn();
            run(2_000);
            eq("level back", USER, G.level);
            eq("marker gone", 0, marker("lumen_timer_lamp"));
        });
        // guards of the fix itself (green before it)
        ALL.put("timer: 176 fails in the lamp-off task, back on a reconnect", () -> {
            TimerDrive.install(C);
            run(10);
            TimerDrive.fade(C);
            run(20_000);
            G.failSet = 1;
            TimerDrive.beforeLampOff(G);
            run(100);
            eq("still faded", 1, G.level);
            Hal.reconnect();
            run(1_000);
            eq("level back", USER, G.level);
            eq("marker gone", 0, marker("lumen_timer_lamp"));
        });
        ALL.put("timer: a restore asked with no fade and no HAL does not end a later fade", () -> {
            TimerDrive.install(C);
            run(10);
            Hal.connected = false;
            TimerDrive.abort();
            run(100);
            Hal.connected = true;
            TimerDrive.fade(C);
            run(9_000);
            int mid = G.level;
            if (mid >= USER) eq("the fade is under way", 5, mid);
            Hal.reconnect();
            run(100);
            eq("fade level kept", mid, G.level);
            run(20_000);
            eq("faded to 1", 1, G.level);
        });
        // ---------------------------------------------------------------- both at once
        ALL.put("both: the fade runs in a dimmed screensaver, the lamp-off task gives the user's level back", () -> {
            dreamDimmed();
            TimerDrive.install(C);
            run(10);
            TimerDrive.fade(C);
            run(20_000);
            eq("faded below the screensaver light", 1, G.level);
            TimerDrive.beforeLampOff(G);                            // the order of LampControl.offStep
            DreamLamp.restoreOnHalThread(G);
            run(100);
            eq("level back", USER, G.level);
            eq("fade marker gone", 0, marker("lumen_timer_lamp"));
            eq("dream marker gone", 0, marker("lumen_lamp"));
        });
        ALL.put("both: the fade runs in a dimmed screensaver, the other order of the lamp-off task", () -> {
            dreamDimmed();
            TimerDrive.install(C);
            run(10);
            TimerDrive.fade(C);
            run(20_000);
            DreamLamp.restoreOnHalThread(G);
            TimerDrive.beforeLampOff(G);
            run(100);
            eq("level back", USER, G.level);
            eq("fade marker gone", 0, marker("lumen_timer_lamp"));
            eq("dream marker gone", 0, marker("lumen_lamp"));
        });
        ALL.put("both: a key ends the dimmed screensaver and aborts the fade", () -> {
            dreamDimmed();
            TimerDrive.install(C);
            run(10);
            TimerDrive.fade(C);
            run(20_000);
            TimerDrive.abort();
            DreamDrive.end(C);
            run(1_000);
            eq("level back", USER, G.level);
            eq("fade marker gone", 0, marker("lumen_timer_lamp"));
            eq("dream marker gone", 0, marker("lumen_lamp"));
        });
        ALL.put("both: the screensaver ends first, then the fade is aborted", () -> {
            dreamDimmed();
            TimerDrive.install(C);
            run(10);
            TimerDrive.fade(C);
            run(20_000);
            DreamDrive.end(C);
            TimerDrive.abort();
            run(1_000);
            eq("level back", USER, G.level);
        });
        ALL.put("both: a screensaver starts during the fade, the lamp-off task gives the user's level back", () -> {
            fadeHalfWay();
            DreamDrive.start(C);
            run(20_000);
            TimerDrive.beforeLampOff(G);
            DreamLamp.restoreOnHalThread(G);
            run(100);
            eq("level back", USER, G.level);
            eq("fade marker gone", 0, marker("lumen_timer_lamp"));
            eq("dream marker gone", 0, marker("lumen_lamp"));
        });
        ALL.put("both: a screensaver starts during the fade, a key ends both", () -> {
            fadeHalfWay();
            DreamDrive.start(C);
            run(3_000);
            DreamDrive.end(C);
            TimerDrive.abort();
            run(1_000);
            eq("level back", USER, G.level);
            eq("fade marker gone", 0, marker("lumen_timer_lamp"));
            eq("dream marker gone", 0, marker("lumen_lamp"));
        });
        ALL.put("both: a screensaver starts during the fade, only the screensaver ends, then the timer fires", () -> {
            fadeHalfWay();
            DreamDrive.start(C);
            run(3_000);
            DreamDrive.end(C);
            run(20_000);
            TimerDrive.beforeLampOff(G);
            DreamLamp.restoreOnHalThread(G);
            run(100);
            eq("level back", USER, G.level);
        });
    }

    public static void main(String[] a) {
        if (a.length == 0) {
            for (String n : ALL.keySet()) System.out.println(n);
            return;
        }
        Runnable r = ALL.get(a[0]);
        if (r == null) { System.out.println("FAIL no scenario: " + a[0]); System.exit(2); }
        G.level = USER;
        try {
            r.run();
        } catch (Throwable t) {
            fails++;
            System.out.println("  FAIL threw: " + t);
        }
        if (fails > 0) {
            System.out.println("FAIL " + a[0]);
            for (String l : android.util.Log.LINES) System.out.println("    | " + l);
            System.exit(1);
        }
        System.out.println("ok   " + a[0]);
    }
}
