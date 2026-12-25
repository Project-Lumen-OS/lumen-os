// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.aipq;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The frame capture of MediaTek: what its service is sent, byte for byte as its own client sends it, what it answers, and which pixels of its frame are
 * not black. One wrong byte order once made every frame a picture, so that the light never went off.
 */
final class VssWireTest {
    private static final BlackFrame.Level VIDEO_BLACK = BlackFrame.Level.VIDEO_BLACK;
    private static final int W = 640, H = 360, ALLOWED = VIDEO_BLACK.allowance(W, H);

    /** A parcel, one word a cell: a long takes two, and so does a file descriptor. */
    private static final class Parcel implements VssWire.Out, VssWire.In {
        final List<String> cells = new ArrayList<>();
        int pos;

        static Parcel of(int... words) {
            Parcel p = new Parcel();
            for (int w : words) p.i32(w);
            p.pos = 0;
            return p;
        }

        private void put(String v) {
            while (cells.size() <= pos / 4) cells.add("_");
            cells.set(pos / 4, v);
            pos += 4;
        }

        @Override public void i32(int v) { put(Integer.toString(v)); }

        @Override public void i64(long v) {
            put(Long.toString(v));
            put("high");
        }

        @Override public void fd() {
            put("1");
            put("fd");
        }

        @Override public int pos() { return pos; }
        @Override public void seek(int p) { pos = p; }

        @Override public int i32() {
            pos += 4;
            return Integer.parseInt(cells.get(pos / 4 - 1));
        }

        @Override public long i64() { throw new AssertionError("no answer has a long that is read"); }
    }

    // ------------------------------------------------------------------ the calls
    @Test
    void theServiceIsAskedAsByItsOwnClient() {
        Parcel p = new Parcel();
        VssWire.capture(p, 7, 9, 640, 360, 921600);
        assertThat(String.join(" ", p.cells)).isEqualTo("7 1 88 9 1 20 0 0 3840 2160 640 360 6 0 0 1 20 1 1 fd 0 921600 0 high");
    }

    @Test
    void theAnswerToTheStart() {
        assertThat(VssWire.prepared(Parcel.of(1, 12, 5, 0))).asList().containsExactly(0, 5).inOrder();
        assertThat(VssWire.prepared(Parcel.of(1, 12, 0, 3))).asList().containsExactly(3, 0).inOrder();
        assertThat(VssWire.prepared(Parcel.of(1, 8, 5, 99))).asList().containsExactly(-1, 5).inOrder();
        assertThat(VssWire.prepared(Parcel.of(1, 4, 99))).asList().containsExactly(-1, 0).inOrder();
        assertThat(VssWire.prepared(Parcel.of(0))).isNull();
        Parcel longer = Parcel.of(1, 20, 5, 0, 77, 78);                            // a later version says more
        VssWire.prepared(longer);
        assertThat(longer.pos).isEqualTo(24);
    }

    @Test
    void theAnswerWithAFrame() {
        Parcel p = Parcel.of(1, 60, 1, 40, 5, 2, 640, 360, 8, 70, 71, 72, 73, 0, 74, 75);
        assertThat(VssWire.captured(p)).asList().containsExactly(0, 640, 360, 8).inOrder();
        assertThat(p.pos).isEqualTo(64);
        assertThat(VssWire.captured(Parcel.of(1, 52, 1, 40, 5, 2, 0, 0, 0, 0, 0, 0, 0, 0))).asList().containsExactly(0, 0, 0, 0).inOrder();
        assertThat(VssWire.captured(Parcel.of(1, 12, 0, 2))).asList().containsExactly(2, -1, -1, -1).inOrder();       // a protected film
        assertThat(VssWire.captured(Parcel.of(1, 28, 1, 16, 5, 2, 640, 3))).asList().containsExactly(3, 640, -1, -1).inOrder();
        assertThat(VssWire.captured(Parcel.of(1, 8, 0, 99))).asList().containsExactly(-1, -1, -1, -1).inOrder();
        assertThat(VssWire.captured(Parcel.of(1, 4, 99))).asList().containsExactly(-1, -1, -1, -1).inOrder();
        assertThat(VssWire.captured(Parcel.of(0))).isNull();
    }

