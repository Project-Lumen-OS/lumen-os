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

/**
 * rs30-parity-system2: the stock General / About rows of the X50 family (colour vision on Android's colour correction,
 * the system temperature from TemperatureManager 6).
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
        temperature();
        profiles(gsi);
        statics(gsi);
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

    static void temperature() {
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
        String gmpf = read(new File(hal, "Gmpf.java"));
        String calls = read(new File(hal, "GmpfCall.java"));
        String menu = read(new File(src, "X50Menu.java"));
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
}
