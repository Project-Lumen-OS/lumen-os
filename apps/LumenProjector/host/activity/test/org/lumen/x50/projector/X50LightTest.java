// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import org.lumen.testkit.Check;
import org.lumen.testkit.HalTrace;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * rs30-power: the stock light sequences of the shared "Turn off screen" on the X50 family (LightSequences over a fake
 * LightHal: com.xgimi.shutdown PowerUtils.shutScreen -> 168(false, 1), 27(false) only when 168 says no, read 28;
 * services.jar kPPowerPress relight: read 28, 67 and 66(true) only when it reads false, 27(true)), and the Android
 * wiring of the remote power key (static checks of KeyReceiver, X50Power, X50LampOff, App, Gmpf).
 */
public final class X50LightTest {
    private static final Check CHECK = new Check("X50LightTest");

    static void ok(String what, boolean c) {
        CHECK.ok(what, c);
    }

    /** A fake light: every call logged with its arguments; what 168, 28 and 67 answer. */
    static class Fake implements LightHal {
        final List<String> log = HalTrace.list();
        boolean actionOk = true, screen = true, eyeScreen = true;
        boolean fail;

        @Override public boolean shutScreen() throws Exception {
            log.add("168(false," + SCREEN_ACTION_ON_OFF + ")");
            if (fail) throw new Exception("binder");
            if (actionOk) screen = false;
            return actionOk;
        }

        @Override public void setScreen(boolean on) {
            log.add("27(" + on + ")");
            screen = on;
        }

        @Override public boolean screenOn() {
            log.add("28");
            return screen;
        }

        @Override public boolean eyeScreenOn() {
            log.add("67");
            return eyeScreen;
        }

        @Override public void eyeScreenBack() {
            log.add("66(true)");
            eyeScreen = true;
        }
    }