    @Test
    void theBufferOfAndroid() {
        int magic = 0x47423031;
        int[] words = new int[17];
        System.arraycopy(new int[] {52, 2, magic, 640, 360, 656}, 0, words, 0, 6);
        Parcel p = Parcel.of(words);
        assertThat(VssWire.graphicBuffer(p)).asList().containsExactly(2, 640, 360, 656).inOrder();
        assertThat(p.pos).isEqualTo(8 + 52);                                       // at the first descriptor
        words[0] = 50;
        p = Parcel.of(words);
        VssWire.graphicBuffer(p);
        assertThat(p.pos).isEqualTo(8 + 52);
        assertThat(VssWire.graphicBuffer(Parcel.of(16, 1, magic, 1, 2, 3))).asList().containsExactly(1, 1, 2, 3).inOrder();
        assertThat(VssWire.graphicBuffer(Parcel.of(52, 1, 0x1234, 0, 0, 0))).isNull();
        assertThat(VssWire.graphicBuffer(Parcel.of(52, 0, magic, 0, 0, 0))).isNull();
        assertThat(VssWire.graphicBuffer(Parcel.of(12, 1, magic, 0, 0, 0))).isNull();
    }

    /** Some builds of the service leave the size and the format of their answer empty. */
    @ParameterizedTest
    @CsvSource({"0, 0, 0, 6", "-1, -1, -1, 6", "640, 360, 0, 0", "640, 360, 8, 8", "640, 360, 2, 2", "640, 360, 9, 9", "640, 360, 6, 6", "640, 0, 8, 6", "0, 360, 8, 6", "640, 360, 5, 6"})
    void theFrameIsReadAsTheAnswerNamesItWhereItDoes(int width, int height, int named, int read) {
        assertThat(VssWire.read(VssWire.REQUEST, new int[] {0, width, height, named}).format).isEqualTo(read);
    }

    @Test
    void withoutAWholeAnswerTheFrameIsReadAsAsked() {
        assertThat(VssWire.read(6, null).format).isEqualTo(6);
        assertThat(VssWire.read(6, new int[] {0, 640, 360}).format).isEqualTo(6);
        assertThat(VssWire.asked().format).isEqualTo(6);
        assertThat(VssWire.Layout.of(5)).isNull();
    }

    // ------------------------------------------------------------------ frames
    /** Which byte of a pixel is R, G, B and the fourth one. */
    private static int[] order(int format) {
        switch (format) {
            case 6: return new int[] {0, 1, 2, 3};
            case 2: return new int[] {2, 1, 0, 3};
            case 8: return new int[] {3, 2, 1, 0};
            default: return new int[] {1, 2, 3, 0};
        }
    }

    private static void pixel(ByteBuffer f, int format, int w, int x, int y, int r, int g, int b) {
        int[] at = order(format);
        int p = (y * w + x) * 4;
        f.put(p + at[0], (byte) r).put(p + at[1], (byte) g).put(p + at[2], (byte) b).put(p + at[3], (byte) 255);
    }

