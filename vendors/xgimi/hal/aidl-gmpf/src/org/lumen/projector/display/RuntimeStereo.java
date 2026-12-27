// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.display;

import java.util.List;
import java.util.function.Consumer;

import org.lumen.core.StereoCap;
import org.lumen.menu.ThreeDMode;
import org.lumen.moduleapi.CoreProtocol;

/**
 * The 3D of this family for Lumen Core's capability stereo (Core API 6): the stock menu hides 3D (support_3D=0), but
 * the vendor shows it at runtime (seen on a G0130): DisplayManager 22 enable3D(2 side by
 * side | 3 top and bottom), read back with 24 getCurrent3DFormat, DLP-Link glasses. Only the modes the vendor took live
 * ({@link #MODES}; frame packing is unproven here). The vendor's own conditions are checked BEFORE its call, because a
 * refused call still leaves the light level raised: a video must play (DM 10), the signal must be SDR (TV getHdrType)
 * and an HDMI input at most 1080 lines (a 4K60 or HDR input never engages, the picture blinks). The vendor raises the
 * light level (DM 7) to 3 when 3D starts and keeps it, over a power cut too: the level from before 3D is on disk before
 * the first call, and given back (DM 6) when 3D ends or an app starts and finds none.
 * The run of it, with the watch that ends 3D after the video, is {@link StereoRun}; Core is told when 3D ends by itself.
 *
 * <p>The graphics plane: the vendor's 3D splits and stretches the WHOLE output, the menus and every overlay with the
 * video (PlatformPanel::enable3D keeps the 1080p OSD, MI_DISP_SetAttr converts the mixed picture), so a menu opened in
 * top and bottom showed its top half stretched twice as tall (a G0148 report). Stock never meets this
 * (its menu hides 3D) and no stock code lays the plane out for 3D. The vendor's composer does it when told
 * ({@link Vendor#osdLayout}: it draws the plane at half size into both halves, so each eye gets the whole menu), so the
 * layout follows the format the vendor reads back: set once 3D shows, flat once the vendor reads 2D, and put right on
 * every read (an app that died with a layout set, a 3D the vendor ended).
 *
 * <p>Plain Java over {@link Vendor}. Core asks from its own threads, one call at a time, and waits for a switch; the watch
 * runs on the HAL thread.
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

        /** The light level from before 3D that {@link #keepLight} was given last, also by an app that died since; {@link #NO_LIGHT}: none. */
        int keptLight();

        /** On disk when it returns true. False: it is not, and the one of before stands. {@link #NO_LIGHT}, which takes it away, is always taken. */
        boolean keepLight(int level);

        /** The vendor composer's 3D layout of the graphics plane: {@link #OSD_FLAT}, {@link #OSD_SBS}, {@link #OSD_TB}. */
        void osdLayout(int layout) throws Exception;

        void sleep(long ms);

        void later(Runnable step, long ms);
    }

    static final List<String> MODES = List.of("sbs", "tb");
    /** The composer's layouts (its 3D display modes): the plane as is, halves side by side, halves top and bottom. */
    public static final int OSD_FLAT = 0, OSD_SBS = 1, OSD_TB = 2;
    static final int SDR = 0;
    /** The tallest input the vendor's 3D takes (4K60 or HDR: 3D does not engage). */
    static final int MAX_HEIGHT = 1080;
    /** No level that the light has. */
    static final int NO_LIGHT = 0;
    private static final int LIGHT_MIN = 1, LIGHT_MAX = 10;

    private final Vendor v;
    private final StereoRun run = new StereoRun(new Unit());
    private volatile Consumer<String> changed = m -> { };

    public RuntimeStereo(Vendor v) {
        this.v = v;
    }

    @Override public List<String> modes() { return MODES; }

    /** Core reads the mode no more often than the watch does. */
    @Override public long readMs() { return StereoRun.WATCH_MS; }

    @Override public void listen(Consumer<String> c) {
        if (c != null) changed = c;
    }

    @Override public String read() throws Exception {
        ThreeDMode now = mode();
        run.seen(now);
        return now.token;
    }

    private ThreeDMode mode() throws Exception { return ThreeDMode.read(v.format(), false); }

    /** At the app's start: the graphics plane as the vendor's format now, and without 3D the light from before it (an earlier app may have died in 3D). */
    public void sync() {
        try {
            read();
        } catch (Exception e) {
            // the vendor did not answer: the next read puts it right
        }
    }

    @Override public String write(String mode) throws Exception {
        ThreeDMode want = ThreeDMode.of(mode);
        if (want == null || want.on() && !MODES.contains(mode)) return CoreProtocol.STEREO_NOT_A_MODE;
        if (!want.on() && StereoCap.OFF.equals(read())) return null;
        String no;
        try {
            no = run.set(want);
        } catch (Exception e) {
            no = StereoRun.NOT_TAKEN;                         // the read-back puts right what a lost call left
        }
        if (no != null && !StereoRun.NOT_TAKEN.equals(no)) return no;
        ThreeDMode now = settled();
        if (now == want) return null;
        if (now.on()) {                                       // Off, once more after a first Off
            run.set(ThreeDMode.OFF);
            now = settled();
        }
        return now == want ? null : CoreProtocol.STEREO_VENDOR;
    }

    private ThreeDMode settled() throws Exception {
        v.sleep(StereoRun.SETTLE_MS);
        ThreeDMode now = null;
        try {
            now = mode();
            return now;
        } finally {
            run.seen(now);
        }
    }

    /** What the run does on this family. */
    private final class Unit implements StereoRun.Unit {
        /** The graphics plane layout last given to the composer, -1 before the first one. */
        private int osd = -1;

        @Override public String ready(ThreeDMode want) throws Exception {
            if (!v.videoPlaying()) return CoreProtocol.STEREO_NO_VIDEO;
            if (v.hdrType() != SDR) return CoreProtocol.STEREO_HDR;
            if (v.hdmiHeight() > MAX_HEIGHT) return CoreProtocol.STEREO_UHD;
            if (v.keptLight() == NO_LIGHT && !mode().on() && !v.keepLight(v.lightLevel())) return CoreProtocol.STEREO_VENDOR;   // the light would stay as 3D leaves it
            return null;
        }

        @Override public boolean send(ThreeDMode mode) throws Exception { return v.enable3D(mode.format); }

        @Override public ThreeDMode read() {
            try {
                return mode();
            } catch (Exception e) {
                return null;
            }
        }

        @Override public boolean videoPlaying() throws Exception { return v.videoPlaying(); }

        @Override public void shown(ThreeDMode now) throws Exception {
            osd(now == ThreeDMode.SBS ? OSD_SBS : now == ThreeDMode.TB ? OSD_TB : OSD_FLAT);
            int kept = v.keptLight();
            if (now.on() || kept == NO_LIGHT) return;
            if (kept >= LIGHT_MIN && kept <= LIGHT_MAX && v.lightLevel() != kept) v.lightLevel(kept);
            v.keepLight(NO_LIGHT);
        }

        private void osd(int layout) {
            if (layout == osd) return;
            try {
                v.osdLayout(layout);
                osd = layout;
            } catch (Exception e) {
                // not taken: the next read tries again
            }
        }

        @Override public void ended() { changed.accept(StereoCap.OFF); }

        @Override public void later(Runnable step, long ms) { v.later(step, ms); }
    }
}
