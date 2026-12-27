// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// Made of vendors/xgimi/apps/eyeguard/calls.tsv by ./gradlew generateHalCodes. Do not edit it: a new call is a new line there.
package org.lumen.x50.eyeguard;

import org.lumen.hal.AidlTransport;
import org.lumen.hal.GmpfFirmware;

/** Every call that this app can send. */
public enum GmpfCall implements AidlTransport.Method {
    GET_INTERFACE_VERSION(null, 0x00FFFFFF, "getInterfaceVersion", null, null),
    GET_INTERFACE_HASH(null, 0x00FFFFFE, "getInterfaceHash", null, null),
    GET_HUMAN_DETECT_MODE(GmpfIface.DISPLAY, 127, "getHumanDetectMode", null, null),
    GET_HUMAN_DETECT_ON_OFF(GmpfIface.DISPLAY, 62, "getHumanDetectOnOff", null, null),
    SET_BOOT_ANIM_STATE(GmpfIface.SYSTEM, 32, "setBootAnimState", null, null),
    GET_BOOT_ANIM_STATE(GmpfIface.SYSTEM, 33, "getBootAnimState", null, null),
    SET_SYSTEM_UI_STATE(GmpfIface.SYSTEM, 36, "setSystemUIState", null, null),
    GO_TO_BOOT_COMPLETED(GmpfIface.POWER, 2, "goToBootCompleted", null, null);

    /** Null for the two questions that every service answers. */
    final GmpfIface iface;
    public final int code;
    /** The name in the stock. */
    public final String method;
    /** What the arguments may be (org.lumen.hal.ArgSpec), null where the client alone decides. */
    final String args;
    /** The firmwares that have the call, null for one that all have. */
    public final GmpfFirmware firmware;

    GmpfCall(GmpfIface iface, int code, String method, String args, GmpfFirmware firmware) {
        this.iface = iface;
        this.code = code;
        this.method = method;
        this.args = args;
        this.firmware = firmware;
    }

    @Override public AidlTransport.Service iface() { return iface; }
    @Override public int code() { return code; }
    @Override public String method() { return method; }
    @Override public String args() { return args; }
    @Override public GmpfFirmware firmware() { return firmware; }
}
