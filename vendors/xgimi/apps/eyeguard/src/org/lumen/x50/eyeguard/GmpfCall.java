// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
/*
 * GmpfCall: the allow list (every transaction the app can produce) of LumenEyeGuard (Gmpf.java), a top-level type since the HAL codes became HalCodes constants
 * (devices/g0111/hal/codes.tsv). Each code is a HalCodes constant; the rules of the packages (./gradlew :image-plan:appRules) prove that it is the stock method named here.
 */
package org.lumen.x50.eyeguard;

import org.lumen.hal.AidlTransport;


/** Every transaction this app can produce (= research/allowed_x50eyeguard.tsv). */
enum GmpfCall implements AidlTransport.Method {
    GET_INTERFACE_VERSION(null, HalCodes.META_GET_INTERFACE_VERSION, "getInterfaceVersion"),
    GET_INTERFACE_HASH(null, HalCodes.META_GET_INTERFACE_HASH, "getInterfaceHash"),
    GET_HUMAN_DETECT_MODE(GmpfIface.DISPLAY, HalCodes.DM_GET_HUMAN_DETECT_MODE, "getHumanDetectMode"),
    GET_HUMAN_DETECT_ON_OFF(GmpfIface.DISPLAY, HalCodes.DM_GET_HUMAN_DETECT_ON_OFF, "getHumanDetectOnOff"),
    SET_BOOT_ANIM_STATE(GmpfIface.SYSTEM, HalCodes.SM_SET_BOOT_ANIM_STATE, "setBootAnimState"),
    GET_BOOT_ANIM_STATE(GmpfIface.SYSTEM, HalCodes.SM_GET_BOOT_ANIM_STATE, "getBootAnimState"),
    SET_SYSTEM_UI_STATE(GmpfIface.SYSTEM, HalCodes.SM_SET_SYSTEM_UI_STATE, "setSystemUIState"),
    GO_TO_BOOT_COMPLETED(GmpfIface.POWER, HalCodes.PM_GO_TO_BOOT_COMPLETED, "goToBootCompleted");

    final GmpfIface iface;
    final int code;
    final String method;

    GmpfCall(GmpfIface iface, int code, String method) {
        this.iface = iface;
        this.code = code;
        this.method = method;
    }

    @Override public AidlTransport.Service iface() { return iface; }
    @Override public int code() { return code; }
    @Override public String method() { return method; }
}
