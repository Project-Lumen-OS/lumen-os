// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.jmgo.power;

import org.lumen.jmgo.shark.Shark;
import org.lumen.jmgo.shark.SharkCall;
import org.lumen.jmgo.shark.SharkException;

import java.util.function.Consumer;

/**
 * The DLP light of a JMGO DLP projector at Android sleep and wake, as JMGO's stock firmware (1.1.52.6, KD11CN) does it.
 * Stock chain: PowerManagerService.goToSleepInternal -> JmgoPowerManager.sleep (services.jar) writes
 * {@link #WAKEUP_FLAG} = 0, calls hippo set(673, 1) and only then lets Android sleep; hippo PowerPolicy.onSleep turns
 * the light off first (DlpDisplayPolicy.setEnable(false, force): up to {@link #OFF_TRIES} putInt 205 = 0, each checked
 * by getInt 205 == 0) and then the actuator (putInt 208 = 0). Wake: PowerManagerService.wakePowerGroupLocked ->
 * JmgoPowerManager.wakeUp: a wake whose kernel flag still reads 0 is no real wake (the stock sends the unit back to
 * sleep); otherwise hippo set(673, 0) -> PowerPolicy.onWakeUp runs {@link #lightOn} {@link #WAKE_DELAY_MS} later on a
 * DLPC84xx (TYPE_DLP84XX): actuator on (208 = 1), then BaseDisplayPolicy.setEnable(true) whose reference count turns
 * the light on (205 = 1) only when it reaches 1. Boot writes nothing (systemReady's wakeUp finds no sleep).
 * Not here (not light): stock's logo window, background app kill, the 2 s wait and the STR dispatch (3D off, ToF
 * report stop, fan dust mode off) of onSleep. The host runs {@link #sleep} before Android sleeps and {@link #lightOn}
 * after the delay, both on a worker thread (the HAL refuses the main thread).
 *
 * <p>The stock's "Turn off screen" ({@link #dark}, {@link #relight}) is the entry shut_light of its power menu: hippo set(120, 1) ->
 * DlpDevicePolicy.setDlpPowerOff -> setDlpPowerImpl, the light and then the actuator, both ways. The sleep and the wake do not count it:
 * whatever was dark is lit by the next wake.
 */
public final class DlpPower {
    /** kernel flag of a real wake (stock /vendor/etc/init/init.jmgo.rc: chown system) */
    public static final String WAKEUP_FLAG = "/sys/power/power_wakeup_flag";
    /** DlpDisplayPolicy.setEnable(false, force): three tries */
    static final int OFF_TRIES = 3;
    /** PowerPolicy.onWakeUp: the light comes back 1000 ms after the wake on a DLPC84xx (hippo_configs TYPE_DLP84XX) */
    public static final long WAKE_DELAY_MS = 1000L;

    /** The kernel flag file (a system app reads and writes it as stock's system_server). */
    public interface Flag {
        void write(String value);

        String read();
    }

    private final Shark shark;
    private final Flag flag;
    private final Consumer<String> log;
    /** stock's "no real wake" check of the kernel flag in {@link #wake} */
    private final boolean realWakeCheck;
    /** JmgoPowerManager.mSleep */
    private boolean asleep;
    /** BaseDisplayPolicy.enableRefCount: 1 while the light is on after boot */
    private int enableRef = 1;

    public DlpPower(Shark shark, Flag flag, Consumer<String> log) {
        this(shark, flag, log, true);
    }

    /**
     * realWakeCheck: whether {@link #wake} asks the kernel flag (stock JmgoPowerManager.wakeUp, which then sends
     * Android back to sleep). A host whose framework has no such step (Lumen: every Android wake is a wake, the screen
     * is on) passes false, so the light always follows Android's wake.
     */
    public DlpPower(Shark shark, Flag flag, Consumer<String> log, boolean realWakeCheck) {
        this.shark = shark;
        this.flag = flag;
        this.log = log;
        this.realWakeCheck = realWakeCheck;
    }

