// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.serial;

import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.ResultKind;
import org.lumen.projector.panel.MenuTokens;
import org.lumen.projector.panel.Mt9681Rows;
import org.lumen.projector.panel.RowsEnv;

import static org.lumen.menu.utils.MenuValues.onOff;
import static org.lumen.menu.utils.MenuValues.read;

/**
 * The stock serial port control page (X50 Ultra, Ultra Max, TITAN: serial_port_control_state_diana) over the vendor
 * console, which owns the USB to RS-232 adapter and runs the command frames itself: the switch (SystemManager 220 /
 * 221), the ID group and number (208 / 209), the group and all replies (210..213) and master mode (218 / 219), every
 * write read back. After a menu change of picture mode, sound mode, light level or the HDMI game speed the menu reports
 * it to the port as stock MiddlewareManager does (setConsoleCmd 230).
 */
final class SerialRows extends Mt9681Rows {
    /** Called on the HAL thread after the switch went on: the event listener registers (SerialPort). */
    static volatile Runnable onEnabled;

    private final SerialHal hal;

    SerialRows(RowsEnv env, SerialHal hal) {
        super(env);
        this.hal = hal;
    }

    @Override public void readRows(MenuState.Builder b) {
        if (!features.contains(FeatureId.SETTINGS_SERIAL)) return;
        read(b, x -> x.on(FeatureId.SERIAL_SWITCH, hal.serialOn()));
        read(b, x -> {
            SerialId id = SerialId.parse(hal.serialId());
            if (id == null) return;
            x.put(FeatureId.SERIAL_ID_GROUP, SerialId.token(id.group));
            x.put(FeatureId.SERIAL_ID_NUMBER, Integer.toString(id.number));
        });
        read(b, x -> x.on(FeatureId.SERIAL_ACK_GROUP, hal.serialFlag(SerialFlag.ACK_GROUP)));
        read(b, x -> x.on(FeatureId.SERIAL_ACK_ALL, hal.serialFlag(SerialFlag.ACK_ALL)));
        read(b, x -> x.on(FeatureId.SERIAL_MASTER, hal.serialFlag(SerialFlag.MASTER)));
    }

    @Override public Result set(FeatureId feature, String value) throws Exception {
        if (!features.contains(FeatureId.SETTINGS_SERIAL)) return null;
        if (FeatureId.SERIAL_SWITCH == feature) {
            boolean want = onOff(value);
            hal.serialOnSet(want);
            boolean ok = hal.serialOn() == want;
            Runnable r = onEnabled;
            if (ok && want && r != null) r.run();
            return check(ok);
        }
        SerialFlag flag = FeatureId.SERIAL_ACK_GROUP == feature ? SerialFlag.ACK_GROUP
                : FeatureId.SERIAL_ACK_ALL == feature ? SerialFlag.ACK_ALL
                : FeatureId.SERIAL_MASTER == feature ? SerialFlag.MASTER : null;
        if (flag != null) {
            boolean want = onOff(value);
            hal.serialFlagSet(flag, want);
            return check(hal.serialFlag(flag) == want);
        }
        if (FeatureId.SERIAL_ID_GROUP != feature && FeatureId.SERIAL_ID_NUMBER != feature) return null;
        SerialId now = SerialId.parse(hal.serialId());
        if (now == null) now = new SerialId(SerialId.DEFAULT_GROUP, 0);
        SerialId want;
        try {
            want = FeatureId.SERIAL_ID_GROUP == feature ? new SerialId(SerialId.group(value), now.number)
                    : new SerialId(now.group, Integer.parseInt(value));
        } catch (NumberFormatException e) {
            return check(false);
        }
        if (!SerialId.valid(want.group, want.number)) return check(false);
        hal.serialIdSet(want.group, want.number);
        SerialId after = SerialId.parse(hal.serialId());
        return check(after != null && after.group.equals(want.group) && after.number == want.number);
    }

    /** The stock report of a menu change to the port (MiddlewareManager sync*), after a write that took. */
    @Override public void reported(FeatureId feature, String value, Result r) {
        if (r == null || r.kind != ResultKind.DONE || !features.contains(FeatureId.SETTINGS_SERIAL)) return;
        int cmd = -1, v = -1;
        if (FeatureId.PICTURE_MODE == feature) {
            cmd = SerialCommand.CMD_PICTURE_MODE;
            v = env.menu.pictureId(value);
        } else if (FeatureId.SOUND_MODE == feature) {
            cmd = SerialCommand.CMD_SOUND_MODE;
            v = MenuTokens.soundValue(value);
        } else if (FeatureId.LAMP == feature) {
            cmd = SerialCommand.CMD_BRIGHTNESS;
            v = lightLevel(value);
        } else if (FeatureId.GAME_SPEED == feature) {
            cmd = SerialCommand.CMD_SUPER_FRAME;
            v = "top_speed".equals(value) ? SerialCommand.FRAME_TOP : SerialCommand.FRAME_BASIC;
        } else if (FeatureId.GAME_MODE == feature && "off".equals(value)) {
            cmd = SerialCommand.CMD_SUPER_FRAME;
            v = SerialCommand.FRAME_OFF;
        }
        if (cmd < 0 || v < 0) return;
        try {
            hal.serialSync(cmd, v);
        } catch (Exception e) {
            // the report is best effort, as on stock (its result is only logged there)
        }
    }

    private static int lightLevel(String value) {
        try {
            int n = Integer.parseInt(value.trim());
            return n >= SerialCommand.LIGHT_MIN && n <= SerialCommand.LIGHT_MAX ? n : -1;
        } catch (RuntimeException e) {
            return -1;
        }
    }
}
