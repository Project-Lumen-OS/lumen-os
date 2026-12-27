// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.xgimi.serial;

import static org.lumen.menu.utils.MenuValues.onOff;
import static org.lumen.menu.utils.MenuValues.read;

import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;

import java.util.List;

/**
 * The stock serial port control page (serial_port_control_state) over the vendor console, which owns the USB to RS-232 adapter and
 * runs the command frames itself: the switch, the ID group and number, the group and all replies and master mode, every write read
 * back. After a menu change of picture mode, sound mode, light level or the HDMI game speed the menu reports it to the port as stock
 * MiddlewareManager does (setConsoleCmd). Everything on the HAL thread.
 */
public final class SerialPage {
    /** The rows of the page. */
    public static final List<FeatureId> ROWS = List.of(FeatureId.SERIAL_SWITCH, FeatureId.SERIAL_ID_GROUP, FeatureId.SERIAL_ID_NUMBER, FeatureId.SERIAL_ACK_GROUP,
            FeatureId.SERIAL_ACK_ALL, FeatureId.SERIAL_MASTER);

    private final SerialHal hal;
    private final SerialNames names;

    public SerialPage(SerialHal hal, SerialNames names) {
        this.hal = hal;
        this.names = names;
    }

    public void show(MenuState.Builder b) {
        read(b, x -> x.on(FeatureId.SERIAL_SWITCH, hal.serialOn()));
        read(b, x -> {
            SerialId id = SerialId.parse(hal.serialId());
            if (id == null) return;
            x.put(FeatureId.SERIAL_ID_GROUP, SerialId.token(id.group));
            x.put(FeatureId.SERIAL_ID_NUMBER, Integer.toString(id.number));
        });
        for (SerialFlag flag : SerialFlag.values()) read(b, x -> x.on(flag.feature, hal.serialFlag(flag)));
    }

    /** Writes one of {@link #ROWS}. Whether the vendor has the value now. */
    public boolean set(FeatureId feature, String value) throws Exception {
        if (feature == FeatureId.SERIAL_SWITCH) {
            boolean want = onOff(value);
            hal.serialOnSet(want);
            return hal.serialOn() == want;
        }
        for (SerialFlag flag : SerialFlag.values()) {
            if (flag.feature != feature) continue;
            boolean want = onOff(value);
            hal.serialFlagSet(flag, want);
            return hal.serialFlag(flag) == want;
        }
        return setId(feature, value);
    }

    private boolean setId(FeatureId feature, String value) throws Exception {
        SerialId now = SerialId.parse(hal.serialId());
        if (now == null) now = new SerialId(SerialId.DEFAULT_GROUP, 0);
        SerialId want;
        try {
            want = feature == FeatureId.SERIAL_ID_GROUP ? new SerialId(SerialId.group(value), now.number) : new SerialId(now.group, Integer.parseInt(value));
        } catch (NumberFormatException e) {
            return false;
        }
        if (!SerialId.valid(want.group, want.number)) return false;
        hal.serialIdSet(want.group, want.number);
        SerialId after = SerialId.parse(hal.serialId());
        return after != null && after.group.equals(want.group) && after.number == want.number;
    }

    /** The stock report of a change that took (MiddlewareManager sync*). */
    public void report(FeatureId feature, String value) {
        int cmd, v;
        switch (feature) {
            case PICTURE_MODE:
                cmd = SerialCommand.CMD_PICTURE_MODE;
                v = names.pictureNumber(value);
                break;
            case SOUND_MODE:
                cmd = SerialCommand.CMD_SOUND_MODE;
                v = names.soundNumber(value);
                break;
            case LAMP:
                cmd = SerialCommand.CMD_BRIGHTNESS;
                v = lightLevel(value);
                break;
            case GAME_SPEED:
                cmd = SerialCommand.CMD_SUPER_FRAME;
                v = value.startsWith(SerialConsole.SPEED_TOP) ? SerialCommand.FRAME_TOP : SerialCommand.FRAME_BASIC;
                break;
            case GAME_MODE:
                cmd = SerialCommand.CMD_SUPER_FRAME;
                v = "off".equals(value) ? SerialCommand.FRAME_OFF : -1;
                break;
            default: return;
        }
        if (v < 0) return;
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
