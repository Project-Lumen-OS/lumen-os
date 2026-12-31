// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.jmgo.power;

import org.lumen.jmgo.shark.Shark;
import org.lumen.jmgo.shark.SharkCall;
import org.lumen.jmgo.shark.SharkException;

import java.util.function.Consumer;

/**
 * The DLP light of a JMGO DLP projector at Android sleep and wake, over the calls of JMGO's stock firmware (1.1.52.6, KD11CN).
 * Stock chain: PowerManagerService.goToSleepInternal -> JmgoPowerManager.sleep (services.jar) writes
 * {@link #WAKEUP_FLAG} = 0, calls hippo set(673, 1) and only then lets Android sleep; hippo PowerPolicy.onSleep turns
 * the light off first (DlpDisplayPolicy.setEnable(false, force): up to {@link #OFF_TRIES} putInt 205 = 0, each checked
 * by getInt 205 == 0) and then the actuator (putInt 208 = 0). Wake: PowerManagerService.wakePowerGroupLocked ->
 * JmgoPowerManager.wakeUp, which sends the projector back to sleep while the flag still reads 0 ({@link #realWake}): hippo set(673, 0) ->
 * PowerPolicy.onWakeUp, {@link #WAKE_DELAY_MS} later on a DLPC84xx (TYPE_DLP84XX): actuator on (208 = 1), then the light (205 = 1).
 * Boot writes nothing (systemReady's wakeUp finds no sleep).
 * Not here (not light): stock's logo window, background app kill, the 2 s wait and the STR dispatch (3D off, ToF
 * report stop, fan dust mode off) of onSleep. {@link DlpLight} runs all of it on a worker thread (the HAL refuses the main thread).
 *
 * <p>The wake here has one call more than the stock's, because of the driver (devices/kd21cn/README.md, "The light and a sleep"): each resume of the
 * kernel lights the lasers and starts nothing. The chip starts inside the next write of 205, whatever its value, and that write gives the lasers its
 * value before it starts the chip and comes back when the chip is there. So the stock's 205 = 1 is a bare white wall for as long as the chip starts, and
 * its 208 = 1 is skipped by the driver. {@link #start} is a 205 = 0, which starts the chip in the dark. The lasers alone ({@link #lasersOff}) start nothing.
 * A chip that does not come up is started by no later write, and a 205 = 1 lights its lasers all the same and leaves them on. So each light that does not
 * end with a picture takes its lasers back ({@link #light}).
 *
 * <p>The stock's "Turn off screen" ({@link #dark}, {@link #relight}) is the entry shut_light of its power menu: hippo set(120, 1) ->
 * DlpDevicePolicy.setDlpPowerOff -> setDlpPowerImpl, the light and then the actuator, both ways. The sleep and the wake do not count it:
 * whatever was dark is lit by the next wake.
 */
public final class DlpPower {
    /**
     * The kernel's flag of a real wake (stock /vendor/etc/init/init.jmgo.rc: chown system). While it reads 0 the kernel drops the keys of every
     * remote and of the projector, and only a suspend that is not given up sets it to 1 (input_handle_event and suspend_devices_and_enter in the boot
     * images of the KD21CN 1.1.31.18 and the KD11CN 1.1.31.25).
     */
    public static final String WAKEUP_FLAG = "/sys/power/power_wakeup_flag";
    /** DlpDisplayPolicy.setEnable(false, force): three tries */
    static final int OFF_TRIES = 3;
    /** PowerPolicy.onWakeUp: the light comes back 1000 ms after the wake on a DLPC84xx (hippo_configs TYPE_DLP84XX) */
    public static final long WAKE_DELAY_MS = 1000L;

    /** The kernel flag file (a system app writes it as stock's system_server). */
    public interface Flag {
        void write(String value);

        /** Null when it cannot be read. */
        String read();
    }

    /** What became of the calls that switch the light on. */
    public enum Light {
        /** The vendor took them, and light and lasers read on. */
        ON,
        /** The vendor took them, but one of the two does not read on. */
        HALF,
        /** The vendor did not take one of them, or the light engine is not there and nothing was lit. */
        REFUSED
    }

