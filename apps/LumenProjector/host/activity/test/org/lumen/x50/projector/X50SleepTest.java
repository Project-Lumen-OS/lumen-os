// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import org.lumen.testkit.Check;
import org.lumen.testkit.HalTrace;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * the vendor half of the stock sleep on the X50 family. Stock services.jar (G0111 1.3.38, also G0082 and
 * G0148) PowerManagerService.xgimiPrepareSleep: XgimiSmsController.gotoSleep(0, 0) = gmpf PowerManager 6
 * goToSleep(0, 0), then setScreenOnOff(false) when getScreenOnOff reads true. SleepSequences over a fake SleepHal, and
 * static checks of the wiring (App SCREEN_OFF, X50Sleep, Gmpf, GmpfCall, GmpfIface, the code table).
 */
public final class X50SleepTest {
    private static final Check CHECK = new Check("X50SleepTest");

    static void ok(String what, boolean c) {
        CHECK.ok(what, c);
    }

    /** A fake vendor: every call logged; what 28 answers. */
    static class Fake implements SleepHal {
        final List<String> log = HalTrace.list();
        boolean screen = true;
        boolean failSleep;
        boolean pjlink, console;
        int boot, type;

        @Override public void vendorSleep() throws Exception {
            log.add("PM6(" + MODE_STR + "," + TYPE_PREPARE + ")");
            if (failSleep) throw new Exception("binder");
        }

        @Override public void lightSleep() {
            log.add("PM6(" + MODE_LIGHT + "," + TYPE_LIGHT + ")");
        }

        @Override public void lightWake() {
            log.add("PM12(" + WAKE_LIGHT + ")");
        }

        @Override public boolean pjlinkOn() {
            log.add("225");
            return pjlink;
        }

        @Override public boolean consoleOn() {
            log.add("221");
            return console;
        }

        @Override public int bootMode() {
            log.add("48");
            return boot;
        }

        @Override public int consoleType() {
            log.add("248");
            return type;
        }

        @Override public boolean screenOn() {
            log.add("28");
            return screen;
        }

        @Override public void setScreen(boolean on) {
            log.add("27(" + on + ")");
            screen = on;
        }
    }

    static String read(File f) throws Exception {
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }

