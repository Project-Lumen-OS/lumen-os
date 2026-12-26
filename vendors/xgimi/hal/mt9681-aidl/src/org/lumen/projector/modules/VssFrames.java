// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.modules;

import android.hardware.HardwareBuffer;
import android.os.ParcelFileDescriptor;
import android.util.Log;

import org.lumen.aipq.BlackFrame;
import org.lumen.aipq.FrameStats;
import org.lumen.aipq.VssWire;
import org.lumen.projector.hal.CaptureGmpf;

import java.io.FileInputStream;
import java.nio.ByteOrder;
import java.nio.MappedByteBuffer;
import java.nio.channels.FileChannel;

/**
 * The one frame capture of the MT9681 lines for Lumen Core's "frames" (ModuleCaps: Turn off light on black frames,
 * Dynamic laser, ClipGuard, each a Store module that gets numbers, never the frame):
 * MediaTek's stock frame capture service (VSS V1) through the family's one HAL client ({@link CaptureHal} = Gmpf, its
 * own guard: version 1 and the stock hash), with the calls of its stock client in its order: vssInit, prepare,
 * captureOneSync per frame, clear. The service writes each frame by DMA into a buffer the client hands over (a
 * NativeHandle with one dma-buf descriptor): ours is a HardwareBuffer the size of the capture, read through a read-only
 * map. A closed guard, a refusal (secure video) or an error is a failed capture, which never switches the light off.
 * Nothing is saved: each frame is reduced to one number in memory.
 *
 * <p>The format: the one MediaTek's own client asks for its RGBA8888 (VssWire.REQUEST, R, G, B, A in memory), read
 * through VssWire's layout of it (or of another format the reply names). At a session's first frame and every
 * {@link #PROBE_MS} after it one log line says what the capture really delivers (VssWire.probe: the formats, the
 * centre pixel's bytes, each byte's range), so a report from any unit shows the format.
 *
 * <p>One capture for every module: only one instance holds a VSS session at a time
 * ({@link #open} refuses while another one has it), driven by Lumen Core's one capture thread (FrameHub); each frame is
 * reduced in ONE pass over the buffer to what the modules asked for (FrameStats.scan: stats and lit pixels, asked format
 * only; another format the reply names gives its lit pixels through VssWire's layout, no stats).
 */
final class VssFrames implements FrameHub.Capture {
    private static final String TAG = "LumenBlackFrame";
    /** One probe line of the captured format at a session's first frame and then this often (the module's stats). */
    static final long PROBE_MS = 30_000L;

    private final BlackFrame.Tuning t;
    private final int allow;
    private final CaptureHal hal;
    private boolean session;
    private int handle, size, lastRet = Integer.MIN_VALUE, lastNamed = Integer.MIN_VALUE;
    private long probeAt = -1;
    private HardwareBuffer buffer;
    private ParcelFileDescriptor[] fds;
    private MappedByteBuffer map;
    /** The instance that holds the one VSS session of this app, null when none. */
    private static VssFrames sOwner;

    /** The frame source over the family's HAL client. */
    VssFrames(BlackFrame.Tuning t) {
        this(t, new CaptureGmpf());
    }

    VssFrames(BlackFrame.Tuning t, CaptureHal hal) {
        this.t = t;
        this.allow = t.allowance();
        this.hal = hal;
    }

    @Override public boolean open() throws Exception {
        synchronized (VssFrames.class) {
            if (sOwner != null && sOwner != this) return false;    // the other option's session: one capture
            sOwner = this;
        }
        int init = hal.vssInit();
        if (init != VssWire.OK) {
            Log.w(TAG, "vssInit " + init);
            release();
            return false;
        }
        int[] prep = hal.vssPrepare();
        if (prep == null || prep[0] != VssWire.OK) {
            Log.w(TAG, "prepare " + (prep == null ? "no result" : prep[0]));
            release();
            return false;
        }
        handle = prep[1];
        session = true;
        if (!allocate()) {
            close();
            return false;
        }
        lastRet = Integer.MIN_VALUE;
        lastNamed = Integer.MIN_VALUE;
        probeAt = -1;
        Log.i(TAG, "capture session " + handle + ": " + t.width + "x" + t.height + " format " + VssWire.REQUEST + " ("
                + VssWire.asked().name() + "), point " + t.point + ", buffer " + size + " bytes");
        return true;
    }

