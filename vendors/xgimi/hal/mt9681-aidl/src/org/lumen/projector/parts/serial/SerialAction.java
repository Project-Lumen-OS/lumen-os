// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.serial;

/**
 * What a serial console event asks for, by its stock prefix (newsettings ConstantSerialPortControl RS232COMMAND_*), in
 * the order SerialPortControlFactory tests them. The vendor runs the frame itself and posts the event for the side the
 * Android apps own: the source, the input list, the menu values, the resets.
 */
enum SerialAction {
    SOURCE("01:"),
    INPUT_LIST("02:0"),
    BRIGHTNESS("05:"),
    PICTURE_MODE("03:"),
    SOUND_MODE("04:"),
    RESET("06:"),
    RESET_PICTURES("10:"),
    SUPER_FRAME("0E:"),
    SETTINGS_SYNC("11:");

    final String prefix;

    SerialAction(String prefix) { this.prefix = prefix; }
}
