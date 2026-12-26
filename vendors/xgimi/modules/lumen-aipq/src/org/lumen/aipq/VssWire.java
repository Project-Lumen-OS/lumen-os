// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.aipq;

import java.nio.ByteBuffer;

/**
 * The wire of MediaTek's stock frame capture service (VSS, stable AIDL vendor.mediatek.tv.mtkvsscapture V1, interface
 * hash 54aac0d19bbd5023d286347396c1febb6b404864), as its own stock Java client /vendor/framework/com.mediatek.VSSCapture.jar writes and reads it
 * (IMtkVssCapture$Stub$Proxy, CaptureInfo, CropRect, NativeHandle, PrepareRet, CaptureRet). The same V1 interface and
 * hash on every MT9681 line (X50, TITAN, RS30 old and 3.5, RS30 flagship, MIRA, AURA) and the service running on the
 * MT5877 lines (stock getprop init.svc.tv-mtkvsscapture-hal-1-0). Plain Java over {@link Out} / {@link In}, so host
 * tests read every byte position. The calls go only through the family's one HAL client (the MT9681 projectors' Gmpf,
 * interface MTK_VSS with its own guard: version 1 and that hash; codes in its HalCodes, proven against
 * vendors/xgimi/hal-tables/mtk-vss-aidl/aidl_codes_vss_v1.tsv), which puts this wire on its parcels.
 */
public final class VssWire {
    private VssWire() {}

    /** VssReturn.OK, SECURE_VIDEO; BufferType.NATIVE_HANDLE. */
    public static final int OK = 0, SECURE_VIDEO = 2, NATIVE_HANDLE = 0;
    /**
     * OutputFormat, the same numbers as the MI capture's own enum: the service hands any value below 14 to the capture
     * unchanged and anything else as YUV422 (vendor.mediatek.tv.mtkvsscapture-V1-service _setCaptureParams, TITAN
     * v1.2.99 to v1.3.44 and X50 builds). A name spells the 32-bit word from its top byte, so in memory the bytes come
     * the other way round: ABGR8888 is R, G, B, A and RGBA8888 is A, B, G, R.
     */
    public static final int YUV422 = 0, ARGB8888 = 2, ABGR8888 = 6, RGBA8888 = 8, BGRA8888 = 9;
    /**
     * The format Lumen asks for: the one MediaTek's stock client sends for its own RGBA8888, R, G, B, A in memory
     * (com.mediatek.VSSCapture.jar _MappingFormatVss2Service: RGBA8888 0 -> 6, BGRA8888 7 -> 2, YUV422 4 -> 0; the same
     * jar on every MT9681 line). Asking for 8 gave A, B, G, R, so the alpha byte made every pixel a picture.
     */
    public static final int REQUEST = ABGR8888;

    /**
     * Where a capture format keeps the picture of a pixel. RGB formats: 4 bytes a pixel and the shift of R, G and B in
     * the little endian word. YUV422: 2 pixels in 4 bytes (Y, C, Y, C or C, Y, C, Y); which pair is luma and where the
     * frame's black lies come from the frame itself ({@link Luma}), the chroma counts as neutral.
     */
    public static final class Layout {
        public final int format;
        /** Bytes per pixel. */
        public final int bpp;
        final int r, g, b;

        private Layout(int format, int bpp, int r, int g, int b) {
            this.format = format;
            this.bpp = bpp;
            this.r = r;
            this.g = g;
            this.b = b;
        }

        /** The layout of an OutputFormat, null for one Lumen does not read. */
        public static Layout of(int format) {
            switch (format) {
                case ABGR8888: return new Layout(format, 4, 0, 8, 16);
                case ARGB8888: return new Layout(format, 4, 16, 8, 0);
                case RGBA8888: return new Layout(format, 4, 24, 16, 8);
                case BGRA8888: return new Layout(format, 4, 8, 16, 24);
                case YUV422: return new Layout(format, 2, -1, -1, -1);
                default: return null;
            }
        }

        public boolean rgb() { return bpp == 4; }

        /** The format's name and its bytes in memory, for the log. */
        public String name() {
            switch (format) {
                case ABGR8888: return "ABGR8888, bytes R G B A";
                case ARGB8888: return "ARGB8888, bytes B G R A";
                case RGBA8888: return "RGBA8888, bytes A B G R";
                case BGRA8888: return "BGRA8888, bytes A R G B";
                default: return "YUV422, 2 pixels in 4 bytes";
            }
        }
    }

    /** The layout Lumen reads, null when there is none for what was asked. */
    public static Layout asked() { return Layout.of(REQUEST); }

    /**
     * The layout of a captured frame: what was asked, unless the reply names another format Lumen can read in an
     * output info the service filled (a width and a height). The stock service of the 64-bit builds leaves the output
     * info's width, height and format 0, so its frames are read as asked.
     */
    public static Layout read(int asked, int[] reply) {
        Layout a = Layout.of(asked);
        if (reply == null || reply.length < 4 || reply[1] <= 0 || reply[2] <= 0 || reply[3] == asked) return a;
        Layout r = Layout.of(reply[3]);
        return r == null ? a : r;
    }

    /**
     * Luma of a YUV422 frame: which byte of a 4-byte pair of pixels is the first luma (0 for Y, C, Y, C, 1 for C, Y,
     * C, Y: the other pair stays nearer the neutral 128 over the frame) and the frame's black, the darkest luma but at
     * most 16 (limited range video black is 16, full range 0).
     */
    static final class Luma {
        /** The first luma byte of a pair, the darkest luma, the frame's black. */
        final int at, floor, base;

        private Luma(int at, int floor) {
            this.at = at;
            this.floor = floor;
            this.base = Math.min(16, floor);
        }

