// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.jmgo.shark;

/**
 * The allow list of the calls Lumen makes on JMGO's vendor HAL (shark): the only type {@link Shark} accepts. Each row
 * is a stock call of hippo's SharkClient by its client and method name, with the function id and wire of
 * vendors/jmgo/hal-tables/shark/functions.tsv (SharkCallTest keeps the two equal). Module 0 and an empty key for
 * every row, as stock on a DLP unit.
 */
public enum SharkCall {
    /** DisplayClient.setEnable: the DLP light on (1) or off (0); stock DlpDisplayPolicy.setEnable */
    DISPLAY_SET_ENABLE("Display", "setEnable", 205, SharkWire.PUT_INT),
    /** DisplayClient.isEnable: 1 while the DLP light is on; stock DlpDisplayPolicy.setEnable(false, force) checks it */
    DISPLAY_IS_ENABLE("Display", "isEnable", 205, SharkWire.GET_INT),
    /** DisplayClient.setActuatorEnable: the DLP actuator on (1) or off (0); stock PowerPolicy onSleep / onWakeUp */
    DISPLAY_SET_ACTUATOR_ENABLE("Display", "setActuatorEnable", 470, SharkWire.PUT_INT);

    /** module of every call (stock SharkClient: SharkClientNativeWrapper.putInt(0, id, null, v)) */
    public static final int MODULE = 0;

    public final String client;
    public final String method;
    public final int id;
    public final SharkWire wire;

    SharkCall(String client, String method, int id, SharkWire wire) {
        this.client = client;
        this.method = method;
        this.id = id;
        this.wire = wire;
    }
}
