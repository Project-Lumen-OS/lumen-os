// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuProfile;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.ResultKind;
import org.lumen.testkit.Check;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * rs30-parity-system2: the stock General / About rows of the X50 family (colour vision on Android's colour correction,
 * the system temperature from TemperatureManager 6) and the sleep timer's stock warnings (core power/SleepAlarm, TimerHost, SleepNotice).
 */
public final class SystemRowsTest {
    private static final Check CHECK = new Check("SystemRowsTest");
    static final String[] VISION = {"off", "gray", "red_green", "green_red", "blue_yellow"};

    static void ok(String what, boolean v) {
        CHECK.ok(what, v);
    }

    public static void main(String[] a) throws Exception {
        File gsi = new File(a[0]);
        // every model of the registry but the system gaps of test/family_gaps.tsv
        for (String[] m : FamilyModels.of("system")) adapter(m[1]);
        warnings();
        profiles(gsi);
        statics(gsi);
        strings(gsi);
        CHECK.done();
    }

    static void adapter(String model) {
        Mt9681FeaturesTest.Rig r = new Mt9681FeaturesTest.Rig(model);
        ok(model + ": implements the temperature, colour vision is the shared menu's own row",
                !r.f.implemented().contains(FeatureId.SETTINGS_COLOUR_VISION) && r.f.implemented().contains(FeatureId.SETTINGS_TEMPERATURE)
                        && org.lumen.menu.MenuSpec.module(FeatureId.SETTINGS_COLOUR_VISION));
        r.hal.temperature = 41;
        MenuState s = r.read();
        ok(model + ": temperature read from TemperatureManager 6 as text", "41 °C".equals(s.get(FeatureId.SETTINGS_TEMPERATURE))
                && r.hal.log.contains("getSystemTemperature()"));
        ok(model + ": the adapter reads no colour vision", s.get(FeatureId.SETTINGS_COLOUR_VISION) == null);
        r.clear();
        highAltitude(model);
        r.clear();
        ok(model + ": the temperature row takes no write, nothing set",
                r.set(FeatureId.SETTINGS_TEMPERATURE, "20 °C").kind != ResultKind.DONE
                        && r.all().stream().noneMatch(l -> l.startsWith("set")));
    }

    /** High altitude mode: SystemManager 227 / 226 on the X50 Ultra and Ultra Max (their trees), none on the RS30. */
    static void highAltitude(String model) {
        Mt9681FeaturesTest.Rig r = new Mt9681FeaturesTest.Rig(model);
        boolean stock = !FamilyModels.rs30(model);
        ok(model + ": high altitude only where the stock tree has it",
                r.f.implemented().contains(FeatureId.SETTINGS_HIGH_ALTITUDE) == stock
                        && ModelMenu.of(model).has(FeatureId.SETTINGS_HIGH_ALTITUDE) == stock);
        r.hal.highAltitude = true;
        MenuState s = r.read();
        if (!stock) {
            ok(model + ": no high altitude call, no value", s.get(FeatureId.SETTINGS_HIGH_ALTITUDE) == null
                    && !r.hal.log.contains("getHighAltitudeMode()"));
            ok(model + ": a high altitude write is refused, nothing sent", r.set(FeatureId.SETTINGS_HIGH_ALTITUDE, "off").kind
                    != ResultKind.DONE && !r.hal.log.contains("setHighAltitudeMode(false)"));
            return;
        }
        ok(model + ": high altitude read from SystemManager 227", "on".equals(s.get(FeatureId.SETTINGS_HIGH_ALTITUDE))
                && r.hal.log.contains("getHighAltitudeMode()"));
        r.clear();
        Result x = r.set(FeatureId.SETTINGS_HIGH_ALTITUDE, "off");
        ok(model + ": high altitude off = 226(false), then the read", x.kind == ResultKind.DONE
                && r.hal.log.contains("setHighAltitudeMode(false)") && "off".equals(x.after.get(FeatureId.SETTINGS_HIGH_ALTITUDE))
                && r.hal.log.indexOf("setHighAltitudeMode(false)") < r.hal.log.lastIndexOf("getHighAltitudeMode()"));
        r.clear();
        x = r.set(FeatureId.SETTINGS_HIGH_ALTITUDE, "on");
        ok(model + ": high altitude on = 226(true)", x.kind == ResultKind.DONE && r.hal.log.contains("setHighAltitudeMode(true)")
                && r.hal.highAltitude);
        r.hal.highAltitudeTakes = false;
        x = r.set(FeatureId.SETTINGS_HIGH_ALTITUDE, "off");
        ok(model + ": the vendor keeps high altitude on, the read back reports the write failed", x.kind == ResultKind.FAILED
                && "on".equals(x.after.get(FeatureId.SETTINGS_HIGH_ALTITUDE)));
    }