        static Luma of(ByteBuffer b, int w, int h, int pitch) {
            long even = 0, odd = 0;
            for (int y = 0; y < h; y++) {
                for (int x = 0; x + 1 < w; x += 2) {
                    int p = y * pitch + x * 2;
                    even += Math.abs((b.get(p) & 0xff) - 128) + Math.abs((b.get(p + 2) & 0xff) - 128);
                    odd += Math.abs((b.get(p + 1) & 0xff) - 128) + Math.abs((b.get(p + 3) & 0xff) - 128);
                }
            }
            int at = even >= odd ? 0 : 1;
            int floor = 255;
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) floor = Math.min(floor, b.get(y * pitch + (x >> 1) * 4 + at + ((x & 1) << 1)) & 0xff);
            }
            return new Luma(at, floor);
        }
    }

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
        o.i32(REQUEST);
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

    /**
     * captureOneSync's reply after the exception header: {vssRet, width, height, format} (the output info's; -1 each
     * when the reply has none), null without a result.
     */
    public static int[] captured(In in) {
        if (in.i32() == 0) return null;
        int start = in.pos(), size = in.i32();
        int[] f = {-1, -1, -1, -1, -1};                     // OutputInfo: vssHandle, index, width, height, format, ...
        if (size > 4 && in.i32() != 0) {
            int s2 = in.pos(), size2 = in.i32();
            for (int i = 0; i < f.length && size2 > 4 + 4 * i; i++) f[i] = in.i32();
            in.seek(s2 + size2);
        }
        int ret = in.pos() - start < size ? in.i32() : -1;
        in.seek(start + size);
        return new int[]{ret, f[2], f[3], f[4]};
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
     * The lit pixels of {@code w} x {@code h} pixels of the asked format (R, G, B, A), {@code pitch} bytes a row
     * ({@link #lit(ByteBuffer, int, int, int, Layout, int, int, int)}).
     */
    public static int lit(ByteBuffer b, int w, int h, int pitch, int black, int noiseMax, int allow) {
        return lit(b, w, h, pitch, asked(), black, noiseMax, allow);
    }

    /**
     * The lit pixels of {@code w} x {@code h} pixels of layout {@code l}, {@code pitch} bytes a row, in a little endian
     * buffer under a level (org.lumen.aipq.BlackFrame.Level): a pixel is lit when its value is above {@code black},
     * the value being the largest of R, G and B (the alpha byte never counts), or for YUV422 the luma above the
     * frame's own black ({@link Luma}: limited 16, full 0; the chroma is neutral). The scan stops at the first pixel
     * above {@code noiseMax} (a picture: a subtitle, a menu; returns BlackFrame.PICTURE) and once more than
     * {@code allow} pixels are lit (returns {@code allow + 1}): either way the frame is not black, and the light comes
     * back at that frame.
     */
    public static int lit(ByteBuffer b, int w, int h, int pitch, Layout l, int black, int noiseMax, int allow) {
        boolean rgb = l.rgb();
        Luma luma = rgb ? null : Luma.of(b, w, h, pitch);
        int base = rgb ? 0 : luma.base;
        int lit = 0;
        for (int y = 0; y < h; y++) {
            int row = y * pitch;
            for (int x = 0; x < w; x++) {
                int m;
                if (rgb) {
                    int v = b.getInt(row + x * 4);
                    m = Math.max((v >>> l.r) & 0xff, Math.max((v >>> l.g) & 0xff, (v >>> l.b) & 0xff));
                } else {
                    m = (b.get(row + (x >> 1) * 4 + luma.at + ((x & 1) << 1)) & 0xff) - base;
                }
                if (m <= black) continue;
                if (m > noiseMax) return BlackFrame.PICTURE;
                if (++lit > allow) return lit;
            }
        }
        return lit;
    }

    /**
     * One line for the log of what the capture really delivers (the next report proves the format): the format asked,
     * the one the reply named and the one read; the centre pixel's raw bytes (of its 4-byte pair for YUV422); every
     * byte position's lowest and highest value over the frame; and the frame's darkest value as read (RGB: the
     * darkest largest channel, YUV422: the darkest luma).
     */
    public static String probe(ByteBuffer b, int w, int h, int pitch, Layout l, int asked, int named) {
        int[] min = {255, 255, 255, 255}, max = new int[4];
        int floor = 255;
        Luma luma = l.rgb() ? null : Luma.of(b, w, h, pitch);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x += l.rgb() ? 1 : 2) {
                int p = y * pitch + x * l.bpp;
                for (int k = 0; k < 4; k++) {
                    int v = b.get(p + k) & 0xff;
                    min[k] = Math.min(min[k], v);
                    max[k] = Math.max(max[k], v);
                }
                if (l.rgb()) {
                    int v = b.getInt(p);
                    floor = Math.min(floor, Math.max((v >>> l.r) & 0xff, Math.max((v >>> l.g) & 0xff, (v >>> l.b) & 0xff)));
                }
            }
        }
        if (luma != null) floor = luma.floor;
        int c = (h / 2) * pitch + (l.rgb() ? (w / 2) * 4 : (w / 4) * 4);
        StringBuilder s = new StringBuilder("format asked ").append(asked).append(", reply ").append(named)
                .append(", read ").append(l.format).append(" (").append(l.name()).append("); centre bytes");
        for (int k = 0; k < 4; k++) s.append(' ').append(b.get(c + k) & 0xff);
        s.append("; byte min..max");
        for (int k = 0; k < 4; k++) s.append(' ').append(min[k]).append("..").append(max[k]);
        s.append("; darkest ").append(floor);
        if (luma != null) s.append(" (luma at byte ").append(luma.at).append(", black ").append(luma.base).append(')');
        return s.toString();
    }
}
