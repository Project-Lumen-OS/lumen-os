// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

/**
 * The light calls of the stock "Turn off screen" and of the power key that gives the light back (implemented by
 * {@code Gmpf}, faked by the host tests; plain Java). Stock X50 family: com.xgimi.shutdown PowerUtils.shutScreen ->
 * GmDisplayManager.setScreenOnOffWithAction(false, 1), which falls back to setScreenOnOff(false) when the vendor says
 * no; services.jar XgimiWindowManagerDomestic.kPPowerPress with the light off: getHumanDetectScreenOnOff() false ->
 * setHumanDetectScreenOnOff(true), then setScreenOnOff(true). Every method is one call with stock values only
 * (devices/g0111/research/allowed_lumenprojector.tsv).
 */
public interface LightHal {
    /** setScreenOnOffWithAction's action: stock GmDisplayManager.EN_SCREEN_ACTION_SCREEN_ON_OFF, what shutScreen sends. */
    int SCREEN_ACTION_ON_OFF = 1;

    /** DisplayManager 168 setScreenOnOffWithAction(false, SCREEN_ACTION_ON_OFF); false = the vendor said no. */
    boolean shutScreen() throws Exception;

    /** DisplayManager 27 setScreenOnOff(on). */
    void setScreen(boolean on) throws Exception;

    /** DisplayManager 28 getScreenOnOff(). */
    boolean screenOn() throws Exception;

    /** DisplayManager 67 getHumanDetectScreenOnOff(): false = the eye-protection blank holds the light off. */
    boolean eyeScreenOn() throws Exception;

    /** DisplayManager 66 setHumanDetectScreenOnOff(true): only ever true, the light back from that blank. */
    void eyeScreenBack() throws Exception;
}
