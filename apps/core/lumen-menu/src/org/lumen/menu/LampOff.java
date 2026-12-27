// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import java.util.function.Consumer;

/**
 * The stock "Turn off screen" (power menu 关屏, PowerUtils.shutScreen), one rule for every projector that offers
 * lamp.off: the light goes off while the sound and the app in front keep running. While it is off (stock
 * the window manager of the stock): the power key gives the light back and does nothing else, the focus keys are eaten,
 * every other key works as usual and leaves the light off. Lumen on top: no power press (held or not) puts the
 * projector to sleep while the light is off, and a sleep, a reboot or a restart of the app never leaves it off.
 *
 * <p>A device brings its light calls ({@link Light}) and a mark that outlives its app process within one boot
 * ({@link Marker}). Plain Java, any thread.
 */
public final class LampOff {
    /** The device's light calls, as its stock sends them. */
    public interface Light {
        /** Light off, {@code done} gets true when the device reads it back off (main thread). */
        void off(Consumer<Boolean> done);

        /**
         * Light on the stock way (eye-protection light first where it blanked it), read back before it sends. {@code lit}, on any thread, once the
         * device has taken it, and never when it has not.
         */
        void on(Runnable lit);
    }

    /** The light-off mark: set in this boot, cleared, or left over from an earlier boot. */
    public interface Marker {
        boolean thisBoot();

        boolean earlierBoot();

        /** Marks this boot; {@code kept} hears on the main thread whether that is on the disk. If not, the mark is as it was. */
        void keep(Consumer<Boolean> kept);

        void clear();
    }

    private final Light light;
    private final Marker marker;
    private boolean off;
    /** Counts the sleeps and the ways back: the answer of a disk or a device to an off from before one of them comes too late. */
    private int ended;
    /** Counts every word about the light: only the last way back may clear the mark. */
    private int word;
    /** downTime of the last power press that gave the light back (its repeats and its UP are eaten too), -1 none. */
    private long relitPress = -1;

    public LampOff(Light light, Marker marker) {
        this.light = light;
        this.marker = marker;
    }

    /** At app start: an off light of this boot stays ours (the power key still gives it back), an older mark relights. */
    public synchronized void restore() {
        if (marker.thisBoot()) {
            off = true;
        } else if (marker.earlierBoot()) {
            lightOn();
        }
    }

    public synchronized boolean isOff() { return off; }

    /**
     * The menu row: light off, {@code done} gets the read-back (true = off). The mark is on the disk first, for without it an app that starts
     * again would not know that the power key has to give the light back, and the projector would stay dark. If the disk refuses it the light
     * stays on, and {@code done} hears false.
     */
    public void turnOff(Consumer<Boolean> done) {
        final int mine;
        synchronized (this) {
            mine = ended;
            word++;
        }
        marker.keep(kept -> {
            if (kept && !still(mine)) kept = false;
            if (kept) light.off(ok -> done.accept(went(ok, mine)));
            else done.accept(false);
        });
    }

    /** Nobody has slept or lit since; else the mark goes, for the light is not off by us. */
    private synchronized boolean still(int mine) {
        if (mine == ended) return true;
        if (!off) marker.clear();
        return false;
    }

    private synchronized boolean went(boolean ok, int mine) {
        if (ok && mine == ended) off = true;
        else if (!off) marker.clear();
        return ok;
    }

    /** The menu action lamp.off of every adapter (ProjectorFeatures.run): done once the light reads off, else failed. */
    public void run(Consumer<ProjectorFeatures.Result> cb) {
        turnOff(ok -> cb.accept(ok ? ProjectorFeatures.Result.done(null) : ProjectorFeatures.Result.failed(null)));
    }

    /** A remote key: true = eaten (the device does nothing else with it). */
    public synchronized boolean eats(LampOffKey key, boolean down, int repeatCount, long downTime) {
        if (key == LampOffKey.POWER && off && down && repeatCount == 0) {
            relitPress = downTime;
            lightOn();
            return true;
        }
        if (key == LampOffKey.POWER) return downTime == relitPress;     // the rest of that press: repeats and UP
        return off && key == LampOffKey.FOCUS;
    }

    /** The light back as the power key gives it back (the network API's picture mute off); nothing when it is on. */
    public synchronized void turnOn() {
        if (off) lightOn();
    }

    /**
     * Android goes to sleep or the device's own standby starts: their path owns the light from here, and its wake
     * lights it, so the power key is the device's again. So the mark goes now: with it an app that starts again in the
     * sleep would take the press that wakes the projector for one that gives the light back.
     */
    public synchronized void onSleep() {
        ended++;
        word++;
        if (!off) return;
        off = false;
        marker.clear();
    }

    /** The mark stays until the light is back: an app that dies before that still has the power key for it. */
    private void lightOn() {
        off = false;
        ended++;
        final int mine = ++word;
        light.on(() -> lit(mine));
    }

    private synchronized void lit(int mine) { if (mine == word) marker.clear(); }
}
