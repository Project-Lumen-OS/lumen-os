// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.display;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

import org.lumen.core.StereoCap;
import org.lumen.moduleapi.CoreProtocol;

/**
 * The 3D of this family for Lumen Core's capability stereo (Core API 6): the stock menu hides 3D (support_3D=0), but
 * the vendor shows it at runtime (live G0130 2026-11-19, skill hardware-3d-levers): DisplayManager 22 enable3D(2 side by
 * side | 3 top and bottom), read back with 24 getCurrent3DFormat, DLP-Link glasses. Only the modes the vendor took live
 * ({@link #MODES}; frame packing is unproven here). The vendor's own conditions are checked BEFORE its call, because a
 * refused call still leaves the light level raised: a video must play (DM 10), the signal must be SDR (TV getHdrType)
 * and an HDMI input at most 1080 lines (a 4K60 or HDR input never engages, the picture blinks). The vendor raises the
 * light level (DM 7) to 3 when 3D starts and keeps it: the level before 3D is kept and given back (DM 6) when 3D ends.
 * As on the families whose stock has 3D, the vendor never ends 3D when the video ends: {@link #watch} (every
 * {@link #WATCH_MS} while 3D is on) turns it off then and tells Core. Plain Java over {@link Vendor}; HAL thread or
 * Core's thread, one call at a time.
 */
public final class RuntimeStereo implements StereoCap.Unit {
    /** The vendor calls, over the family's HAL client (RuntimeStereoHal). */
    public interface Vendor {
        /** DM 22 enable3D(format): true when the vendor took it. */
        boolean enable3D(int format) throws Exception;

        /** DM 24 getCurrent3DFormat: 1 = 2D, 2 side by side, 3 top and bottom. */
        int format() throws Exception;

        /** DM 10 isVideoPlaying. */
        boolean videoPlaying() throws Exception;

        /** TV getHdrType: 0 = SDR. */
        int hdrType() throws Exception;

        /** The HDMI input's active lines when an HDMI input is on screen, 0 otherwise or unknown. */
        int hdmiHeight() throws Exception;

        /** DM 7 / DM 6: the light level (1..10). */
        int lightLevel() throws Exception;

        void lightLevel(int level) throws Exception;

        void sleep(long ms);
    }

    static final List<String> MODES = Collections.unmodifiableList(Arrays.asList("sbs", "tb"));
    static final int FORMAT_OFF = 1, FORMAT_SBS = 2, FORMAT_TB = 3;
    static final int SDR = 0;
    /** The tallest input the vendor's 3D takes (4K60 or HDR: 3D does not engage). */
    static final int MAX_HEIGHT = 1080;
    /** The vendor needs the black frame of a switch before the read-back means anything. */
    static final long SWITCH_MS = 1_500, OFF_RETRY_MS = 800;
    /** The end-of-video watch while 3D is on, and the shortest time between two reads of the mode for Core. */
    public static final long WATCH_MS = 5_000;
    private static final int LIGHT_MIN = 1, LIGHT_MAX = 10;

    private final Vendor v;
    private volatile Consumer<String> changed = m -> { };
    /** the light level before 3D started, -1 when 3D is off */
    private int savedLevel = -1;

    public RuntimeStereo(Vendor v) {
        this.v = v;
    }

    @Override public List<String> modes() { return MODES; }

    @Override public long readMs() { return WATCH_MS; }

    @Override public void listen(Consumer<String> c) {
        if (c != null) changed = c;
    }

    @Override public synchronized String read() throws Exception {
        return token(v.format());
    }

    @Override public synchronized String write(String mode) throws Exception {
        if (StereoCap.OFF.equals(mode)) return off() ? null : CoreProtocol.STEREO_VENDOR;
        int f = "sbs".equals(mode) ? FORMAT_SBS : "tb".equals(mode) ? FORMAT_TB : -1;
        if (f < 0) return CoreProtocol.STEREO_NOT_A_MODE;
        if (!v.videoPlaying()) return CoreProtocol.STEREO_NO_VIDEO;
        if (v.hdrType() != SDR) return CoreProtocol.STEREO_HDR;
        if (v.hdmiHeight() > MAX_HEIGHT) return CoreProtocol.STEREO_UHD;
        if (savedLevel < 0 && v.format() == FORMAT_OFF) savedLevel = v.lightLevel();
        boolean took = v.enable3D(f);
        v.sleep(SWITCH_MS);
        if (took && v.format() == f) return null;
        off();
        return CoreProtocol.STEREO_VENDOR;
    }

    /** The watch: while 3D is on and no video plays any more, 3D off and the light back (the vendor never does it). */
    public void watch() {
        boolean ended;
        synchronized (this) {
            try {
                ended = v.format() != FORMAT_OFF && !v.videoPlaying() && off();
            } catch (Exception e) {
                ended = false;
            }
        }
        if (ended) changed.accept(StereoCap.OFF);
    }

    /** True while 3D is on as far as this class knows (the HAL glue runs the watch only then). */
    public synchronized boolean on() {
        return savedLevel >= 0;
    }

    /** 3D off (twice at most), then the light level back; true when the read-back says 2D. */
    private boolean off() throws Exception {
        for (int t = 0; t < 2 && v.format() != FORMAT_OFF; t++) {
            v.enable3D(FORMAT_OFF);
            v.sleep(OFF_RETRY_MS);
        }
        boolean flat = v.format() == FORMAT_OFF;
        if (savedLevel >= LIGHT_MIN && savedLevel <= LIGHT_MAX && v.lightLevel() != savedLevel) v.lightLevel(savedLevel);
        if (flat) savedLevel = -1;
        return flat;
    }

    static String token(int format) {
        switch (format) {
            case FORMAT_SBS: return "sbs";
            case FORMAT_TB: return "tb";
            default: return StereoCap.OFF;
        }
    }
}
