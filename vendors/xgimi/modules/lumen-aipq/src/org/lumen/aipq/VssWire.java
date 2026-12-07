// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.aipq;

import java.nio.ByteBuffer;

/**
 * The wire of MediaTek's stock frame capture service (VSS, stable AIDL vendor.mediatek.tv.mtkvsscapture V1, interface
 * hash 54aac0d19bbd5023d286347396c1febb6b404864), as its own stock Java client /vendor/framework/com.mediatek.VSSCapture.jar writes and reads it
 * (IMtkVssCapture$Stub$Proxy, CaptureInfo, CropRect, NativeHandle, PrepareRet, CaptureRet). The same V1 interface and
 * hash on every MT9681 line (X50, TITAN, RS30 old and 3.5, RS30 flagship, MIRA, AURA) and the service running on the
 * MT5877 lines (stock getprop init.svc.tv-mtkvsscapture-hal-1-0). Plain Java over {@link Out} / {@link In}, so host
 * tests read every byte position. The calls go only through the family's one HAL client (the X50 family's Gmpf,
 * interface MTK_VSS with its own guard: version 1 and that hash; codes in its HalCodes, proven against
 * vendors/xgimi/hal-tables/mtk-vss-aidl/aidl_codes_vss_v1.tsv), which puts this wire on its parcels.
 */
public final class VssWire {
    private VssWire() {}

    /** VssReturn.OK, SECURE_VIDEO; OutputFormat.RGBA8888; BufferType.NATIVE_HANDLE. */
    public static final int OK = 0, SECURE_VIDEO = 2, RGBA8888 = 8, NATIVE_HANDLE = 0;
    /** The source crop the stock client of the same SoC sends (setCrop(0, 0, 3840, 2160)). */
    static final int CROP_W = 3840, CROP_H = 2160;
    /** GraphicBuffer::flatten magic 'GB01'. */
    static final int GB01 = 0x47423031;

    /** A parcel being written: ints, longs, one file descriptor element, the write position. */
    public interface Out {
        void i32(int v);

        void i64(long v);

        /** One non-null element of a ParcelFileDescriptor array (writeTypedArray: 1, then the descriptor). */
        void fd();

        int pos();

        void seek(int pos);
    }

    /** A reply being read. */
    public interface In {
        int i32();

        long i64();

        int pos();

        void seek(int pos);
    }

    /**
     * captureOneSync's arguments after the interface token: the session handle, then CaptureInfo as writeTypedObject
     * writes it (1, the parcelable's size, capPoint, CropRect, width, height, outFormat, frameRate, bufferType, the
     * NativeHandle of our buffer with one descriptor and no ints, bufferSize, bufferIova).
     */
    public static void capture(Out o, int handle, int point, int w, int h, int size) {
        o.i32(handle);
        o.i32(1);
        int info = open(o);
        o.i32(point);
        o.i32(1);
        int crop = open(o);
        o.i32(0);
        o.i32(0);
        o.i32(CROP_W);
        o.i32(CROP_H);
        close(o, crop);
        o.i32(w);
        o.i32(h);
        o.i32(RGBA8888);
        o.i32(0);
        o.i32(NATIVE_HANDLE);
        o.i32(1);
        int nh = open(o);
        o.i32(1);
        o.fd();
        o.i32(0);
        close(o, nh);
        o.i32(size);
        o.i64(0L);
        close(o, info);
    }

    private static int open(Out o) {
        int at = o.pos();
        o.i32(0);
        return at;
    }

    private static void close(Out o, int at) {
        int end = o.pos();
        o.seek(at);
        o.i32(end - at);
        o.seek(end);
    }

    /** prepare's reply after the exception header: {vssRet, vssHandle}, null without a result. */
    public static int[] prepared(In in) {
        if (in.i32() == 0) return null;
        int start = in.pos(), size = in.i32();
        int handle = size > 4 ? in.i32() : 0;
        int ret = size > 8 ? in.i32() : -1;
        in.seek(start + size);
        return new int[]{ret, handle};
    }

    /** captureOneSync's reply after the exception header: {vssRet, width, height}, null without a result. */
    public static int[] captured(In in) {
        if (in.i32() == 0) return null;
        int start = in.pos(), size = in.i32();
        int w = -1, h = -1;
        if (size > 4 && in.i32() != 0) {
            int s2 = in.pos(), size2 = in.i32();
            int[] f = {-1, -1, -1, -1};                     // OutputInfo: vssHandle, index, width, height, ...
            for (int i = 0; i < f.length && size2 > 4 + 4 * i; i++) f[i] = in.i32();
            w = f[2];
            h = f[3];
            in.seek(s2 + size2);
        }
        int ret = in.pos() - start < size ? in.i32() : -1;
        in.seek(start + size);
        return new int[]{ret, w, h};
    }

    /**
     * HardwareBuffer.writeToParcel = Parcel::write(GraphicBuffer): the flattened size, the descriptor count, the payload
     * ('GB01', width, height, stride, ...) padded to 4 bytes, then the descriptors. Returns {descriptors, width, height,
     * stride} and leaves {@code in} at the first descriptor; null when it is no GraphicBuffer.
     */
    public static int[] graphicBuffer(In in) {
        int len = in.i32(), fds = in.i32();
        int start = in.pos();
        if (len < 16 || fds < 1 || in.i32() != GB01) return null;
        int w = in.i32(), h = in.i32(), stride = in.i32();
        in.seek(start + ((len + 3) & ~3));
        return new int[]{fds, w, h, stride};
    }

    /**
     * The lit pixels of {@code w} x {@code h} RGBA8888 pixels, {@code pitch} bytes a row, in a little endian buffer
     * under a level (org.lumen.aipq.BlackFrame.Level): a pixel is lit when the largest of its R, G and B is above
     * {@code black}. The scan stops at the first pixel above {@code noiseMax} (a picture: a subtitle, a menu; returns
     * BlackFrame.PICTURE) and once more than {@code allow} pixels are lit (returns {@code allow + 1}): either way the
     * frame is not black, and the light comes back at that frame.
     */
    public static int lit(ByteBuffer b, int w, int h, int pitch, int black, int noiseMax, int allow) {
        int lit = 0;
        for (int y = 0; y < h; y++) {
            int row = y * pitch;
            for (int x = 0; x < w; x++) {
                int v = b.getInt(row + x * 4);
                int m = Math.max(v & 0xff, Math.max((v >>> 8) & 0xff, (v >>> 16) & 0xff));
                if (m <= black) continue;
                if (m > noiseMax) return BlackFrame.PICTURE;
                if (++lit > allow) return lit;
            }
        }
        return lit;
    }
}
