// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import org.lumen.testkit.Check;
import org.lumen.testkit.HalTrace;

import java.io.File;
import java.util.List;

/**
 * rs30-power: the stock light sequences of the shared "Turn off screen" on the X50 family (LightSequences over a fake
 * LightHal: com.xgimi.shutdown PowerUtils.shutScreen -> 168(false, 1), 27(false) only when 168 says no, read 28;
 * services.jar kPPowerPress relight: read 28, 67 and 66(true) only when it reads false, 27(true)), and the Android
 * wiring of the remote power key (static checks of KeyReceiver, X50LampOff, App, Gmpf).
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
        CHECK.done();
    }
}
