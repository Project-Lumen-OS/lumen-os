// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import org.junit.jupiter.api.Test;

/** The analysis feed's reduction of a frame: the numbers every overlay shares, and the small planes. */
public class FrameFeedTest {
    /** A w x h RGBA frame, every pixel {@code rgb} (0xRRGGBB), {@code pad} spare bytes a row. */
    static ByteBuffer frame(int w, int h, int pad, int rgb) {
        ByteBuffer b = ByteBuffer.allocate((w * 4 + pad) * h).order(ByteOrder.LITTLE_ENDIAN);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int i = y * (w * 4 + pad) + x * 4;
                b.put(i, (byte) (rgb >> 16));
                b.put(i + 1, (byte) (rgb >> 8));
                b.put(i + 2, (byte) rgb);
                b.put(i + 3, (byte) 0xff);
            }
        }
        return b;
    }

    @Test
    public void feedOfAWhiteAndABlackFrame() {
        FrameFeed white = FrameFeed.reduce(1, frame(64, 36, 0, 0xffffff), 64, 36, 256, false);
        assertThat(white.max).isEqualTo(255);
        assertThat(white.apl).isEqualTo(1000);
        assertThat(white.p995).isEqualTo(255);
        assertThat(white.hist[255]).isEqualTo(64 * 36);
        assertThat(white.luma).isNull();
        FrameFeed black = FrameFeed.reduce(2, frame(64, 36, 8, 0), 64, 36, 264, true);
        assertThat(black.max).isEqualTo(0);
        assertThat(black.apl).isEqualTo(0);
        assertThat(black.p995).isEqualTo(0);
        assertThat(black.seq).isEqualTo(2);
    }

    @Test
    public void feedP995AndAplOfAFewHighlights() {
        // 1000 x 10 pixels: 9 970 black, 30 white: 0.3 % bright, so P99.5 is still black, the max white
        int w = 1000, h = 10;
        ByteBuffer b = frame(w, h, 0, 0);
        for (int k = 0; k < 30; k++) for (int c = 0; c < 3; c++) b.put(k * 4 + c, (byte) 0xff);
        FrameFeed f = FrameFeed.reduce(3, b, w, h, w * 4, false);
        assertThat(f.p995).isEqualTo(0);
        assertThat(f.max).isEqualTo(255);
        assertThat(f.apl).isEqualTo(3);                 // 30 x 255 / (10 000 x 255) = 0.3 %
        for (int k = 30; k < 60; k++) for (int c = 0; c < 3; c++) b.put(k * 4 + c, (byte) 0xff);
        assertThat(FrameFeed.reduce(4, b, w, h, w * 4, false).p995).isEqualTo(255);   // 0.6 % bright
    }

    @Test
    public void feedPeakIsTheBrightestChannelOfTheBrightestPart() {
        // 10 000 pixels of dark grey, 6 pure blue (Y' 19 but channel 255): 6 >= 0.05 %, so the peak is 255 by its
        // brightest channel while the max Y' stays low; 4 blue pixels are below the area: the grey's 40
        int w = 1000, h = 10;
        ByteBuffer b = frame(w, h, 0, 0x282828);
        for (int k = 0; k < 6; k++) {
            b.put(k * 4, (byte) 0);
            b.put(k * 4 + 1, (byte) 0);
            b.put(k * 4 + 2, (byte) 0xff);
        }
        FrameFeed f = FrameFeed.reduce(7, b, w, h, w * 4, false);
        assertThat(f.peak).isEqualTo(255);
        assertThat(f.max).isEqualTo(40);
        assertThat(f.pixels).isEqualTo(w * h);
        for (int k = 0; k < 2; k++) {
            b.put(k * 4, (byte) 0x28);
            b.put(k * 4 + 1, (byte) 0x28);
            b.put(k * 4 + 2, (byte) 0x28);
        }
        assertThat(FrameFeed.reduce(8, b, w, h, w * 4, false).peak).isEqualTo(40);
        assertThat(FrameFeed.reduce(9, frame(8, 8, 0, 0), 8, 8, 32, false).peak).isEqualTo(0);
    }

    @Test
    public void feedPlanes() {
        // left half red, right half blue: the thumbnail's luma and chroma follow, the size never the frame's
        int w = 320, h = 180;
        ByteBuffer b = frame(w, h, 0, 0xff0000);
        for (int y = 0; y < h; y++) for (int x = w / 2; x < w; x++) {
            int i = (y * w + x) * 4;
            b.put(i, (byte) 0);
            b.put(i + 2, (byte) 0xff);
        }
        FrameFeed f = FrameFeed.reduce(5, b, w, h, w * 4, true);
        assertThat(f.luma).hasLength(FrameFeed.W * FrameFeed.H);
        assertThat(f.cb).hasLength(FrameFeed.CW * FrameFeed.CH);
        assertThat(f.luma[0] & 0xff).isEqualTo(FrameFeed.luma(255, 0, 0));
        assertThat(f.luma[FrameFeed.W - 1] & 0xff).isEqualTo(FrameFeed.luma(0, 0, 255));
        assertThat(f.cr[0] & 0xff).isGreaterThan(200);                     // red: Cr high
        assertThat(f.cb[FrameFeed.CW - 1] & 0xff).isGreaterThan(200);      // blue: Cb high
        FrameFeed grey = FrameFeed.reduce(6, frame(w, h, 0, 0x808080), w, h, w * 4, true);
        assertThat(grey.cb[7] & 0xff).isEqualTo(128);
        assertThat(grey.cr[7] & 0xff).isEqualTo(128);
    }

    /** A share of the pixels counts from exactly that share on: 99.5 % dark ones, the brightest 0.05 %. */
    @Test
    public void feedSharesAreReachedAtTheirVeryPixel() {
        int w = 1000, h = 10;
        ByteBuffer b = frame(w, h, 0, 0);
        for (int k = 0; k < 50; k++) for (int c = 0; c < 3; c++) b.put(k * 4 + c, (byte) 0xff);
        assertThat(FrameFeed.reduce(1, b, w, h, w * 4, false).p995).isEqualTo(0);          // 9 950 of 10 000 are black
        ByteBuffer five = frame(w, h, 0, 0x282828);
        for (int k = 0; k < 5; k++) five.put(k * 4 + 2, (byte) 0xff);
        assertThat(FrameFeed.reduce(2, five, w, h, w * 4, false).peak).isEqualTo(255);
    }

    @Test
    public void feedAplIsRounded() {
        assertThat(FrameFeed.reduce(1, frame(1, 1, 0, 0x010101), 1, 1, 4, false).apl).isEqualTo(4);      // 1000 / 255 = 3.92
    }

    /** The planes keep up and down, and their colours are those of BT.709 in full range (Cb and Cr of the pure ones, to one step). */
    @Test
    public void feedPlanesOfTwoHalves() {
        int w = 320, h = 180;
        ByteBuffer b = frame(w, h, 0, 0xff0000);
        for (int y = h / 2; y < h; y++) for (int x = 0; x < w; x++) b.putInt((y * w + x) * 4, 0xff << 16);      // blue below red
        FrameFeed f = FrameFeed.reduce(1, b, w, h, w * 4, true);
        for (int x = 0; x < FrameFeed.CW; x++) {
            int top = x, bottom = (FrameFeed.CH - 1) * FrameFeed.CW + x;
            assertThat(f.cb[top] & 0xff).isEqualTo(99);
            assertThat(f.cr[top] & 0xff).isEqualTo(255);
            assertThat(f.cb[bottom] & 0xff).isEqualTo(255);
            assertThat(f.cr[bottom] & 0xff).isEqualTo(116);
        }
        assertThat(f.luma[(FrameFeed.H / 2 - 1) * FrameFeed.W] & 0xff).isEqualTo(FrameFeed.luma(255, 0, 0));
        assertThat(f.luma[FrameFeed.H / 2 * FrameFeed.W] & 0xff).isEqualTo(FrameFeed.luma(0, 0, 255));
        FrameFeed yellow = FrameFeed.reduce(2, frame(w, h, 0, 0xffff00), w, h, w * 4, true), cyan = FrameFeed.reduce(3, frame(w, h, 0, 0x00ffff), w, h, w * 4, true);
        assertThat(yellow.cb[0] & 0xff).isEqualTo(0);                      // the ends of both scales
        assertThat(cyan.cr[0] & 0xff).isEqualTo(0);
    }

    @Test
    public void feedOfWhatIsNoFrame() {
        ByteBuffer b = frame(8, 8, 0, 0);
        for (int[] f : new int[][] {{0, 8, 32}, {8, 0, 32}, {8, 8, 31}}) {
            assertThrows(IllegalArgumentException.class, () -> FrameFeed.reduce(1, b, f[0], f[1], f[2], false));
        }
    }
}
