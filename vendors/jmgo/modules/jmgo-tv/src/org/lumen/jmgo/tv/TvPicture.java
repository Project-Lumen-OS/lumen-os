// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.jmgo.tv;

import java.util.function.Consumer;

/**
 * What the stock does with a picture setting, in its order (hippo JmGOTvSettingService). A setting of its own is one write. A picture mode takes more:
 * the mode, the sharp text of a computer on in Office and off in every other mode, and after {@link #MODE_MS} the motion compensation, which the stock
 * keeps for all modes and the service for each one. Everything runs on one worker thread, and a write counts when the service says the same afterwards.
 *
 * <p>Not here, because nothing of it does anything between the modes that Lumen offers: the look-up table of the bright mode, the currents and the fans
 * of the two bright modes, the colours of the stock's own windows. And not here on purpose: the gains that the factory measured for each colour
 * temperature.
 */
public final class TvPicture {
    /** The mode that the stock starts with, and Office, the numbers of the service. */
    public static final int STANDARD = 7, OFFICE = 8;
    /** The modes that the service has while Dolby Vision plays: bright, dark, vivid, game. */
    private static final int DOLBY_BRIGHT = 5, DOLBY_DARK = 6, DOLBY_VIVID = 13, DOLBY_GAME = 14;
    /** The screen that the stock assumes for Dolby Vision: 100 inches, gain 0.8. */
    public static final int DOLBY_SIZE = 100, DOLBY_GAIN = 8;
    static final long MODE_MS = 100;

    /** Waits on the thread of the calls. */
    public interface Pause { void ms(long ms); }

    private final TvConfig tv;
    private final Pause pause;
    private final Consumer<String> log;

    public TvPicture(TvConfig tv, Pause pause, Consumer<String> log) {
        this.tv = tv;
        this.pause = pause;
        this.log = log;
    }

    /** Dolby Vision has modes of its own, and the stock changes neither into the other. */
    public static boolean dolby(int mode) { return mode == DOLBY_BRIGHT || mode == DOLBY_DARK || mode == DOLBY_VIVID || mode == DOLBY_GAME; }

    /** The value now, null when it was not read. */
    public Integer read(TvKey key) {
        try {
            return tv.get(key);
        } catch (TvException e) {
            log.accept(key + " not read: " + e.getMessage());
            return null;
        }
    }

    /** True when the service has {@code value} afterwards. */
    public boolean set(TvKey key, int value) {
        try {
            return write(key, value);
        } catch (TvException e) {
            log.accept(e.getMessage());
            return false;
        }
    }

    private boolean write(TvKey key, int value) throws TvException {
        tv.set(key, value);
        int now = tv.get(key);
        if (now != value) log.accept(key + " " + value + " not kept, it is " + now);
        return now == value;
    }

    /** Another picture mode. */
    public boolean mode(int to) {
        try {
            return enter(to, motion(tv.get(TvKey.PICTURE_MODE)));
        } catch (TvException e) {
            log.accept(e.getMessage());
            return false;
        }
    }

    /** The motion compensation of the user, null when nobody knows it: Office has none, so whoever leaves it gets what the service kept for the mode. */
    private Integer motion(int mode) throws TvException {
        int now = tv.get(TvKey.MOTION);
        return mode == OFFICE || !TvKey.MOTION.values.contains(now) ? null : (Integer) now;
    }

    private boolean enter(int mode, Integer motion) throws TvException {
        if (!write(TvKey.PICTURE_MODE, mode)) return false;
        int computer = mode == OFFICE ? 1 : 0;
        if (tv.get(TvKey.PC_MODE) != computer) tv.set(TvKey.PC_MODE, computer);
        pause.ms(MODE_MS);
        Integer now = mode == OFFICE ? Integer.valueOf(0) : motion;
        return now == null || tv.get(TvKey.MOTION) == now || write(TvKey.MOTION, now);
    }

    /** The picture mode on screen as it left the factory, and the screen for Dolby Vision with it. The motion compensation stays, as in the stock. */
    public boolean reset() {
        try {
            int mode = tv.get(TvKey.PICTURE_MODE);
            Integer motion = motion(mode);
            tv.set(TvKey.RESET, mode);
            return screen(DOLBY_SIZE, DOLBY_GAIN) & enter(mode, motion);
        } catch (TvException e) {
            log.accept(e.getMessage());
            return false;
        }
    }

    /** The screen that Dolby Vision is made for. The stock sends both numbers whichever one was changed. */
    public boolean screen(int size, int gain) { return set(TvKey.DOLBY_SIZE, size) & set(TvKey.DOLBY_GAIN, gain); }
}