    /**
     * Before Android sleeps (stock JmgoPowerManager.sleep + PowerPolicy.onSleep, light part). False when already asleep
     * (stock: a second sleep returns at once and sends nothing).
     */
    public synchronized boolean sleep() {
        if (asleep) return false;
        asleep = true;
        flag.write("0");
        enableRef--;
        boolean off = lightOff();
        put(SharkCall.DISPLAY_SET_ACTUATOR_ENABLE, 0);
        log.accept("sleep: light " + (off ? "off" : "still on after " + OFF_TRIES + " tries") + ", actuator off");
        return true;
    }

    /** After Android wakes (stock JmgoPowerManager.wakeUp). */
    public synchronized DlpWake wake() {
        if (realWakeCheck && "0".equals(flag.read())) {
            log.accept("wake: wake flag 0, no real wake: sleep again");
            return DlpWake.SLEEP_AGAIN;
        }
        if (!asleep) return DlpWake.NONE;
        asleep = false;
        return DlpWake.LIGHT;
    }

    /**
     * Android sleeps again before the delayed {@link #lightOn} of a {@link DlpWake#LIGHT} wake ran (the host dropped
     * it): nothing came back on, so the unit is asleep again and nothing is sent (the light and the actuator are still
     * off from the last {@link #sleep}).
     */
    public synchronized void wakeAborted() {
        asleep = true;
        log.accept("sleep before the light came back: nothing sent");
    }

    /**
     * {@link #WAKE_DELAY_MS} after a {@link DlpWake#LIGHT} wake (stock PowerPolicy.onWakeUp, light part). False when the vendor did not take
     * a call: the host then asks again with {@link #relight}.
     */
    public synchronized boolean lightOn() {
        boolean taken = put(SharkCall.DISPLAY_SET_ACTUATOR_ENABLE, 1) >= 0;
        enableRef++;
        if (enableRef == 1) taken &= put(SharkCall.DISPLAY_SET_ENABLE, 1) >= 0;
        log.accept(taken ? "wake: actuator on, light " + (enableRef == 1 ? "on" : "kept (ref " + enableRef + ")") : "wake: the light was not taken");
        return taken;
    }

    /**
     * "Turn off screen": light off (205 = 0), then the actuator (208 = 0), while Android goes on. True when the light reads off. The stock
     * does not look; a light that does not read off is switched on again here, so that a refused call leaves the picture as it was.
     */
    public synchronized boolean dark() {
        boolean off = put(SharkCall.DISPLAY_SET_ENABLE, 0) >= 0 && Boolean.FALSE.equals(lit());
        put(off ? SharkCall.DISPLAY_SET_ACTUATOR_ENABLE : SharkCall.DISPLAY_SET_ENABLE, off ? 0 : 1);
        log.accept("turn off screen: light " + (off ? "off" : "not read off"));
        return off;
    }

    /**
     * The end of {@link #dark}: light on (205 = 1), then the actuator (208 = 1). Nothing while the projector sleeps, its wake lights it.
     * False when the vendor did not take a call.
     */
    public synchronized boolean relight() {
        if (asleep) return true;
        boolean taken = put(SharkCall.DISPLAY_SET_ENABLE, 1) >= 0 & put(SharkCall.DISPLAY_SET_ACTUATOR_ENABLE, 1) >= 0;
        log.accept(taken ? "light on" : "the light was not taken");
        return taken;
    }

    /** The light reads on now; null when it cannot be read. */
    public Boolean lit() {
        try {
            return shark.get(SharkCall.DISPLAY_IS_ENABLE) == 1;
        } catch (SharkException e) {
            log.accept(SharkCall.DISPLAY_IS_ENABLE + ": " + e.getMessage());
            return null;
        }
    }

    /** DlpDisplayPolicy.setEnable(false, force = true): put 0, then the light must read off, at most three times. */
    private boolean lightOff() {
        for (int i = 0; i < OFF_TRIES; i++) {
            // DisplayClient.isEnable (SharkClient.getBoolean): on only when 205 reads 1, a failed read is not "on"
            if (put(SharkCall.DISPLAY_SET_ENABLE, 0) >= 0 && !Boolean.TRUE.equals(lit())) return true;
            log.accept("sleep: light off failed, try again");
        }
        return false;
    }

    /** SharkClient.setBoolean: an exception counts as a failed call (stock catches and returns false). */
    private int put(SharkCall call, int value) {
        try {
            return shark.put(call, value);
        } catch (SharkException e) {
            log.accept(call + " " + value + ": " + e.getMessage());
            return -1;
        }
    }
}
