// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.scopes;

import static com.google.common.truth.Truth.assertThat;

import org.junit.jupiter.api.Test;

/** The transfers, the encodings and the scale a card names: known points of the standards, both ranges, inverses. */
public final class TransferTest {
    @Test
    public void pqKnownPoints() {
        Transfer pq = Transfer.pq();
        assertThat(pq.nits(0)).isWithin(1e-9).of(0);
        assertThat(pq.nits(1)).isWithin(1e-6).of(10000);
        assertThat(pq.nits(0.5)).isWithin(0.01).of(92.25);
        assertThat(pq.signal(100)).isWithin(1e-4).of(0.50808);
        assertThat(pq.signal(1000)).isWithin(1e-4).of(0.75183);
        assertThat(pq.signal(203)).isWithin(1e-4).of(0.58069);
        assertThat(pq.signal(10000)).isWithin(1e-9).of(1);
        assertThat(pq.signal(0)).isWithin(1e-6).of(0.0000007);
        for (double n : new double[] {0.1, 1, 48, 203, 1000, 4000}) assertThat(pq.nits(pq.signal(n))).isWithin(n * 1e-6).of(n);
        assertThat(pq.nits(-1)).isEqualTo(pq.nits(0));
        assertThat(pq.nits(2)).isEqualTo(pq.nits(1));
        assertThat(pq.signal(20000)).isEqualTo(pq.signal(10000));
        assertThat(pq.signal(-5)).isEqualTo(pq.signal(0));
        assertThat(pq.peak()).isWithin(1e-6).of(10000);
    }

    @Test
    public void negativeZeroIsZero() {
        assertThat(Double.doubleToRawLongBits(Transfer.clamp(-0.0))).isEqualTo(0L);
        assertThat(Double.doubleToRawLongBits(Transfer.clamp(0.0))).isEqualTo(0L);
        assertThat(Double.doubleToRawLongBits(Transfer.gamma(1, 100).nits(-0.0))).isEqualTo(0L);
        assertThat(Double.doubleToRawLongBits(Transfer.gamma(2.4, 100).nits(-0.0))).isEqualTo(0L);
        assertThat(Double.doubleToRawLongBits(Transfer.pq().nits(-0.0))).isEqualTo(0L);
        assertThat(Transfer.clamp(-1e-9)).isEqualTo(0.0);
        assertThat(Transfer.clamp(Double.MIN_VALUE)).isEqualTo(Double.MIN_VALUE);
        assertThat(Transfer.clamp(0.5)).isEqualTo(0.5);
        assertThat(Transfer.clamp(1)).isEqualTo(1.0);
        assertThat(Transfer.clamp(1.5)).isEqualTo(1.0);
    }

    @Test
    public void hlgReferenceWhiteAndPeak() {
        Transfer h = Transfer.hlg(1000);
        assertThat(h.nits(0.75)).isWithin(0.5).of(203.3);         // BT.2408: 75 % HLG = 203 nits on a 1000-nit display
        assertThat(h.nits(1)).isWithin(0.1).of(1000);
        assertThat(h.nits(0.5)).isWithin(1e-6).of(1000 * Math.pow(0.25 / 3, 1.2));   // below the knee: E'^2 / 3
        assertThat(h.nits(0)).isWithin(1e-9).of(0);
        for (double n : new double[] {1, 10, 50, 203, 900}) assertThat(h.nits(h.signal(n))).isWithin(n * 1e-6).of(n);
        assertThat(h.signal(1000)).isWithin(1e-4).of(1);
        assertThat(h.signal(5000)).isEqualTo(h.signal(1000));
        assertThat(h.signal(-1)).isWithin(1e-9).of(0);
        Transfer low = Transfer.hlg(400);                       // system gamma 1.2 + 0.42 log10(0.4)
        assertThat(low.nits(1)).isWithin(0.1).of(400);
        assertThat(low.nits(0.5)).isWithin(0.05).of(400 * Math.pow(0.25 / 3, 1.2 + 0.42 * Math.log10(0.4)));
        assertThat(Transfer.hlg(0).peak()).isWithin(0.01).of(1);
    }

    @Test
    public void gammaToAPeak() {
        Transfer g = Transfer.gamma(2.4, 100);
        assertThat(g.nits(0.5)).isWithin(1e-3).of(18.946);
        assertThat(g.signal(18.946)).isWithin(1e-4).of(0.5);
        assertThat(g.nits(1)).isWithin(1e-9).of(100);
        assertThat(g.nits(-1)).isWithin(1e-9).of(0);
        assertThat(g.nits(3)).isWithin(1e-9).of(100);
        assertThat(g.signal(1000)).isWithin(1e-9).of(1);
        assertThat(g.signal(-3)).isWithin(1e-9).of(0);
        assertThat(Transfer.gamma(2.2, 0).peak()).isWithin(1e-9).of(1);
        assertThat(Transfer.gamma(2.2, 150).nits(0.5)).isWithin(1e-3).of(150 * Math.pow(0.5, 2.2));
    }

