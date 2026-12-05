// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;
import org.lumen.menu.ResultKind;
import org.lumen.testkit.Check;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * rs232-parental: the stock serial port control page of the X50 Ultra, Ultra Max and TITAN (SystemManager 208..221),
 * none on the RS30; the console events as stock SerialPortControlFactory reads them; the reports of menu changes to the
 * port (setConsoleCmd 230, MiddlewareManager sync*).
 */
public final class SerialTest {
    private static final Check CHECK = new Check("SerialTest");

    static void ok(String what, boolean v) { CHECK.ok(what, v); }

    public static void main(String[] a) throws Exception {
        File gsi = new File(a[0]);
        // every model of the registry but the serial gaps of test/family_gaps.tsv
        for (String[] m : FamilyModels.of("serial")) rows(m[1]);
        commands();
        ids();
        statics(gsi);
        CHECK.done();
    }

    static void rows(String model) {
        X50FeaturesTest.Rig r = new X50FeaturesTest.Rig(model);
        boolean stock = !FamilyModels.rs30(model);
        ok(model + ": the serial page only where the stock tree has it", r.f.implemented().contains(FeatureId.SERIAL_SWITCH) == stock
                && ModelMenu.of(model).has(FeatureId.SETTINGS_SERIAL) == stock);
        r.hal.serialOn = true;
        r.hal.serialId = "C,7";
        r.hal.serialFlags.add(SerialFlag.ACK_ALL);
        MenuState s = r.read();
        if (!stock) {
            ok(model + ": no console call, no value", s.get(FeatureId.SERIAL_SWITCH) == null
                    && r.hal.log.stream().noneMatch(l -> l.contains("Console")));
            ok(model + ": a serial write is refused, nothing sent", r.set(FeatureId.SERIAL_SWITCH, "off").kind != ResultKind.DONE
                    && !r.hal.log.contains("setConsoleEnable(false)"));
            r.clear();
            r.set(FeatureId.PICTURE_MODE, r.f.implemented().contains(FeatureId.PICTURE_MODE) ? "ai" : "ai");
            ok(model + ": no report to a port the model has not", r.hal.serialSyncs.isEmpty());
            return;
        }
        ok(model + ": the switch, ID and flags read", "on".equals(s.get(FeatureId.SERIAL_SWITCH))
                && "c".equals(s.get(FeatureId.SERIAL_ID_GROUP)) && "7".equals(s.get(FeatureId.SERIAL_ID_NUMBER))
                && "on".equals(s.get(FeatureId.SERIAL_ACK_ALL)) && "off".equals(s.get(FeatureId.SERIAL_ACK_GROUP))
                && "off".equals(s.get(FeatureId.SERIAL_MASTER)));
        r.clear();
        ok(model + ": switch off = setConsoleEnable(false), then the read", r.set(FeatureId.SERIAL_SWITCH, "off").kind == ResultKind.DONE
                && r.hal.log.indexOf("setConsoleEnable(false)") >= 0
                && r.hal.log.lastIndexOf("getConsoleEnable()") > r.hal.log.indexOf("setConsoleEnable(false)"));
        r.clear();
        ok(model + ": the group keeps the number", r.set(FeatureId.SERIAL_ID_GROUP, "z").kind == ResultKind.DONE
                && r.hal.log.contains("setConsoleID(Z, 7)") && "Z,7".equals(r.hal.serialId));
        ok(model + ": the number keeps the group", r.set(FeatureId.SERIAL_ID_NUMBER, "20").kind == ResultKind.DONE
                && r.hal.log.contains("setConsoleID(Z, 20)"));
        r.clear();
        ok(model + ": a number past 20 is refused, nothing sent", r.set(FeatureId.SERIAL_ID_NUMBER, "21").kind != ResultKind.DONE
                && r.hal.log.stream().noneMatch(l -> l.startsWith("setConsoleID")));
        ok(model + ": a group past z is refused", r.set(FeatureId.SERIAL_ID_GROUP, "aa").kind != ResultKind.DONE
                && r.hal.log.stream().noneMatch(l -> l.startsWith("setConsoleID")));
        for (SerialFlag f : SerialFlag.values()) {
            r.clear();
            ok(model + ": " + f + " on, then the read", r.set(f.feature, "on").kind == ResultKind.DONE
                    && r.hal.log.contains("set" + f + "(true)") && r.hal.serialFlags.contains(f));
        }
        r.clear();
        r.set(FeatureId.LAMP, "6");
        ok(model + ": a light level change is reported as setConsoleCmd(5, 6)", r.hal.serialSyncs.contains("5:6"));
        r.clear();
        r.hal.serialSyncs.clear();
        r.set(FeatureId.SERIAL_MASTER, "off");
        ok(model + ": the page's own rows report nothing", r.hal.serialSyncs.isEmpty());
    }