    /** Our capture buffer: a HardwareBuffer, its dma-buf descriptors, a read-only map. */
    private boolean allocate() throws Exception {
        buffer = HardwareBuffer.create(t.width, t.height, HardwareBuffer.RGBA_8888, 1, VssBuffer.USAGE);
        fds = hal.dmabufs(buffer);
        if (fds == null || fds.length == 0) {
            Log.w(TAG, "capture buffer: no GraphicBuffer in its parcel");
            return false;
        }
        String heap = VssBuffer.heapOf(fdinfo(fds[0].getFd()));
        if (VssBuffer.plainHeap(heap)) {
            Log.w(TAG, "capture buffer in heap " + heap + ": the frame capture cannot reach it");
            return false;
        }
        Log.i(TAG, "capture buffer heap " + (heap == null ? "unknown" : heap));
        try (FileInputStream f = new FileInputStream(fds[0].getFileDescriptor())) {
            FileChannel ch = f.getChannel();
            size = (int) ch.size();                         // a dma-buf's size (fstat)
            if (size < t.width * t.height * 4) {
                Log.w(TAG, "capture buffer: " + size + " bytes for " + t.width + "x" + t.height);
                return false;
            }
            map = ch.map(FileChannel.MapMode.READ_ONLY, 0, size);
        }
        map.order(ByteOrder.LITTLE_ENDIAN);
        return true;
    }