    @Test
    public void codesInBothRanges() {
        assertThat(Transfer.level(16, true)).isWithin(1e-9).of(0);
        assertThat(Transfer.level(235, true)).isWithin(1e-9).of(1);
        assertThat(Transfer.level(126, true)).isWithin(1e-9).of(110 / 219.0);
        assertThat(Transfer.level(0, true)).isWithin(1e-9).of(0);
        assertThat(Transfer.level(255, true)).isWithin(1e-9).of(1);
        assertThat(Transfer.level(51, false)).isWithin(1e-9).of(0.2);
        assertThat(Transfer.level(255, false)).isWithin(1e-9).of(1);
        assertThat(Transfer.code(0.5, true)).isEqualTo(126);
        assertThat(Transfer.code(0.5, false)).isEqualTo(128);
        assertThat(Transfer.code(0, true)).isEqualTo(16);
        assertThat(Transfer.code(1, true)).isEqualTo(235);
        assertThat(Transfer.code(-1, false)).isEqualTo(0);
        assertThat(Transfer.code(2, false)).isEqualTo(255);
        double[] full = Transfer.pq().lut(false), lim = Transfer.gamma(2.4, 100).lut(true);
        assertThat(full).hasLength(256);
        assertThat(full[255]).isWithin(1e-6).of(10000);
        assertThat(full[130]).isWithin(0.01).of(Transfer.pq().nits(130 / 255.0));
        for (int c = 1; c < 256; c++) assertThat(full[c]).isAtLeast(full[c - 1]);
        assertThat(lim[16]).isWithin(1e-9).of(0);
        assertThat(lim[10]).isWithin(1e-9).of(0);
        assertThat(lim[235]).isWithin(1e-9).of(100);
        assertThat(lim[250]).isWithin(1e-9).of(100);
    }

    @Test
    public void encodings() {
        double[] red = Matrix.BT709.encode(1, 0, 0);
        assertThat(red[0]).isWithin(1e-9).of(0.2126);
        assertThat(red[1]).isWithin(1e-4).of(-0.11457);
        assertThat(red[2]).isWithin(1e-9).of(0.5);
        double[] blue = Matrix.BT709.encode(0, 0, 1);
        assertThat(blue[1]).isWithin(1e-9).of(0.5);
        double[] white = Matrix.BT709.encode(1, 1, 1);
        assertThat(white[0]).isWithin(1e-9).of(1);
        assertThat(white[1]).isWithin(1e-9).of(0);
        assertThat(white[2]).isWithin(1e-9).of(0);
        double[] red2020 = Matrix.BT2020.encode(1, 0, 0);
        assertThat(red2020[0]).isWithin(1e-9).of(0.2627);
        assertThat(red2020[1]).isWithin(1e-4).of(-0.13963);
        assertThat(Matrix.BT2020.kg).isWithin(1e-9).of(0.678);
        assertThat(Matrix.BT709.kg).isWithin(1e-9).of(0.7152);
        double[][] rgbs = {{0.1, 0.7, 0.3}, {0.9, 0.2, 0.55}, {0, 0, 0}, {0.75, 0.75, 0}};
        for (Matrix m : new Matrix[] {Matrix.BT709, Matrix.BT2020}) {
            for (double[] c : rgbs) {
                double[] e = m.encode(c[0], c[1], c[2]);
                double[] back = m.decode(e[0], e[1], e[2]);
                for (int k = 0; k < 3; k++) assertThat(back[k]).isWithin(1e-9).of(c[k]);
            }
        }
        assertThat(Matrix.of("bt709")).isSameInstanceAs(Matrix.BT709);
        assertThat(Matrix.of("bt2020")).isSameInstanceAs(Matrix.BT2020);
        assertThat(Matrix.of("bt2020cl")).isSameInstanceAs(Matrix.BT2020);
        assertThat(Matrix.of("p3")).isNull();
        assertThat(Matrix.of(null)).isNull();
        assertThat(Matrix.BT2020.name).isEqualTo("bt2020");
    }