    static void commands() {
        SerialCommand c = SerialCommand.parse("01:2");
        ok("01:2 = HDMI 2", c != null && c.action == SerialAction.SOURCE && c.hdmiPort() == 2);
        ok("01:20 (USB) and 01:10 (HDBaseT) switch nothing", SerialCommand.parse("01:20").hdmiPort() == -1
                && SerialCommand.parse("01:10").hdmiPort() == -1);
        ok("02:0 = the input list, exactly", SerialCommand.parse("02:0").action == SerialAction.INPUT_LIST
                && SerialCommand.parse("02:1") == null);
        ok("05:15 = light 10 (stock coerceIn 1..10), 05:0 = 1", SerialCommand.parse("05:15").light() == 10
                && SerialCommand.parse("05:0").light() == 1);
        ok("03:35 = picture mode 35", SerialCommand.parse("03:35").action == SerialAction.PICTURE_MODE
                && SerialCommand.parse("03:35").value == 35);
        ok("04:3 = sound mode 3", SerialCommand.parse("04:3").action == SerialAction.SOUND_MODE);
        ok("06:0 = reset with data, 06:1 keeping the apps", SerialCommand.parse("06:0").value == SerialCommand.RESET_CLEAR_DATA
                && SerialCommand.parse("06:1").value == SerialCommand.RESET_KEEP_APPS);
        ok("10:0 = reset every picture mode", SerialCommand.parse("10:0").action == SerialAction.RESET_PICTURES);
        ok("0E:2 = top speed", SerialCommand.parse("0E:2").action == SerialAction.SUPER_FRAME
                && SerialCommand.parse("0E:2").value == SerialCommand.FRAME_TOP);
        ok("11:3 = settings sync", SerialCommand.parse("11:3").action == SerialAction.SETTINGS_SYNC);
        ok("no number = dropped (stock toIntOrNull)", SerialCommand.parse("05:x") == null && SerialCommand.parse("03:") == null);
        ok("unknown and null = dropped", SerialCommand.parse("99:1") == null && SerialCommand.parse(null) == null);
        ok("TITAN picture mode 35 is its standard", "standard".equals(ModelMenu.TITAN.pictureToken(35)));
    }

    static void ids() {
        ok("A..Z and 0..20 offered", SerialId.groups().length == 26 && "z".equals(SerialId.groups()[25])
                && "Z".equals(SerialId.group("z")) && SerialId.group("1") == null
                && SerialId.numbers().length == 21 && "20".equals(SerialId.numbers()[20]));
        ok("\"B,4\" read", SerialId.parse("B,4") != null && SerialId.parse("B,4").number == 4);
        ok("bad texts read as nothing", SerialId.parse("") == null && SerialId.parse("A") == null
                && SerialId.parse("A,x") == null && SerialId.parse("A,21") == null && SerialId.parse(null) == null);
    }

    static void statics(File gsi) throws Exception {
        String json = new String(Files.readAllBytes(new File(gsi, "devices/g0111/menu.json").toPath()), StandardCharsets.UTF_8);
        // the number list is "ordered" (menu.json, qmenu-wrap-1202): its arrows stop at 0 and 20
        ok("the X50 profile offers A..Z and 0..20", json.contains("\"serial.id_group\": {\"options\": [\"a\"")
                && json.contains("\"serial.id_number\": {\"options\": [\"0\"")
                && json.contains("\"19\", \"20\"], \"ordered\": true}"));
        String rs30 = new String(Files.readAllBytes(new File(gsi, "devices/g0155/menu.json").toPath()), StandardCharsets.UTF_8);
        ok("the RS30 profile has no serial page", !rs30.contains("serial."));
        String serial = new String(Files.readAllBytes(new File(gsi, "vendors/xgimi/hal/mt9681-aidl/src/org/lumen/x50/projector/X50Serial.java").toPath()),
                StandardCharsets.UTF_8);
        ok("events only through the menu's own writes and the Source key", serial.contains("setConfirmed(id, value")
                && serial.contains("SourceKey.openPort(ctx, c.hdmiPort()") && !serial.contains("hal."));
    }
}
