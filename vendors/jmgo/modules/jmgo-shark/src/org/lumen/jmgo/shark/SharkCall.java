// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.jmgo.shark;

/**
 * The allow list of the calls Lumen makes on JMGO's vendor HAL (shark): the only type {@link Shark} accepts. Each row
 * is a stock call of hippo's SharkClient by its client and method name, with the function id and wire of
 * vendors/jmgo/hal-tables/shark/functions.tsv (SharkCallTest keeps the two equal). Module 0 for every row, as stock on a DLP unit, and an
 * empty key for all but the voltages. The one node that Lumen reads through the vendor is a row too, {@link #GPIO_GET_VALUE}: its id is a pin.
 */
public enum SharkCall {
    /** DisplayClient.setEnable: the DLP light on (1) or off (0); stock DlpDisplayPolicy.setEnable */
    DISPLAY_SET_ENABLE("Display", "setEnable", 205, SharkWire.PUT_INT),
    /** DisplayClient.isEnable: 1 while the DLP light is on; stock DlpDisplayPolicy.setEnable(false, force) checks it */
    DISPLAY_IS_ENABLE("Display", "isEnable", 205, SharkWire.GET_INT),
    /** DisplayClient.setActuatorEnable: the DLP actuator on (1) or off (0); stock PowerPolicy onSleep / onWakeUp */
    DISPLAY_SET_ACTUATOR_ENABLE("Display", "setActuatorEnable", 208, SharkWire.PUT_INT),
    /** DisplayClient.setLsrEnable: the lasers alone, without the chip; stock DlpDisplayPolicy for "picture off" (its messages 110 and 111) */
    DISPLAY_SET_LSR_ENABLE("Display", "setLsrEnable", 215, SharkWire.PUT_INT),
    /** DisplayClient.getLsrEnable: 1 while the lasers are on; stock JmGODlpManagerService */
    DISPLAY_GET_LSR_ENABLE("Display", "getLsrEnable", 215, SharkWire.GET_INT),
    /** DisplayClient.setBrightness: the currents of the lasers; stock BaseDisplayPolicy.setBrightnessWithHook */
    DISPLAY_SET_BRIGHTNESS("Display", "setBrightness", 201, SharkWire.PUT_STRING),
    /** DisplayClient.getBrightness: the currents now; stock DlpDisplayPolicy.getRealBrightnessValue */
    DISPLAY_GET_BRIGHTNESS("Display", "getBrightness", 201, SharkWire.GET_STRING),
    /** DisplayClient.setFreeze: the picture stands still (1) while it is turned; stock DlpDevicePolicy.setProjectionModelImpl */
    DISPLAY_SET_FREEZE("Display", "setFreeze", 204, SharkWire.PUT_INT),
    /** DisplayClient.isFreeze: 0 or 1, and -1 while the chip starts; stock BaseDisplayPolicy.getFreeze */
    DISPLAY_IS_FREEZE("Display", "isFreeze", 204, SharkWire.GET_INT),
    /** DisplayClient.setFlip: how the picture stands; stock DlpDisplayPolicy.setFlip */
    DISPLAY_SET_FLIP("Display", "setFlip", 202, SharkWire.PUT_INT),
    /** DisplayClient.getFlip */
    DISPLAY_GET_FLIP("Display", "getFlip", 202, SharkWire.GET_INT),
    /** AmpClient.setChannelSwitch: left and right changed (1) under the ceiling; stock DlpDevicePolicy.setProjectionModelImpl */
    AMP_SET_CHANNEL_SWITCH("Amp", "setChannelSwitch", 261, SharkWire.PUT_INT),
    /** IIOClient.getVoltages: what a converter of the board (the key) measures on a channel; stock TemperaturePolicy over JmGONodesHelper.getSarAdcLevelMux */
    IIO_GET_VOLTAGES("IIO", "getVoltages", 530, SharkWire.GET_INT_ARRAY),
    /** FanClient.setDuty: how fast each fan turns, in per cent; stock GeneralFanPolicy.setFanSpeed */
    FAN_SET_DUTY("Fan", "setDuty", 230, SharkWire.PUT_INT_ARRAY),
    /** FanClient.getTachometer: one number for each fan, 0 for one that stands still; stock GeneralFanPolicy.getFanStatus */
    FAN_GET_TACHOMETER("Fan", "getTachometer", 233, SharkWire.GET_INT_ARRAY),
    /** GpioClient.getValue of the pin at the open end of the second iris; stock SingleOptMotorDevice over MotorDevice.getBorderStatus */
    GPIO_GET_VALUE("Gpio", "getValue", 1023, SharkWire.READ_SYSFS),
    /** DisplayClient.getVersion: the firmware of the light engine, as 6.0.0; stock TemperaturePolicy.isDmdTemperatureByDlp */
    DISPLAY_GET_VERSION("Display", "getVersion", 212, SharkWire.GET_STRING),
    /** DisplayClient.setFunctionParam: which of its functions the light engine answers for next; stock BaseDisplayPolicy.getFunctionParam */
    DISPLAY_SET_FUNCTION_PARAM("Display", "setFunctionParam", 442, SharkWire.PUT_INT_ARRAY),
    /** DisplayClient.getFunctionParam: that answer, in bytes */
    DISPLAY_GET_FUNCTION_PARAM("Display", "getFunctionParam", 442, SharkWire.GET_INT_ARRAY);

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