    private final Shark shark;
    private final Flag flag;
    private final Consumer<String> log;
    /** {@link #end}: nothing is switched on until the projector has slept or started anew */
    private boolean ended;
    /** JmgoPowerManager.mSleep */
    private boolean asleep;
    /** This process has switched light and actuator off, and has sent neither of them anything since. */
    private boolean out;

    public DlpPower(Shark shark, Flag flag, Consumer<String> log) {
        this.shark = shark;
        this.flag = flag;
        this.log = log;
    }

    /**
     * Android sleeps (stock JmgoPowerManager.sleep + PowerPolicy.onSleep, light part). False when already asleep
     * (stock: a second sleep returns at once and sends nothing). {@code keysToo}: the kernel takes no key until it has slept, as in the stock; not
     * for an Android that is awake again already, which would be left without its remote. A sleep before the {@link #start} of a wake sends no light off:
     * that would start the chip for nothing. But only where this process knows that all is off.
     */
    public synchronized boolean sleep(boolean keysToo) {
        if (asleep) return false;
        asleep = true;
        if (keysToo) flag.write("0");
        if (out) log.accept("sleep before the light came back: it is off");
        else off("sleep");
        return true;
    }

    /** The app starts beside a display that is off: the sleep of the process before it is this one's now. */
    public synchronized void adopt() {
        asleep = true;
        if (Boolean.FALSE.equals(lit())) lasersOff();
        else off("the app starts in a sleep");
    }

    private void off(String why) {
        boolean off = lightOff();
        out = put(SharkCall.DISPLAY_SET_ACTUATOR_ENABLE, 0) >= 0 && off;
        log.accept(why + ": light " + (off ? "off" : "still on after " + OFF_TRIES + " tries") + ", actuator off");
    }

    /**
     * Whether Android's wake is one of the user's (stock JmgoPowerManager.checkWakeUpFlagStatus). False: the flag still reads the 0 of {@link #sleep}.
     * After each way out of a suspend the vendor sends a press of the power key, and Android wakes by it. In the kernels that were read the 0 is left only
     * by a suspend that was given up: one that was completed reads 1, whoever ended it, so an alarm of the clock is not told from the remote. A flag that
     * cannot be read is a real wake, as in the stock.
     */
    public synchronized boolean realWake() { return !asleep || !"0".equals(flag.read()); }

    /** The kernel takes keys again, whether it has slept or not. */
    public synchronized void keysBack() {
        if (!"0".equals(flag.read())) return;
        flag.write("1");
        log.accept("the kernel still dropped the keys: on again");
    }

    /** After Android wakes (stock JmgoPowerManager.wakeUp). True: the light has to come on ({@link #start}). */
    public synchronized boolean wake() {
        boolean was = asleep;
        asleep = false;
        ended = false;
        return was;
    }

    /** The lasers alone off (215 = 0), which does not start the chip. */
    public synchronized void lasersOff() { put(SharkCall.DISPLAY_SET_LSR_ENABLE, 0); }

    /** The lasers off if they do not read off: the kernel lights them more than once at a resume. */
    public synchronized void keepLasersOff() {
        if (lasers() == 0) return;
        log.accept("the lasers were lit without a picture");
        lasersOff();
    }

    /**
     * {@link #WAKE_DELAY_MS} after a {@link #wake}: the chip starts with the lasers off (205 = 0). It takes as long as the chip needs, 2.6 s on a KD21CN.
     * False when the vendor did not take it.
     */
    public synchronized boolean start() {
        log.accept("the light engine starts");
        return put(SharkCall.DISPLAY_SET_ENABLE, 0) >= 0;
    }

    /** The chip is there: until then the driver gives no answer to a read of the freeze (204), which it otherwise always has. */
    public synchronized boolean ready() { return get(SharkCall.DISPLAY_IS_FREEZE) >= 0; }

    /** After {@link #start}, once the chip is {@link #ready} (stock PowerPolicy.onWakeUp, light part): actuator, then light. */
    public synchronized Light lightOn() {
        boolean taken = put(SharkCall.DISPLAY_SET_ACTUATOR_ENABLE, 1) >= 0 & put(SharkCall.DISPLAY_SET_ENABLE, 1) >= 0;
        return light(taken, "wake: actuator on, light on");
    }

