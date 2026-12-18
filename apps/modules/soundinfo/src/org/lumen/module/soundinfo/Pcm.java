// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.module.soundinfo;

/**
 * Linear PCM (Matroska A_PCM/INT/LIT, A_PCM/INT/BIG, A_PCM/FLOAT/IEEE): the samples are the sound, so each channel's
 * level is measured, with no decoder: RMS over {@link #MOMENT_S} at a time, one moment each.
 */
final class Pcm {
    /** One measured moment per this many seconds (about as often as Atmos mixes bring new positions). */
    static final double MOMENT_S = 1.0 / 12;

    /** How the samples are laid out. */
    static final class Layout {
        final int channels, bits, rate;
        final boolean bigEndian, floating;

        Layout(int channels, int bits, int rate, boolean bigEndian, boolean floating) {
            this.channels = channels;
            this.bits = bits;
            this.rate = rate;
            this.bigEndian = bigEndian;
            this.floating = floating;
        }

        boolean valid() {
            boolean intOk = !floating && (bits == 16 || bits == 24 || bits == 32);
            boolean floatOk = floating && (bits == 32 || bits == 64);
            return channels >= 1 && channels <= 16 && rate >= 8000 && rate <= 384_000 && (intOk || floatOk);
        }

        int frameBytes() { return channels * bits / 8; }
    }

    /** Sums squares per channel and closes a moment every MOMENT_S of samples. */
    static final class Meter {
        final Layout layout;
        private final double[] sums;
        private long count;
        private double start = Double.NaN;
        private final java.util.List<double[]> out = new java.util.ArrayList<>();

        Meter(Layout layout) {
            this.layout = layout;
            this.sums = new double[layout.channels];
        }

        /** Interleaved samples of {@code b[from .. from + n)} that start at time {@code t}. */
        void push(double t, byte[] b, int from, int n) {
            int fb = layout.frameBytes();
            int frames = n / fb;
            int per = (int) Math.max(1, Math.round(layout.rate * MOMENT_S));
            if (Double.isNaN(start) || count == 0) start = t;
            for (int f = 0; f < frames; f++) {
                int at = from + f * fb;
                for (int c = 0; c < layout.channels; c++) {
                    double v = sample(b, at + c * layout.bits / 8);
                    sums[c] += v * v;
                }
                if (++count >= per) flush(start);
            }
        }

        private void flush(double t) {
            double[] m = new double[layout.channels + 1];
            m[0] = t;
            for (int c = 0; c < layout.channels; c++) {
                m[c + 1] = Levels.rmsDb(sums[c], count);
                sums[c] = 0;
            }
            out.add(m);
            start = t + count / (double) layout.rate;
            count = 0;
        }

        /** Each closed moment: {time, dB of channel 0, dB of channel 1, ...}. */
        java.util.List<double[]> moments() { return out; }

        /** Restarts the clock at a block's own time (a gap or a seek between blocks). */
        void at(double t) {
            if (count == 0) start = t;
        }

        /** One sample as -1 .. 1. */
        double sample(byte[] b, int at) {
            if (layout.floating) {
                if (layout.bits == 32) {
                    int v = layout.bigEndian ? be(b, at, 4) : le(b, at, 4);
                    float x = Float.intBitsToFloat(v);
                    return Float.isFinite(x) ? Math.max(-1, Math.min(1, x)) : 0;
                }
                long hi = layout.bigEndian ? be(b, at, 4) : le(b, at + 4, 4);
                long lo = layout.bigEndian ? be(b, at + 4, 4) : le(b, at, 4);
                double x = Double.longBitsToDouble(hi << 32 | lo & 0xFFFFFFFFL);
                return Double.isFinite(x) ? Math.max(-1, Math.min(1, x)) : 0;
            }
            int bytes = layout.bits / 8;
            int v = layout.bigEndian ? be(b, at, bytes) : le(b, at, bytes);
            int shift = 32 - layout.bits;
            v = v << shift >> shift;                              // sign extend
            return v / (double) (1L << (layout.bits - 1));
        }

        private static int le(byte[] b, int at, int n) {
            int v = 0;
            for (int i = n - 1; i >= 0; i--) v = v << 8 | b[at + i] & 0xff;
            return v;
        }

        private static int be(byte[] b, int at, int n) {
            int v = 0;
            for (int i = 0; i < n; i++) v = v << 8 | b[at + i] & 0xff;
            return v;
        }
    }

    /** Channel names of a PCM track by its channel count (the WAVE default order; Matroska says no more). */
    static String[] names(int channels) {
        switch (channels) {
            case 1: return new String[] {"C"};
            case 2: return new String[] {"L", "R"};
            case 3: return new String[] {"L", "R", "C"};
            case 4: return new String[] {"L", "R", "Ls", "Rs"};
            case 6: return new String[] {"L", "R", "C", "LFE", "Ls", "Rs"};
            case 8: return new String[] {"L", "R", "C", "LFE", "Lrs", "Rrs", "Ls", "Rs"};
            default:
                String[] n = new String[Math.max(0, channels)];
                for (int i = 0; i < n.length; i++) n[i] = String.valueOf(i + 1);
                return n;
        }
    }

    private Pcm() {}
}