    @Test
    public void scaleByTransferAndRow() {
        Words w = En.WORDS;
        Scale pq = Scale.pick("pq", false, 150);
        assertThat(pq.kind).isEqualTo(Scale.PQ);
        assertThat(pq.nits(255)).isWithin(1e-6).of(10000);
        assertThat(pq.words(w)).isEqualTo("Scale: PQ signal, an estimate");
        Scale hlg = Scale.pick("hlg", false, 400);
        assertThat(hlg.kind).isEqualTo(Scale.HLG);
        assertThat(hlg.nits(255)).isWithin(0.1).of(400);
        assertThat(hlg.words(w)).isEqualTo("Scale: HLG signal, peak 400 nits");
        Scale sdr = Scale.pick("sdr", false, 120);
        assertThat(sdr.kind).isEqualTo(Scale.SDR);
        assertThat(sdr.nits(255)).isWithin(1e-9).of(120);
        assertThat(sdr.nits(128)).isWithin(1e-6).of(120 * Math.pow(128 / 255.0, 2.4));
        assertThat(sdr.words(w)).isEqualTo("Scale: gamma 2.4, peak 120 nits");
        Scale screen = Scale.pick("pq", true, 150);
        assertThat(screen.kind).isEqualTo(Scale.SCREEN);
        assertThat(screen.nits(128)).isWithin(1e-6).of(150 * Math.pow(128 / 255.0, 2.2));
        assertThat(screen.words(w)).isEqualTo("Scale: light on screen, peak 150 nits");
        assertThat(Scale.pick("", false, 100).kind).isEqualTo(Scale.SDR);
        assertThat(Scale.pick(null, false, 100).kind).isEqualTo(Scale.SDR);
        assertThat(Scale.pick("sdr", false, 19).peak).isEqualTo(100);
        assertThat(Scale.pick("sdr", false, 401).peak).isEqualTo(100);
        assertThat(Scale.pick("sdr", false, 20).peak).isEqualTo(20);
        assertThat(Scale.pick("sdr", false, 400).peak).isEqualTo(400);
        assertThat(sdr.nits(-4)).isEqualTo(sdr.nits(0));
        assertThat(sdr.nits(300)).isEqualTo(sdr.nits(255));
        assertThat(sdr.code(120)).isEqualTo(255);
        assertThat(sdr.code(0)).isEqualTo(0);
        assertThat(sdr.nits(16)).isWithin(1e-9).of(120 * Math.pow(16 / 255.0, 2.4));   // full range: 16 is no black
    }

    @Test
    public void numbersAndNames() {
        assertThat(Fmt.nits(-1)).isEqualTo("?");
        assertThat(Fmt.nits(Double.NaN)).isEqualTo("?");
        assertThat(Fmt.nits(0)).isEqualTo("<0.1");
        assertThat(Fmt.nits(0.09)).isEqualTo("<0.1");
        assertThat(Fmt.nits(0.1)).isEqualTo("0.1");
        assertThat(Fmt.nits(4.25)).isEqualTo("4.3");
        assertThat(Fmt.nits(10)).isEqualTo("10");
        assertThat(Fmt.nits(812.4)).isEqualTo("812");
        assertThat(Fmt.nits(10000)).isEqualTo("10000");
        assertThat(Fmt.rate(2397)).isEqualTo("23.976");
        assertThat(Fmt.rate(2398)).isEqualTo("23.976");
        assertThat(Fmt.rate(2396)).isEqualTo("23.976");
        assertThat(Fmt.rate(2395)).isEqualTo("23.95");
        assertThat(Fmt.rate(2997)).isEqualTo("29.97");
        assertThat(Fmt.rate(4795)).isEqualTo("47.952");
        assertThat(Fmt.rate(5994)).isEqualTo("59.94");
        assertThat(Fmt.rate(11988)).isEqualTo("119.88");
        assertThat(Fmt.rate(2400)).isEqualTo("24");
        assertThat(Fmt.rate(1250)).isEqualTo("12.5");
        assertThat(Fmt.rate(14385)).isEqualTo("143.85");
        assertThat(Fmt.mode(3840, 2160, 2397)).isEqualTo("3840\u00d72160 @ 23.976 Hz");
        assertThat(Fmt.mode(1920, 1080, 0)).isEqualTo("1920\u00d71080");
        assertThat(Fmt.mode(0, 1080, 6000)).isNull();
        assertThat(Fmt.mode(1920, 0, 6000)).isNull();
        String[] hdr = {"SDR", "HDR10", "Dolby Vision", null, "HLG", "HDR10+", "HDR Vivid", null};
        for (int t = 0; t < hdr.length; t++) assertThat(Fmt.hdr(t)).isEqualTo(hdr[t]);
        assertThat(Fmt.hdr(-1)).isNull();
        assertThat(Fmt.hdr(null)).isNull();
        assertThat(Fmt.format("rgb")).isEqualTo("RGB");
        assertThat(Fmt.format("yuv444")).isEqualTo("YUV 4:4:4");
        assertThat(Fmt.format("yuv422")).isEqualTo("YUV 4:2:2");
        assertThat(Fmt.format("yuv420")).isEqualTo("YUV 4:2:0");
        assertThat(Fmt.format("ycc")).isNull();
        assertThat(Fmt.format(null)).isNull();
        assertThat(Fmt.colorimetry("bt709")).isEqualTo("BT.709");
        assertThat(Fmt.colorimetry("bt2020")).isEqualTo("BT.2020");
        assertThat(Fmt.colorimetry("bt2020cl")).isEqualTo("BT.2020");
        assertThat(Fmt.colorimetry("bt601")).isEqualTo("BT.601");
        assertThat(Fmt.colorimetry("p3")).isEqualTo("DCI-P3");
        assertThat(Fmt.colorimetry("oprgb")).isNull();
        assertThat(Fmt.colorimetry(null)).isNull();
        assertThat(Fmt.cut("abc", 3)).isEqualTo("abc");
        assertThat(Fmt.cut("abcd", 3)).isEqualTo("ab\u2026");
        assertThat(Fmt.cut(null, 3)).isNull();
        assertThat(Fmt.cut("abcd", 0)).isEqualTo("\u2026");
    }
}