    /**
     * "Turn off screen": light off (205 = 0), then the actuator (208 = 0), while Android goes on. True when the light reads off. The stock
     * does not look; a light that does not read off is switched on again here, so that a refused call leaves the picture as it was. Not where the chip is
     * not there, whose lasers alone would light. Nothing while the projector sleeps: its light is off, and must not come on.
     */
    public synchronized boolean dark() {
        if (asleep) return false;
        boolean off = put(SharkCall.DISPLAY_SET_ENABLE, 0) >= 0 && Boolean.FALSE.equals(lit());
        if (off) put(SharkCall.DISPLAY_SET_ACTUATOR_ENABLE, 0);
        else if (ready()) light(put(SharkCall.DISPLAY_SET_ENABLE, 1) >= 0, "light on");
        log.accept("turn off screen: light " + (off ? "off" : "not read off"));
        return off;
    }

    /**
     * The end of {@link #dark}, and the light of a wake once more: light on (205 = 1), then the actuator (208 = 1). A chip that is not there gets a
     * {@link #start} instead, which wakes it if nothing has tried to since the kernel slept, and then no light but {@code anyway}. Nothing while the
     * projector sleeps, its wake lights it.
     */
    public synchronized Light relight(boolean anyway) {
        if (asleep) return Light.ON;
        boolean there = ready() || start() && ready();
        if (!there && !anyway) return Light.REFUSED;
        boolean taken = put(SharkCall.DISPLAY_SET_ENABLE, 1) >= 0 & put(SharkCall.DISPLAY_SET_ACTUATOR_ENABLE, 1) >= 0;
        return light(taken, "light on");
    }

    private Light light(boolean taken, String on) {
        Boolean lit = lit();
        Light l = !taken ? Light.REFUSED : Boolean.TRUE.equals(lit) && lasers() == 1 ? Light.ON : Light.HALF;
        log.accept(l == Light.ON ? on : l == Light.HALF ? "the light was taken, but does not read on" : "the light was not taken");
        // 205 is read from the chip: with a 1 there is a picture, whatever became of the rest
        if (l != Light.ON && !Boolean.TRUE.equals(lit)) lasersOff();
        return l;
    }

    /** A picture is on the wall: the light (205) and the lasers (215) both read on. Each of them alone is a white wall or a dark one. */
    public synchronized boolean shines() {
        return Boolean.TRUE.equals(lit()) && lasers() == 1;
    }

    private int lasers() { return get(SharkCall.DISPLAY_GET_LSR_ENABLE); }

    /** The light reads on now; null when it cannot be read. */
    public Boolean lit() {
        Integer read = read(SharkCall.DISPLAY_IS_ENABLE);
        return read == null ? null : read == 1;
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

    /**
     * The end of the guard over the heat (org.lumen.jmgo.heat.HeatGuard): off as before a sleep, and off it stays, whatever it reads and whoever still asks
     * for the light, while Android shuts down.
     */
    public synchronized void end() {
        ended = true;
        boolean off = lightOff();
        put(SharkCall.DISPLAY_SET_ACTUATOR_ENABLE, 0);
        log.accept("the end: light " + (off ? "off" : "still on after " + OFF_TRIES + " tries"));
    }

    /** SharkClient.setBoolean: an exception counts as a failed call (stock catches and returns false). */
    private int put(SharkCall call, int value) {
        if (call != SharkCall.DISPLAY_SET_LSR_ENABLE) out = false;
        try {
            return ended && value != 0 ? 0 : shark.put(call, value);
        } catch (SharkException e) {
            log.accept(call + " " + value + ": " + e.getMessage());
            return -1;
        }
    }

    /** Without an answer of the vendor -1, its own word for a node that gives none. */
    private int get(SharkCall call) {
        Integer read = read(call);
        return read == null ? -1 : read;
    }

    private Integer read(SharkCall call) {
        try {
            return shark.get(call);
        } catch (SharkException e) {
            log.accept(call + ": " + e.getMessage());
            return null;
        }
    }
}