    public static void main(String[] a) throws Exception {
        File app = new File(a[0]);
        File gsi = new File(a[1]);

        ok("the stock arguments: gotoSleep(0, 0) of xgimiPrepareSleep", SleepHal.MODE_STR == 0 && SleepHal.TYPE_PREPARE == 0);

        Fake f = new Fake();
        SleepSequences.prepare(f);
        ok("light on: goToSleep(0,0), read 28, then 27(false) " + f.log,
                f.log.equals(List.of("PM6(0,0)", "28", "27(false)")));

        f = new Fake();
        f.screen = false;
        SleepSequences.prepare(f);
        ok("light already off: goToSleep(0,0), read 28, nothing more " + f.log, f.log.equals(List.of("PM6(0,0)", "28")));

        f = new Fake();
        f.failSleep = true;
        boolean threw = false;
        try {
            SleepSequences.prepare(f);
        } catch (Exception e) {
            threw = true;
        }
        ok("a failed goToSleep is not hidden and sends nothing after it " + f.log, threw && f.log.equals(List.of("PM6(0,0)")));

        // stock XgimiWindowManagerDomestic.needGotoSleep: the light standby or the STR prepare
        ok("the stock light standby arguments: gotoSleep(4, 2), wakeUp(2), console type 2",
                SleepHal.MODE_LIGHT == 4 && SleepHal.TYPE_LIGHT == 2 && SleepHal.WAKE_LIGHT == 2 && SleepHal.CONSOLE_USB_SERIAL == 2);
        List<String> reads = List.of("225", "221", "48", "248");
        f = new Fake();
        String why = SleepSequences.sleep(f, false, false, () -> false);
        ok("every flag off: the stock reads, then the STR prepare " + f.log, why == null
                && f.log.equals(List.of("225", "221", "48", "248", "PM6(0,0)", "28", "27(false)")));
        int[][] cases = {   // pjlink, console, boot, type, light
                {1, 0, 0, 0, 1}, {0, 1, 0, 2, 1}, {0, 1, 0, 0, 0}, {0, 1, 0, 1, 0}, {0, 0, 0, 2, 0}, {0, 0, 1, 0, 1},
                {0, 0, 2, 0, 1}, {1, 1, 1, 2, 1}};
        for (int[] k : cases) {
            f = new Fake();
            f.pjlink = k[0] == 1;
            f.console = k[1] == 1;
            f.boot = k[2];
            f.type = k[3];
            why = SleepSequences.sleep(f, false, false, () -> false);
            List<String> want = new ArrayList<>(reads);
            if (k[4] == 1) want.add("PM6(4,2)");
            else want.addAll(List.of("PM6(0,0)", "28", "27(false)"));
            ok("pjlink " + k[0] + " console " + k[1] + " boot " + k[2] + " type " + k[3] + ": "
                    + (k[4] == 1 ? "light standby" : "STR") + " " + f.log, f.log.equals(want) && (why != null) == (k[4] == 1));
        }
        for (int e = 0; e < 2; e++) {
            f = new Fake();
            f.pjlink = true;
            f.console = true;
            f.type = 2;
            why = SleepSequences.sleep(f, e == 0, e == 1, () -> false);
            ok((e == 0 ? "a temperature error" : "an update at boot") + ": the STR prepare even with the flags on " + f.log,
                    why == null && f.log.equals(List.of("225", "221", "48", "248", "PM6(0,0)", "28", "27(false)")));
        }

        // the stock choice (getShutdownMode, the core's power.SleepRule) of an STR sleep: asked after the light standby
        // check, a power off sends nothing; the light standby never asks it (stock needGotoSleep skips goToSleep(100))
        boolean[] asked = {false};
        f = new Fake();
        why = SleepSequences.sleep(f, false, false, () -> { asked[0] = true; return true; });
        ok("STR sleep that stock powers off: the stock reads, the choice, no prepare " + f.log,
                why == null && asked[0] && f.log.equals(reads));
        asked[0] = false;
        f = new Fake();
        f.pjlink = true;
        why = SleepSequences.sleep(f, false, false, () -> { asked[0] = true; return true; });
        List<String> lightWant = new ArrayList<>(reads);
        lightWant.add("PM6(4,2)");
        ok("light standby: the choice is never asked, gotoSleep(4, 2) " + f.log, why != null && !asked[0] && f.log.equals(lightWant));
        asked[0] = false;
        f = new Fake();
        why = SleepSequences.sleep(f, true, false, () -> { asked[0] = true; return false; });
        ok("a temperature error: no light standby, the choice is asked, then the prepare " + f.log, why == null && asked[0]
                && f.log.equals(List.of("225", "221", "48", "248", "PM6(0,0)", "28", "27(false)")));

        String codes = read(new File(gsi, "devices/g0111/hal/codes.tsv"));
        ok("codes.tsv: PowerManager PM_GO_TO_SLEEP 6 goToSleep void(int, int) for LumenProjector",
                codes.contains("PowerManager\tPM_GO_TO_SLEEP\t6\tgoToSleep\tvoid(int, int)\tcall\tLumenProjector\t"));
        String stock = read(new File(gsi, "devices/g0111/research/aidl_codes.tsv"));
        ok("the stock X50 table has PowerManager 6 goToSleep void(int, int)", stock.contains("PowerManager\t6\tgoToSleep\tvoid(int, int)"));
        for (String r : new String[] {"PowerManager\t12\twakeUp\tint(int)", "SystemManager\t48\tgetBootMode\tint()",
                "SystemManager\t225\tgetPJlinkEnable\tboolean()", "SystemManager\t248\tgetConsoleType\tint()"}) {
            ok("the stock X50 table has " + r.replace('\t', ' '), stock.contains(r));
            String[] c = r.split("\t");
            ok("codes.tsv has " + c[0] + " " + c[1] + " " + c[2] + " for LumenProjector", codes.matches(
                    "(?s).*\n" + c[0] + "\t[A-Z_0-9]+\t" + c[1] + "\t" + c[2] + "\t[^\n]*\tLumenProjector\t.*"));
        }
        CHECK.done();
    }
}