    /** The kernel's fdinfo text of one of our descriptors, null when unreadable. */
    private static String fdinfo(int fd) {
        try {
            return new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get("/proc/self/fdinfo/" + fd)),
                    java.nio.charset.StandardCharsets.US_ASCII);
        } catch (Exception e) {
            return null;
        }
    }

    /** One frame's lit pixels with the tuning's black level (host tests, the default); negative when it failed. */
    int next() throws Exception {
        FrameHub.Shot shot = next(-1, 0, t.level.black, t.level.noiseMax, allow);
        return shot == null ? -1 : shot.lit;
    }

    @Override public int width() { return t.width; }

    @Override public int height() { return t.height; }

    @Override public FrameHub.Shot next(int bar, int subtitle, int black, int noiseMax, int allowance) throws Exception {
        return next(bar, subtitle, black, noiseMax, allowance, FrameHub.FEED_NONE);
    }

    @Override public String refused() { return lastRet == VssWire.SECURE_VIDEO ? "secure" : "no_video"; }

    /**
     * The point of the analysis feed: VSS 8, the video before the OSD blend (stock vendor/bin/Cap of the TITAN / X50
     * 1.3.38 dump: MI 7 VOP2 without the OSD; the VSS service maps 9 VIDEO_WITH_UI to MI 7 + OSD and 8 to MI 7 alone,
     * an earlier change RE), so a waveform never measures Lumen's own card or a menu. The light modules keep the
     * tuning's point ({@code t.point}, 9: the picture as shown, UI included). A unit that refuses 8 while 9 answers
     * gives the feed at 9 (and says so: {@link #feedOsd}). Not live-checked yet: the first feed probe line proves it.
     */
    static final int FEED_POINT = 8;
    private int feedPoint = FEED_POINT;

    @Override public int feedPoint() { return feedPoint; }

    @Override public boolean feedOsd() { return feedPoint != FEED_POINT; }

    /** One capture at {@code point} into the map: its layout, null when the capture failed (lastRet says why). */
    private VssWire.Layout grab(int point) throws Exception {
        int[] r = hal.vssCapture(handle, point, t.width, t.height, fds[0], size);
        int ret = r == null ? -1 : r[0];
        if (ret != VssWire.OK) {
            if (ret != lastRet) Log.i(TAG, "captureOneSync " + ret + (ret == VssWire.SECURE_VIDEO ? " (secure video)" : "")
                    + " at point " + point);
            lastRet = ret;
            return null;
        }
        lastRet = ret;
        VssWire.Layout l = VssWire.read(VssWire.REQUEST, r);
        int named = r.length > 3 ? r[3] : -1;
        if (named != lastNamed && l.format != VssWire.REQUEST) {
            Log.i(TAG, "the capture names format " + named + ": read as " + l.name());
        }
        lastNamed = named;
        long now = android.os.SystemClock.uptimeMillis();
        if (probeAt < 0 || now - probeAt >= PROBE_MS) {
            probeAt = now;
            Log.i(TAG, "capture probe (point " + point + "): " + VssWire.probe(map, t.width, t.height, t.width * l.bpp, l,
                    VssWire.REQUEST, named));
        }
        return l;
    }

    /**
     * One step: the light modules' capture at the tuning's point (stats and lit pixels in one pass) when they asked
     * or nothing else is asked, and with {@code feed} the analysis feed of Core API level 9 (org.lumen.core.FrameFeed)
     * from a capture at {@link #FEED_POINT}; both only for the asked layout (R,G,B,A in memory, the one FrameStats reads).
     */
    @Override public FrameHub.Shot next(int bar, int subtitle, int black, int noiseMax, int allowance, int feed)
            throws Exception {
        if (!session || map == null) return null;
        boolean light = bar >= 0 || black >= 0;
        FrameStats s = null;
        int lit = FrameStats.NO_LIT;
        if (light || feed == FrameHub.FEED_NONE) {
            VssWire.Layout l = grab(t.point);
            if (l == null) return null;
            int pitch = t.width * l.bpp;
            if (l.format == VssWire.REQUEST) {              // one pass: the stats and the lit pixels together
                s = FrameStats.scan(map, t.width, t.height, pitch, bar, subtitle, black, noiseMax, allowance);
                lit = s.lit;
            } else if (black >= 0) {
                lit = VssWire.lit(map, t.width, t.height, pitch, l, black, noiseMax, allowance);
            }
        }
        org.lumen.core.FrameFeed f = null;
        if (feed != FrameHub.FEED_NONE) {
            VssWire.Layout l = grab(feedPoint);
            if (l == null && feedPoint != t.point && lastRet != VssWire.SECURE_VIDEO && grab(t.point) != null) {
                Log.i(TAG, "point " + feedPoint + " refused while point " + t.point + " answers: the feed at " + t.point);
                feedPoint = t.point;
                l = grab(feedPoint);
            }
            if (l != null && l.format == VssWire.REQUEST) {
                f = org.lumen.core.FrameFeed.reduce(0, map, t.width, t.height, t.width * l.bpp, feed == FrameHub.FEED_PLANES);
            }
            if (!light && f == null) return null;
        }
        return new FrameHub.Shot(bar >= 0 ? s : null, lit, f);
    }

    @Override public void close() {
        if (session) {
            session = false;
            try {
                hal.vssClear(handle);
            } catch (Exception e) {
                Log.w(TAG, "clear: " + e);
            }
        }
        map = null;
        if (fds != null) {
            for (ParcelFileDescriptor f : fds) {
                try {
                    if (f != null) f.close();
                } catch (Exception ignored) {
                    // closing a descriptor of ours
                }
            }
            fds = null;
        }
        if (buffer != null) buffer.close();
        buffer = null;
        release();
    }

    private void release() {
        synchronized (VssFrames.class) {
            if (sOwner == this) sOwner = null;
        }
    }
}