    static void warnings() {
        long now = 1_000_000, at = now + 15 * 60_000L;
        ok("5 minute notice at 300 s left (stock onTick 300..299)", Menu.sleepNoticeAt(at, Menu.SLEEP_WARN_BEFORE_MS, now) == at - 300_000);
        ok("seconds countdown from 10 s left (stock onTick 10..9)", Menu.sleepNoticeAt(at, Menu.SLEEP_COUNTDOWN_MS, now) == at - 10_000);
        ok("stock notice shown 10 s", Menu.SLEEP_NOTICE_MS == 10_000);
        ok("a notice already past is not set", Menu.sleepNoticeAt(now + 200_000, Menu.SLEEP_WARN_BEFORE_MS, now) == -1
                && Menu.sleepNoticeAt(now + 300_000, Menu.SLEEP_WARN_BEFORE_MS, now) == -1);
        ok("no timer, no notice", Menu.sleepNoticeAt(0, Menu.SLEEP_COUNTDOWN_MS, now) == -1);
        ok("seconds rounded up, never below 0", Menu.sleepSecondsLeft(now + 10_000, now) == 10 && Menu.sleepSecondsLeft(now + 9_001, now) == 10
                && Menu.sleepSecondsLeft(now + 9_000, now) == 9 && Menu.sleepSecondsLeft(now, now) == 0 && Menu.sleepSecondsLeft(now - 5, now) == 0);
        ok("every menu choice is longer than the notice", Arrays.stream(Menu.SLEEP_MINUTES).allMatch(m -> m == 0 || m * 60_000L > Menu.SLEEP_WARN_BEFORE_MS));
        ok("temperature text: unsigned vendor byte", "41 °C".equals(org.lumen.menu.TemperatureText.of(41)) && "200 °C".equals(org.lumen.menu.TemperatureText.of((byte) 200)));
    }

    static void profiles(File gsi) throws Exception {
        for (String c : SoundRowsTest.DEVICES) {
            MenuProfile p = Mt9681FeaturesTest.profile(gsi, c);
            ok(c + ": colour vision = off + the stock filters", p.options(FeatureId.SETTINGS_COLOUR_VISION).equals(Arrays.asList(VISION)));
            ok(c + ": temperature listed", p.has(FeatureId.SETTINGS_TEMPERATURE));
        }
    }

    static String read(File f) throws Exception {
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }

    static void statics(File gsi) throws Exception {
        File src = new File(gsi, "apps/LumenProjector/host/activity/src/org/lumen/x50/projector");
        File hal = new File(gsi, "vendors/xgimi/hal/mt9681-aidl/src/org/lumen/x50/projector");
        String timer = read(new File(gsi, "apps/LumenProjector/core/src/org/lumen/projector/power/SleepAlarm.java")), timerHost = read(new File(src, "TimerHost.java"));
        String notice = read(new File(src, "SleepNotice.java"));
        String gmpf = read(new File(hal, "Gmpf.java"));
        String calls = read(new File(hal, "GmpfCall.java"));
        String menu = read(new File(src, "X50Menu.java"));
        ok("set() drops all three alarms first", timer.contains("am.cancel(pi);\n        am.cancel(pending(c, ACTION_WARN));\n        am.cancel(pending(c, ACTION_COUNTDOWN));"));
        ok("the notice and the countdown alarms are set from the stock offsets",
                timer.contains("long warn = host.warnAt(at, now);") && timerHost.contains("return Menu.sleepNoticeAt(at, Menu.SLEEP_WARN_BEFORE_MS, now);")
                        && timer.contains("if (warn > 0) am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, warn, pending(c, ACTION_WARN));")
                        && timer.contains("long count = host.countdownAt(at, now);") && timerHost.contains("return Menu.sleepNoticeAt(at, Menu.SLEEP_COUNTDOWN_MS, now);")
                        && timer.contains("if (count > 0) am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, count, pending(c, ACTION_COUNTDOWN));"));
        ok("a warning shows only for a pending timer while on", timer.contains("if (host.mayPress(at, pm != null && pm.isInteractive())) {")
                && timer.indexOf("host.mayPress(at, pm != null") < timer.indexOf("host.notice(c, ACTION_WARN.equals(action), at);")
                && timerHost.contains("X50Menu.host(c).show(minutes ? SleepNotice.minutes(c) : SleepNotice.countdown(c, at));"));
        ok("the warning alarms never press the power key", timer.indexOf("host.press(") > timer.indexOf("if (!ACTION.equals(action)) return;"));
        ok("OK stops the timer and says so", notice.contains("if (ok) SleepAlarm.stopFromNotice(app);")
                && timer.contains("set(c, 0);\n        Family.sleepHost().stopped(c);")
                && timerHost.contains("X50Menu.host(c).note(c.getString(R.string.sleep_timer_stopped));"));
        ok("the 5 minute notice hides after the stock 10 s", notice.contains("R.string.sleep_warn_minutes), 0, Menu.SLEEP_NOTICE_MS)"));
        ok("one button only (BACK closes, the timer goes on)", notice.contains("app.getString(R.string.sleep_timer_stop), null, ok -> {"));
        ok("high altitude: SystemManager 227 / 226 behind the settings.high_altitude guard",
                gmpf.contains("extraGuard(FeatureId.SETTINGS_HIGH_ALTITUDE, \"highAltitude\");\n        return call(GmpfCall.GET_HIGH_ALTITUDE_MODE, null, Parcel::readBoolean);")
                && gmpf.contains("extraGuard(FeatureId.SETTINGS_HIGH_ALTITUDE, \"highAltitudeSet\");\n        return call(GmpfCall.SET_HIGH_ALTITUDE_MODE, p -> p.writeBoolean(on), Parcel::readBoolean);")
                && calls.contains("SET_HIGH_ALTITUDE_MODE(GmpfIface.SYSTEM, HalCodes.SM_SET_HIGH_ALTITUDE_MODE, \"setHighAltitudeMode\", \"0..1\")"));
        // 6 for the General row, 7 of sensor 5 (the red laser: signal panel, sensor card, d3499404) and 2 (the DMD: sensor card)
        ok("temperature: TemperatureManager 6 and 7 of the red laser and the DMD, read only",
                gmpf.contains("return call(GmpfCall.GET_SYSTEM_TEMPERATURE, null, Parcel::readByte);")
                && gmpf.contains("return call(GmpfCall.GET_TEMPERATURE_FROM_SENSOR, p -> p.writeByte(RED_LASER_SENSOR), Parcel::readByte);")
                && gmpf.contains("private static final byte RED_LASER_SENSOR = 5;")
                && gmpf.contains("return call(GmpfCall.GET_TEMPERATURE_FROM_SENSOR, p -> p.writeByte(DMD_SENSOR), Parcel::readByte);")
                && gmpf.contains("private static final byte DMD_SENSOR = 2;")
                && calls.contains("GET_SYSTEM_TEMPERATURE(GmpfIface.TEMPERATURE, HalCodes.TM_GET_SYSTEM_TEMPERATURE, \"getSystemTemperature\", \"-\")")
                && calls.contains("GET_TEMPERATURE_FROM_SENSOR(GmpfIface.TEMPERATURE, HalCodes.TM_GET_TEMPERATURE_FROM_SENSOR, \"getTemperatureFromSensor\", \"2|5\")")
                && Check.count(calls, "GmpfIface.TEMPERATURE") == 2);
        ok("colour vision: no copy in the X50 app (lumen-menu ModuleScreens reads and writes lumen-system ColourVision)",
                !menu.contains("ColourVision"));
    }

    static String value(File f, String name) throws Exception {
        Matcher m = Pattern.compile("<string name=\"" + name + "\">([^<]*)</string>").matcher(org.lumen.testkit.Check.strings(f));
        return m.find() ? m.group(1) : null;
    }

    static void strings(File gsi) throws Exception {
        File res = new File(gsi, "apps/LumenProjector/host/activity/res");
        String[] dirs = res.list((d, n) -> n.equals("values") || n.startsWith("values-"));
        Arrays.sort(dirs);
        ok("18 locales", dirs.length == 18);
        for (String d : dirs) {
            File mine = new File(res, d + "/strings_sleep.xml");
            File common = new File(gsi, "apps/LumenProjector/core/res/" + d + "/strings_power.xml");
            String sec = value(mine, "sleep_warn_seconds");
            ok(d + ": both warnings, the countdown with its number", value(mine, "sleep_warn_minutes") != null && sec != null && sec.contains("%1$d"));
            ok(d + ": button and note = the common power_timer_cancel / power_timer_canceled",
                    value(common, "power_timer_cancel") != null && value(common, "power_timer_cancel").equals(value(mine, "sleep_timer_stop"))
                            && value(common, "power_timer_canceled").equals(value(mine, "sleep_timer_stopped")));
        }
    }
}
