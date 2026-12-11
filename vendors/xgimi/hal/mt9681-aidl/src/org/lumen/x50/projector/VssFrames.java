// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import android.hardware.HardwareBuffer;
import android.os.ParcelFileDescriptor;
import android.util.Log;

import org.lumen.aipq.BlackFrame;
import org.lumen.aipq.FrameStats;
import org.lumen.aipq.VssWire;

import java.io.FileInputStream;
import java.nio.ByteOrder;
import java.nio.MappedByteBuffer;
import java.nio.channels.FileChannel;

/**
 * The one frame capture of the MT9681 lines for Lumen Core's "frames" (X50ModuleCaps: Turn off light on black frames,
 * Dynamic laser, ClipGuard, each a Store module that gets numbers, never the frame):
 * MediaTek's stock frame capture service (VSS V1) through the family's one HAL client ({@link CaptureHal} = Gmpf, its
 * own guard: version 1 and the stock hash), with the calls of its stock client in its order: vssInit, prepare,
 * captureOneSync per frame, clear. The service writes each frame by DMA into a buffer the client hands over (a
 * NativeHandle with one dma-buf descriptor): ours is a HardwareBuffer the size of the capture, read through a read-only
 * map. A closed guard, a refusal (secure video) or an error is a failed capture, which never switches the light off.
 * Nothing is saved: each frame is reduced to one number in memory.
 *
 * <p>One capture for every module: only one instance holds a VSS session at a time
 * ({@link #open} refuses while another one has it), and while a module wants frame stats each captured frame also gives
 * its {@link FrameStats} ({@link #wantStats}, {@link #lastStats}) from the same buffer.
 */
final class VssFrames implements X50ModuleCaps.Capture {
    private static final String TAG = "LumenBlackFrame";

    private final BlackFrame.Tuning t;
    private final int allow;
    private final CaptureHal hal;
    private boolean session;
    private int handle, size, lastRet = Integer.MIN_VALUE;
    private HardwareBuffer buffer;
    private ParcelFileDescriptor[] fds;
    private MappedByteBuffer map;
    /** The instance that holds the one VSS session of this app, null when none. */
    private static VssFrames sOwner;
    /** Frame stats wanted (Dynamic laser): the bar luma and the subtitle band, -1 = not wanted. */
    private static volatile int sBar = -1, sSub;
    private static volatile FrameStats sStats;
    private static volatile long sStatsAt = -1;

    /** The frame source over the family's HAL client. */
    VssFrames(BlackFrame.Tuning t) {
        this(t, new Gmpf());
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
        Log.i(TAG, "capture session " + handle + ": " + t.width + "x" + t.height + " RGBA, point " + t.point + ", buffer "
                + size + " bytes");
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

    /** One frame with the tuning's black level (host tests, the default). */
    int next() throws Exception { return next(t.level.black, t.level.noiseMax, allow); }

    @Override public int width() { return t.width; }

    @Override public int height() { return t.height; }

    @Override public int next(int black, int noiseMax, int allowance) throws Exception {
        if (!session || map == null) return -1;
        int[] r = hal.vssCapture(handle, t.point, t.width, t.height, fds[0], size);
        int ret = r == null ? -1 : r[0];
        if (ret != VssWire.OK) {
            if (ret != lastRet) Log.i(TAG, "captureOneSync " + ret + (ret == VssWire.SECURE_VIDEO ? " (secure video)" : ""));
            lastRet = ret;
            return -1;
        }
        lastRet = ret;
        int bar = sBar;
        if (bar >= 0) {
            sStats = FrameStats.of(map, t.width, t.height, t.width * 4, bar, sSub);
            sStatsAt = android.os.SystemClock.uptimeMillis();
        }
        return VssWire.lit(map, t.width, t.height, t.width * 4, black, noiseMax, allowance);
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

    @Override public void wantStats(int bar, int subtitle) { want(bar, subtitle); }

    @Override public FrameStats lastStats(long now, long maxAgeMs) { return last(now, maxAgeMs); }

    /** A module wants the stats of each frame ({@code bar} &lt; 0: no more). */
    static void want(int bar, int subtitle) {
        sSub = subtitle;
        sBar = bar;
        if (bar < 0) sStats = null;
    }

    /** The stats of the last captured frame when it is at most {@code maxAgeMs} old, else null. */
    static FrameStats last(long now, long maxAgeMs) {
        FrameStats s = sStats;
        long at = sStatsAt;
        return s != null && at >= 0 && now - at <= maxAgeMs ? s : null;
    }
}