    public static void main(String[] a) throws Exception {
        File app = new File(a[0]);
        File src = new File(app, "src/org/lumen/x50/projector");

        ok("the stock action of shutScreen = EN_SCREEN_ACTION_SCREEN_ON_OFF 1", LightHal.SCREEN_ACTION_ON_OFF == 1);
        Fake f = new Fake();
        ok("off: 168(false, 1) answered true, read back off = done", LightSequences.off(f) && f.log.equals(List.of("168(false,1)", "28")));
        f = new Fake();
        f.actionOk = false;
        ok("off: 168 says no -> 27(false) (stock GmDisplayManager fallback), read back", LightSequences.off(f)
                && f.log.equals(List.of("168(false,1)", "27(false)", "28")));
        Fake stays = new Fake() {
            @Override public void setScreen(boolean on) { log.add("27(" + on + ")"); }
        };
        stays.actionOk = false;
        ok("off: a light that still reads on = failed", !LightSequences.off(stays) && stays.log.equals(List.of("168(false,1)", "27(false)", "28")));
        f = new Fake();
        f.fail = true;
        boolean threw = false;
        try {
            LightSequences.off(f);
        } catch (Exception e) {
            threw = true;
        }
        ok("off: a failed 168 sends nothing more", threw && f.log.equals(List.of("168(false,1)")));

        f = new Fake();
        LightSequences.on(f);
        ok("on: a light that reads on gets nothing more (stock kPPowerPress read first)", f.log.equals(List.of("28")));
        f = new Fake();
        f.screen = false;
        LightSequences.on(f);
        ok("on: off -> 67 read, 27(true)", f.log.equals(List.of("28", "67", "27(true)")) && f.screen);
        f = new Fake();
        f.screen = false;
        f.eyeScreen = false;
        LightSequences.on(f);
        ok("on: off with the eye blank -> 66(true) first, then 27(true)", f.log.equals(List.of("28", "67", "66(true)", "27(true)")));
        ok("LightHal has no way to send 66 with false", !Check.read(new File(src, "LightHal.java")).contains("eyeScreenBack(boolean"));

        // Gmpf: the five calls with the stock values only
        String g = Check.read(new File(src, "Gmpf.java"));
        ok("Gmpf 168 writes (false, 1)", g.contains("p -> { p.writeBoolean(false); p.writeInt(LightHal.SCREEN_ACTION_ON_OFF); }"));
        ok("Gmpf 66 writes true only", g.contains("call(GmpfCall.SET_HUMAN_DETECT_SCREEN_ON_OFF, p -> p.writeBoolean(true), Parcel::readBoolean);")
                && Check.count(g, "SET_HUMAN_DETECT_SCREEN_ON_OFF") == 1);
        String calls = Check.read(new File(src, "GmpfCall.java"));
        ok("the transport holds the ranges: 168 (0,1) and the source switch blank (0..1, 4), 27 0..1, 66 1, reads none",
                calls.contains("\"setScreenOnOffWithAction\", \"0,1;0..1,4\")")
                && calls.contains("\"setScreenOnOff\", \"0..1\")") && calls.contains("\"setHumanDetectScreenOnOff\", \"1\")")
                && calls.contains("\"getScreenOnOff\", \"-\")") && calls.contains("\"getHumanDetectScreenOnOff\", \"-\")"));

        // the app's one LampOff, on the menu's HAL thread
        String lamp = Check.read(new File(src, "X50LampOff.java"));
        ok("X50LampOff: the shared LampOff of LampOffHost, the menu's HAL thread", lamp.contains("return LampOffHost.get(c, sLight);")
                && lamp.contains("new X50LampOff(new Gmpf(), X50Menu.halThread(), X50Menu.mainThread())")
                && lamp.contains("off = LightSequences.off(hal);") && lamp.contains("LightSequences.on(hal);"));
        ok("X50LampOff: sleep hands the light to the standby, the wake relights a light still off", lamp.contains("        if (l.isOff()) sleepMark(c).mark(true);\n        l.onSleep();")
                && lamp.contains("        if (!m.thisBoot()) return;\n        get(c);\n        sLight.relight(() -> m.mark(false));"));
        ok("X50LampOff: \"off at sleep\" in its own boot mark (outlives the app process), cleared only after the relight ran",
                lamp.contains("sSleepMark = new BootMark(c.getApplicationContext(), SLEEP_PREFS);")
                && lamp.contains("SLEEP_PREFS = \"lumen_lamp_off_sleep\";") && !lamp.contains("static boolean sOffAtSleep")
                && lamp.contains("                LightSequences.on(hal);\n                Log.i(App.TAG, \"turn off screen ends: light on\");\n                if (ran != null) ran.run();\n            } catch")
                && Check.countCode(lamp, "m.mark(false)") == 1 && Check.countCode(lamp, ".mark(true)") == 1);
        String appSrc = Check.read(new File(src, "App.java"));
        ok("App: restore at start, SCREEN_OFF / SCREEN_ON to X50LampOff", appSrc.contains("            X50LampOff.get(this);")
                && appSrc.contains("                    X50LampOff.onScreenOff(c);") && appSrc.contains("                    X50LampOff.onScreenOn(c);"));
        String features = Check.read(new File(src, "X50Menu.java"));
        ok("the menu's lamp.off = the same LampOff", features.contains("@Override public void lampOff(Consumer<Result> cb) { X50LampOff.get(app).run(cb); }"));

        // the remote power key
        String key = Check.read(new File(src, "KeyReceiver.java"));
        int stb = key.indexOf("        if (e.getKeyCode() == KeyEvent.KEYCODE_STB_POWER) {\n            X50Power.key(c, e, beganAsleep);\n            return;\n        }");
        int asleep = key.indexOf("        if (beganAsleep) return;");
        ok("KeyReceiver: STB_POWER to X50Power before the began-asleep return (the rule drops that press itself)", stb > 0 && asleep > stb);
        ok("KeyReceiver: the focus keys go to LampOff first", key.contains("if (isFocusKey(e.getKeyCode())\n                && X50LampOff.get(c).eats(LampOffKey.FOCUS, down, e.getRepeatCount(), e.getDownTime())) return;")
                && key.indexOf("isFocusKey(e.getKeyCode())") < key.indexOf("switch (e.getKeyCode())"));
        String power = Check.read(new File(src, "X50Power.java"));
        ok("X50Power: the shared PowerPress over the app's LampOff, the open power menu read at each press",
                power.contains("sPress = new PowerPress(X50LampOff.get(c), () -> PowerKeyPrefs.choice(app), () -> sMenu != null && sMenu.isShowing());")
                && power.contains("sPress.on(e.getAction() == KeyEvent.ACTION_DOWN, e.getRepeatCount(), e.getDownTime(), e.getEventTime(),\n                e.isCanceled(), beganAsleep)"));
        ok("X50Power: MENU = the shared PowerMenu, SLEEP = Standby (the setting picks which press), power off = Android's shutdown",
                power.contains("            case MENU:\n                Log.i(App.TAG, \"remote power key: power menu\");\n                menu(c);")
                && power.contains("            case SLEEP:\n                Standby.press(\"remote power key\", null);")
                && power.contains("sMenu = new PowerMenu(app, m, new X50Power(app));")
                && power.contains("    @Override public void powerOff() {\n        halt(false);")
                && power.contains("                else Halt.powerOff(app, \"power menu\");"));
        ok("X50Power: the power menu's Power off never sends the power key (the system power key only sleeps, LR-UTBG9B), only its Sleep",
                power.indexOf("Standby.press(\"power menu") == power.lastIndexOf("Standby.press(\"power menu")
                && power.contains("    @Override public void sleep() {\n        Standby.press(\"power menu sleep\", null);")
                && !power.contains("KEYCODE_POWER") && !power.contains("Instrumentation"));
        ok("X50Power: the power key again while the menu is open = the menu's Sleep (stock standby, LR-U0E4EF)",
                power.contains("            case MENU_SLEEP:\n                if (sMenu == null || !sMenu.sleepNow(\"remote power key again\"))"));
        ok("X50Power: restart = Android's reboot through Halt, no vendor environment write",
                power.contains("    @Override public void restart() {\n        halt(true);")
                && power.contains("if (reboot) Halt.restart(app, \"power menu\");")
                && !power.contains("setEnvironment") && !power.contains("Gmpf"));
        String standby = Check.read(new File(src, "Standby.java"));
        ok("Standby: the sleep is the power key, none while the stock power off of the sleep runs (X50Sleep, SleepRule)",
                standby.contains("                if (X50Sleep.poweringOff()) Log.i(")
                && standby.contains("new Instrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_POWER);"));
        CHECK.done();
    }
}
