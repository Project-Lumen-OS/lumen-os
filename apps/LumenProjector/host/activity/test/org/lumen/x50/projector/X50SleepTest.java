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
 * x50-str-1126: the vendor half of the stock sleep on the X50 family. Stock services.jar (G0111 1.3.38, also G0082 and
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
        File src = new File(app, "src/org/lumen/x50/projector");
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

        String appSrc = read(new File(src, "App.java"));
        int off = appSrc.indexOf("Intent.ACTION_SCREEN_OFF.equals(i.getAction())");
        int on = appSrc.indexOf("Intent.ACTION_SCREEN_ON.equals(i.getAction())");
        ok("App SCREEN_OFF runs the vendor sleep (X50Sleep.onScreenOff)",
                off > 0 && on > off && appSrc.substring(off, on).contains("X50Sleep.onScreenOff(c);"));

        int onEnd = appSrc.indexOf("}", on);
        ok("App SCREEN_ON gives the light back after a sleep with no STR (X50Sleep.onScreenOn)",
                on > 0 && appSrc.substring(on, onEnd).contains("X50Sleep.onScreenOn(c);"));

        String sleep = read(new File(src, "X50Sleep.java"));
        ok("X50 App: the vendor step of a Lumen sleep is X50Sleep.beforeSleep (stock order, cec-fix-1127)",
                appSrc.contains("org.lumen.hdmi.SleepSource.setVendorPrepare(X50Sleep::beforeSleep);"));
        File st = new File(src, "Standby.java");
        String standby = read(st.exists() ? st : new File(gsi, "apps/LumenProjector/host/activity/src/org/lumen/x50/projector/Standby.java"));
        ok("Standby.press: <Active Source> and the vendor step before the power key",
                standby.indexOf("SleepSource.beforeSleep(sApp)") > 0
                        && standby.indexOf("SleepSource.beforeSleep(sApp)") < standby.indexOf("sendKeyDownUpSync(KeyEvent.KEYCODE_POWER)"));
        int bs = sleep.indexOf("static void beforeSleep(Context c)");
        ok("X50Sleep.beforeSleep: STR only (the light standby stays at SCREEN_OFF), the prepare, a bounded wait",
                bs > 0 && sleep.indexOf("SleepSequences.lightStandby(g, temperatureErr, otaOnBoot) != null) return;", bs) > 0
                        && sleep.indexOf("SleepSequences.prepare(g);", bs) > 0 && sleep.indexOf("done.await(BEFORE_WAIT_MS", bs) > 0);
        int so = sleep.indexOf("static void onScreenOff(Context c)");
        ok("X50Sleep.onScreenOff: a prepare sent before the sleep is not sent again",
                so > 0 && sleep.indexOf("if (sPrepared) {", so) > 0
                        && sleep.indexOf("if (sPrepared) {", so) < sleep.indexOf("SleepSequences.sleep(g, temperatureErr, otaOnBoot, ", so));
        ok("X50Sleep: no STR since the prepare (suspend_stats success unchanged) -> the stock relight, else nothing",
                sleep.contains("/sys/power/suspend_stats/success") && sleep.contains("LightSequences.on(g);")
                        && sleep.contains("!before.equals(now)) return;"));
        ok("X50Sleep: the stock light standby: the vendor props, music muted, a wake lock until the wake, state in prefs",
                sleep.contains("SleepSequences.sleep(g, temperatureErr, otaOnBoot, () -> stockPowerOff(c, \"screen off\"))")
                        && sleep.contains("\"sys.xgimi.xrm.temperature_err\", false")
                        && sleep.contains("SystemProperties.getInt(\"xgimi.ota.update.onboot\", 0) == 2")
                        && sleep.contains("music(c, AudioManager.ADJUST_MUTE)") && sleep.contains("sLight.acquire();")
                        && sleep.contains("putBoolean(LIGHT, true)") && sleep.contains("createDeviceProtectedStorageContext()"));
        int wake = sleep.indexOf("static void onScreenOn(");
        ok("X50Sleep: the end of the light standby as stock SleepThread: wakeUp(2), music unmuted, the light, the lock released",
                wake > 0 && sleep.indexOf("g.lightWake();", wake) > 0
                        && sleep.indexOf("music(c, AudioManager.ADJUST_UNMUTE)", wake) > sleep.indexOf("g.lightWake();", wake)
                        && sleep.indexOf("sLight.release()", wake) > 0 && sleep.indexOf("putBoolean(LIGHT, false)", wake) > 0
                        && sleep.indexOf("HalThread.post(", wake) > 0 && sleep.indexOf("HalThread.post(", wake) < sleep.indexOf("prefs(c).getBoolean(LIGHT", wake));
        ok("X50Sleep: one partial wakelock with a timeout around the HAL job, released in finally",
                sleep.contains("PARTIAL_WAKE_LOCK") && sleep.contains(".acquire(HOLD_MS)") && sleep.contains("finally")
                        && sleep.contains(".release()") && sleep.contains("SleepSequences.sleep(g"));
        ok("X50Sleep: on the HAL thread", sleep.contains("HalThread.post("));

        String gmpf = read(new File(src, "Gmpf.java"));
        int v = gmpf.indexOf("public void vendorSleep()");
        ok("Gmpf.vendorSleep sends PowerManager goToSleep with the two fixed ints",
                v > 0 && gmpf.substring(v, Math.min(gmpf.length(), v + 300)).contains(
                        "call(GmpfCall.GO_TO_SLEEP, p -> { p.writeInt(SleepHal.MODE_STR); p.writeInt(SleepHal.TYPE_PREPARE); }, p -> null)"));
        ok("Gmpf implements SleepHal", gmpf.matches("(?s).*final class Gmpf extends AidlTransport<GmpfCall> implements[^{]*SleepHal.*"));

        String call = read(new File(src, "GmpfCall.java"));
        int l = gmpf.indexOf("public void lightSleep()");
        ok("Gmpf.lightSleep sends goToSleep(4, 2)", l > 0 && gmpf.substring(l, Math.min(gmpf.length(), l + 300)).contains(
                "call(GmpfCall.GO_TO_SLEEP, p -> { p.writeInt(SleepHal.MODE_LIGHT); p.writeInt(SleepHal.TYPE_LIGHT); }, p -> null)"));
        ok("Gmpf.lightWake sends wakeUp(2)", gmpf.contains("call(GmpfCall.WAKE_UP, p -> p.writeInt(SleepHal.WAKE_LIGHT), Parcel::readInt)"));
        ok("GmpfCall: goToSleep 0,0 and 4,2 only, wakeUp 2 only, the three stock reads",
                call.contains("GO_TO_SLEEP(GmpfIface.POWER, HalCodes.PM_GO_TO_SLEEP, \"goToSleep\", \"0,0;4,2\")")
                        && call.contains("WAKE_UP(GmpfIface.POWER, HalCodes.PM_WAKE_UP, \"wakeUp\", \"2\")")
                        && call.contains("GET_BOOT_MODE(GmpfIface.SYSTEM, HalCodes.SM_GET_BOOT_MODE, \"getBootMode\", \"-\")")
                        && call.contains("GET_PJLINK_ENABLE(GmpfIface.SYSTEM, HalCodes.SM_GET_PJLINK_ENABLE, \"getPJlinkEnable\", \"-\")")
                        && call.contains("GET_CONSOLE_TYPE(GmpfIface.SYSTEM, HalCodes.SM_GET_CONSOLE_TYPE, \"getConsoleType\", \"-\")"));
        String iface = read(new File(src, "GmpfIface.java"));
        ok("GmpfIface.POWER = xgimi.hardware.gmpf.IPowerManager", iface.contains("POWER(\"xgimi.hardware.gmpf.IPowerManager\")"));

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
