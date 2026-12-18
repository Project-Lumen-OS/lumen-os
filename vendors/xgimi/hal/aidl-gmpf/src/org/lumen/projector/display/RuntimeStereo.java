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
 * {@link #WATCH_MS} while 3D is on) turns it off then and tells Core; a 3D the vendor ended by itself gets the same end.
 *
 * <p>The graphics plane: the vendor's 3D splits and stretches the WHOLE output, the menus and every overlay with the
 * video (PlatformPanel::enable3D keeps the 1080p OSD, MI_DISP_SetAttr converts the mixed picture), so a menu opened in
 * top and bottom showed its top half stretched twice as tall (a G0148 report, 2026-12-15). Stock never meets this
 * (its menu hides 3D) and no stock code lays the plane out for 3D. The vendor's composer does it when told
 * ({@link Vendor#osdLayout}: it draws the plane at half size into both halves, so each eye gets the whole menu), so the
 * layout follows the format the vendor reads back: set once 3D shows, flat once the vendor reads 2D, and put right on
 * every read (an app that died with a layout set, a 3D the vendor ended).
 *
 * <p>Plain Java over {@link Vendor}; HAL thread or Core's thread, one call at a time.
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

        /** The vendor composer's 3D layout of the graphics plane: {@link #OSD_FLAT}, {@link #OSD_SBS}, {@link #OSD_TB}. */
        void osdLayout(int layout) throws Exception;

        void sleep(long ms);
    }

    static final List<String> MODES = Collections.unmodifiableList(Arrays.asList("sbs", "tb"));
    static final int FORMAT_OFF = 1, FORMAT_SBS = 2, FORMAT_TB = 3;
    /** The composer's layouts (its 3D display modes): the plane as is, halves side by side, halves top and bottom. */
    public static final int OSD_FLAT = 0, OSD_SBS = 1, OSD_TB = 2;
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
    /** the graphics plane layout last given to the composer, -1 before the first one */
    private int osdShown = -1;

    public RuntimeStereo(Vendor v) {
        this.v = v;
    }

    @Override public List<String> modes() { return MODES; }

    @Override public long readMs() { return WATCH_MS; }

    @Override public void listen(Consumer<String> c) {
        if (c != null) changed = c;
    }

    @Override public synchronized String read() throws Exception {
        int f = v.format();
        osd(f);
        return token(f);
    }

    /** At the app's start: the graphics plane as the vendor's format now (an earlier app may have died with 3D set). */
    public synchronized void sync() {
        try {
            osd(v.format());
        } catch (Exception e) {
            // the vendor did not answer: the next read puts it right
        }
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
        if (took && v.format() == f) {
            osd(f);
            return null;
        }
        off();
        return CoreProtocol.STEREO_VENDOR;
    }

    /**
     * The watch: while 3D is on and no video plays any more, 3D off and the light back (the vendor never does it); a 3D
     * the vendor ended by itself (another input, the signal) gets the light and the flat graphics plane back too.
     */
    public void watch() {
        boolean ended;
        synchronized (this) {
            try {
                ended = (v.format() == FORMAT_OFF || !v.videoPlaying()) && off();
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

    /** 3D off (twice at most), then the light level back; the graphics plane as the read-back; true when it says 2D. */
    private boolean off() throws Exception {
        for (int t = 0; t < 2 && v.format() != FORMAT_OFF; t++) {
            v.enable3D(FORMAT_OFF);
            v.sleep(OFF_RETRY_MS);
        }
        int now = v.format();
        boolean flat = now == FORMAT_OFF;
        osd(now);
        if (savedLevel >= LIGHT_MIN && savedLevel <= LIGHT_MAX && v.lightLevel() != savedLevel) v.lightLevel(savedLevel);
        if (flat) savedLevel = -1;
        return flat;
    }

    /** The composer's layout for the vendor's {@code format}, given only when it changes. */
    private void osd(int format) {
        int want = osdLayout(format);
        if (want == osdShown) return;
        try {
            v.osdLayout(want);
            osdShown = want;
        } catch (Exception e) {
            // not taken: the next read tries again
        }
    }

    /** The composer's layout that shows the graphics plane whole through the vendor's 3D {@code format}. */
    static int osdLayout(int format) {
        switch (format) {
            case FORMAT_SBS: return OSD_SBS;
            case FORMAT_TB: return OSD_TB;
            default: return OSD_FLAT;
        }
    }

    static String token(int format) {
        switch (format) {
            case FORMAT_SBS: return "sbs";
            case FORMAT_TB: return "tb";
            default: return StereoCap.OFF;
        }
    }
}
