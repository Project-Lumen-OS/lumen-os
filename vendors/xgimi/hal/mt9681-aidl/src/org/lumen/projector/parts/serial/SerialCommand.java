// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.serial;

/**
 * One serial console event of the vendor (SystemManager callback event 29, text "CC:V"), read as stock
 * SerialPortControlFactory reads it: the input list is the exact text "02:0", every other command a prefix and a
 * decimal value (an event without a number is dropped). Plain Java, host-tested (SerialCommandTest).
 */
final class SerialCommand {
    /** SerialPortControlRepository.SYSTEM_EVENT_CONSOLE. */
    static final int EVENT_CONSOLE = 29;
    /** CommandSignalSource: HDMI 1..3, HDBaseT 10, USB 20 (the stock page switches HDMI only: USB does nothing). */
    static final int HDBASE_T = 10, USB = 20;
    /** The light level the stock page sets: 1..10 (BrightnessViewModel.setLedLevel, coerceIn(1, 10)). */
    static final int LIGHT_MIN = 1, LIGHT_MAX = 10;
    /** The reset values: 0 = reset and clear data, 1 = reset keeping the apps (MiddlewareManager). */
    static final int RESET_CLEAR_DATA = 0, RESET_KEEP_APPS = 1;
    /** The super frame values: 0 off, 1 basic high refresh, 2 top speed (the HDMI game mode). */
    static final int FRAME_OFF = 0, FRAME_BASIC = 1, FRAME_TOP = 2;
    /** setConsoleCmd commands of the stock menu's reports (MiddlewareManager CMD_KEY_*, CMD_SUPER_FRAME). */
    static final int CMD_PICTURE_MODE = 3, CMD_SOUND_MODE = 4, CMD_BRIGHTNESS = 5, CMD_SUPER_FRAME = 14;

    final SerialAction action;
    final int value;

    SerialCommand(SerialAction action, int value) {
        this.action = action;
        this.value = value;
    }

    static SerialCommand parse(String text) {
        if (text == null) return null;
        if (text.startsWith(SerialAction.SOURCE.prefix)) return number(SerialAction.SOURCE, text);
        if (text.equals(SerialAction.INPUT_LIST.prefix)) return new SerialCommand(SerialAction.INPUT_LIST, 0);
        for (SerialAction a : SerialAction.values()) {
            if (a != SerialAction.SOURCE && a != SerialAction.INPUT_LIST && text.startsWith(a.prefix)) return number(a, text);
        }
        return null;
    }

    private static SerialCommand number(SerialAction a, String text) {
        try {
            return new SerialCommand(a, Integer.parseInt(text.substring(a.prefix.length()).trim()));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** The HDMI port of a source command, -1 for HDBaseT, USB and anything else (the stock page switches none of them). */
    int hdmiPort() {
        return action == SerialAction.SOURCE && value >= 1 && value <= 3 ? value : -1;
    }

    /** The light level of a brightness command, clamped as the stock page does. */
    int light() {
        return Math.max(LIGHT_MIN, Math.min(LIGHT_MAX, value));
    }

    @Override public String toString() { return action + ":" + value; }
}
