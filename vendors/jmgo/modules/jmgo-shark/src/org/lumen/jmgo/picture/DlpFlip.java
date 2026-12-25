// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.jmgo.picture;

import org.lumen.jmgo.shark.Shark;
import org.lumen.jmgo.shark.SharkCall;
import org.lumen.jmgo.shark.SharkException;

import java.util.function.Consumer;
import java.util.function.LongSupplier;

/**
 * How the picture of a JMGO DLP projector stands, as the stock turns it (hippo set(108) -> DlpDevicePolicy.setProjectionModelDelay and
 * setProjectionModelImpl): not twice within {@link #GAP_MS}, the picture frozen (204), {@link #HOLD_MS} later the new mode (202), left and right
 * of the loudspeakers changed under the ceiling (261), {@link #HOLD_MS} later the picture goes on. Not here: the stock then corrects the
 * keystone for the new mode, and Lumen has no keystone on this projector.
 */
public final class DlpFlip {
    /** JmGOOSConfig.DLP_VAL_PROJECTION_MODEL. */
    public static final int FRONT = 0, REAR = 1, FRONT_CEILING = 2, REAR_CEILING = 3;
    static final long GAP_MS = 500, HOLD_MS = 50;

    /** Waits on the thread of the calls. */
    public interface Pause {
        void ms(long ms);
    }

    private final Shark shark;
    private final Pause pause;
    private final LongSupplier clock;
    private final Consumer<String> log;
    private long last = -GAP_MS;

    /** {@code clock}: ms that go on while the projector sleeps. */
    public DlpFlip(Shark shark, Pause pause, LongSupplier clock, Consumer<String> log) {
        this.shark = shark;
        this.pause = pause;
        this.clock = clock;
        this.log = log;
    }

    /** One of the four modes, null when it cannot be read. */
    public Integer read() {
        try {
            int mode = shark.get(SharkCall.DISPLAY_GET_FLIP);
            if (known(mode)) return mode;
            log.accept("projection mode " + mode + " is none of the four");
        } catch (SharkException e) {
            log.accept("projection mode not read: " + e.getMessage());
        }
        return null;
    }

    /** True when the projector reads as {@code mode} afterwards. */
    public boolean set(int mode) {
        if (!known(mode)) throw new IllegalArgumentException("projection mode " + mode);
        long wait = GAP_MS - (clock.getAsLong() - last);
        if (wait > 0) pause.ms(wait);
        last = clock.getAsLong();
        put(SharkCall.DISPLAY_SET_FREEZE, 1);
        pause.ms(HOLD_MS);
        put(SharkCall.DISPLAY_SET_FLIP, mode);
        put(SharkCall.AMP_SET_CHANNEL_SWITCH, mode == FRONT_CEILING || mode == REAR_CEILING ? 1 : 0);
        pause.ms(HOLD_MS);
        put(SharkCall.DISPLAY_SET_FREEZE, 0);
        Integer now = read();
        log.accept("projection mode " + mode + (now != null && now == mode ? "" : " not read back"));
        return now != null && now == mode;
    }

    private static boolean known(int mode) { return mode >= FRONT && mode <= REAR_CEILING; }

    /** As the stock, which goes on after a call that failed: a picture that was frozen must not stay so. */
    private void put(SharkCall call, int value) {
        try {
            if (shark.put(call, value) < 0) log.accept(call + " " + value + " refused by the vendor");
        } catch (SharkException e) {
            log.accept(call + " " + value + ": " + e.getMessage());
        }
    }
}