    private static ByteBuffer rgb(int format, int w, int h, int r, int g, int b) {
        ByteBuffer f = ByteBuffer.allocate(w * h * 4).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < w * h; i++) pixel(f, format, w, i % w, i / w, r, g, b);
        return f;
    }

    /** A frame of grey in Y, C, Y, C, or in C, Y, C, Y. */
    private static ByteBuffer yuv(boolean chromaFirst, int w, int h, int y) {
        ByteBuffer f = ByteBuffer.allocate(w * h * 2).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < w * h; i++) f.put(i * 2 + (chromaFirst ? 1 : 0), (byte) y).put(i * 2 + (chromaFirst ? 0 : 1), (byte) 128);
        return f;
    }

    private static void luma(ByteBuffer f, boolean chromaFirst, int x, int y, int v) { f.put((y * W + x) * 2 + (chromaFirst ? 1 : 0), (byte) v); }

    private static int lit(ByteBuffer f, int format) {
        VssWire.Layout l = VssWire.Layout.of(format);
        return VssWire.lit(f, W, H, W * l.bpp, l, VIDEO_BLACK.black, VIDEO_BLACK.noiseMax, ALLOWED);
    }

    @ParameterizedTest
    @ValueSource(ints = {6, 2, 8, 9})
    void everyByteOrderSeesTheSame(int format) {
        assertThat(VssWire.Layout.of(format).rgb()).isTrue();
        assertThat(lit(rgb(format, W, H, 0, 0, 0), format)).isEqualTo(0);
        assertThat(lit(rgb(format, W, H, 16, 16, 16), format)).isEqualTo(0);
        assertThat(lit(rgb(format, W, H, 17, 17, 17), format)).isEqualTo(ALLOWED + 1);
        ByteBuffer noise = rgb(format, W, H, 0, 0, 0);
        for (int i = 0; i < ALLOWED; i++) pixel(noise, format, W, i * 37 % W, i * 11 % H, 40, 30, 20);
        assertThat(lit(noise, format)).isEqualTo(ALLOWED);
        pixel(noise, format, W, W - 1, H - 1, 0, 0, 30);
        assertThat(lit(noise, format)).isEqualTo(ALLOWED + 1);
        for (int[] colour : new int[][] {{65, 0, 0}, {0, 65, 0}, {0, 0, 65}}) {
            ByteBuffer subtitle = rgb(format, W, H, 0, 0, 0);
            pixel(subtitle, format, W, 320, 300, colour[0], colour[1], colour[2]);
            assertThat(lit(subtitle, format)).isEqualTo(BlackFrame.PICTURE);
        }
        ByteBuffer line = rgb(format, W, H, 0, 0, 0);
        for (int y = 0; y < H; y++) pixel(line, format, W, 5, y, 64, 0, 0);
        assertThat(lit(line, format)).isEqualTo(ALLOWED + 1);
    }

    /** The fourth byte is always 255, and read as a colour it was a picture. */
    @Test
    void aFrameIsReadInTheOrderThatWasAskedFor() {
        assertThat(VssWire.lit(rgb(VssWire.REQUEST, W, H, 0, 0, 0), W, H, W * 4, 16, 64, ALLOWED)).isEqualTo(0);
        assertThat(VssWire.lit(rgb(8, W, H, 0, 0, 0), W, H, W * 4, 16, 64, ALLOWED)).isEqualTo(BlackFrame.PICTURE);
    }

    /** What lies between the end of a row and the next one is no pixel. */
    @Test
    void rowsMayBeLongerThanThePicture() {
        int w = 8, h = 4, pitch = w * 4 + 16;
        ByteBuffer f = ByteBuffer.allocate(pitch * h).order(ByteOrder.LITTLE_ENDIAN);
        f.put(w * 4, (byte) 255);
        assertThat(VssWire.lit(f, w, h, pitch, 3, 3, 0)).isEqualTo(0);
        f.put(pitch * 3 + (w - 1) * 4, (byte) 9);
        assertThat(VssWire.lit(f, w, h, pitch, 3, 3, 0)).isEqualTo(BlackFrame.PICTURE);
        assertThat(VssWire.lit(f, w, h, pitch, 8, 9, 5)).isEqualTo(1);
    }

    /** Black is 16 in a film and 0 in a picture of a computer. */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void aFrameOfGreyAndColourIsReadByItsGrey(boolean chromaFirst) {
        assertThat(VssWire.Layout.of(0).rgb()).isFalse();
        for (int black : new int[] {16, 0}) assertThat(lit(yuv(chromaFirst, W, H, black), 0)).isEqualTo(0);
        assertThat(lit(yuv(chromaFirst, W, H, 40), 0)).isEqualTo(ALLOWED + 1);
        for (int x : new int[] {320, 321}) {
            ByteBuffer subtitle = yuv(chromaFirst, W, H, 16);
            luma(subtitle, chromaFirst, x, 300, 81);
            assertThat(lit(subtitle, 0)).isEqualTo(BlackFrame.PICTURE);
            luma(subtitle, chromaFirst, x, 300, 80);
            assertThat(lit(subtitle, 0)).isEqualTo(1);
            luma(subtitle, chromaFirst, x, 300, 32);
            assertThat(lit(subtitle, 0)).isEqualTo(0);
        }
        ByteBuffer computer = yuv(chromaFirst, W, H, 0);
        luma(computer, chromaFirst, 10, 10, 17);
        assertThat(lit(computer, 0)).isEqualTo(1);
        ByteBuffer between = yuv(chromaFirst, W, H, 16);
        luma(between, chromaFirst, 0, 0, 2);
        luma(between, chromaFirst, 1, 0, 20);
        assertThat(lit(between, 0)).isEqualTo(1);
    }

    /** Which bytes are grey is seen in the frame alone, because colour stays near its middle. */
    @Test
    void theGreyBytesAreFound() {
        for (int away = 0; away < 24; away++) assertThat(greyOf(6, 2, 12, away, 16)).contains("(luma at byte " + away % 2 + ",");
        assertThat(greyOf(6, 2, 12)).contains("(luma at byte 0,");
        assertThat(greyOf(5, 1, 12, 0, 16, 9, 0, 11, 0)).contains("(luma at byte 0,");         // the last pixel of an odd width has no partner
        for (int dark = 0; dark < 12; dark++) {
            ByteBuffer f = yuv(false, 6, 2, 40);
            f.put(dark * 2, (byte) 5);
            assertThat(VssWire.probe(f, 6, 2, 12, VssWire.Layout.of(0), 6, 0)).endsWith("darkest 5 (luma at byte 0, black 5)");
        }
    }

    /** The report of a frame that is 128 everywhere but at these places. */
    private static String greyOf(int w, int h, int pitch, int... bytes) {
        ByteBuffer f = ByteBuffer.allocate(pitch * h).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < f.capacity(); i++) f.put(i, (byte) 128);
        for (int i = 0; i < bytes.length; i += 2) f.put(bytes[i], (byte) bytes[i + 1]);
        return VssWire.probe(f, w, h, pitch, VssWire.Layout.of(0), 6, 0);
    }

    /** Lumen Core counts the same in the pass that also reads the light of the scene. */
    @Test
    void coreCountsTheSameInItsOnePass() {
        Random r = new Random(1214);
        for (int i = 0; i < 400; i++) {
            int w = 8 + r.nextInt(60), h = 8 + r.nextInt(40), bars = r.nextInt(4) == 0 ? r.nextInt(h / 3) : 0, kind = r.nextInt(4);
            ByteBuffer f = ByteBuffer.allocate(w * h * 4).order(ByteOrder.LITTLE_ENDIAN);
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    int most = y < bars || y >= h - bars ? kind == 0 ? 3 : 1 : kind == 1 ? 6 : kind == 2 && r.nextInt(500) != 0 ? 1 : 256;
                    pixel(f, 6, w, x, y, r.nextInt(most), r.nextInt(most), r.nextInt(most));
                }
            }
            int black = r.nextInt(20), noise = black + r.nextInt(80), allow = r.nextInt(3) == 0 ? 0 : r.nextInt(400);
            int lit = VssWire.lit(f, w, h, w * 4, black, noise, allow);
            assertWithMessage("frame " + i).that(FrameStats.scan(f, w, h, w * 4, r.nextBoolean() ? r.nextInt(40) : -1, r.nextInt(200), black, noise, allow).lit).isEqualTo(lit);
            assertWithMessage("frame " + i).that(FrameStats.lit(f, w, h, w * 4, black, noise, allow)).isEqualTo(lit);
        }
    }

    // ------------------------------------------------------------------ the line of a problem report
    @Test
    void aReportShowsWhatTheCaptureDelivers() {
        ByteBuffer f = rgb(6, 4, 2, 0, 0, 0);
        pixel(f, 6, 4, 2, 1, 16, 128, 130);
        assertThat(VssWire.probe(f, 4, 2, 16, VssWire.Layout.of(6), 6, 0)).isEqualTo("format asked 6, reply 0, read 6 (ABGR8888, bytes R G B A); centre bytes 16 128 130 255; "
                + "byte min..max 0..16 0..128 0..130 255..255; darkest 0");
        for (int[] c : new int[][] {{9, 7, 8}, {7, 9, 8}, {7, 8, 9}}) {
            assertThat(VssWire.probe(rgb(8, 4, 2, c[0], c[1], c[2]), 4, 2, 16, VssWire.Layout.of(8), 6, 8)).endsWith("darkest 9");
        }
        ByteBuffer y = yuv(false, 4, 2, 16);
        y.put((1 * 4 + 2) * 2, (byte) 20);
        assertThat(VssWire.probe(y, 4, 2, 8, VssWire.Layout.of(0), 6, 0)).isEqualTo("format asked 6, reply 0, read 0 (YUV422, 2 pixels in 4 bytes); centre bytes 20 128 16 128; "
                + "byte min..max 16..20 128..128 16..16 128..128; darkest 16 (luma at byte 0, black 16)");
        assertThat(VssWire.probe(yuv(true, 4, 2, 3), 4, 2, 8, VssWire.Layout.of(0), 6, 0)).endsWith("darkest 3 (luma at byte 1, black 3)");
        List<String> names = new ArrayList<>();
        for (int format : new int[] {6, 2, 8, 9, 0}) names.add(VssWire.Layout.of(format).name());
        assertThat(names).containsExactly("ABGR8888, bytes R G B A", "ARGB8888, bytes B G R A", "RGBA8888, bytes A B G R", "BGRA8888, bytes A R G B", "YUV422, 2 pixels in 4 bytes").inOrder();
    }
}
