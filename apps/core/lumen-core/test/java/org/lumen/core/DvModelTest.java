// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import static com.google.common.truth.Truth.assertThat;

import org.junit.jupiter.api.Test;

/**
 * The DM model behind dv_black's corrected floor: what a
 * Dolby Vision L2 power trim does to the black of the target (ST 2094-10: y = (x * slope + offset)^P, P = trim_power /
 * 4096 + 0.5, slope 1, offset 0). The black the tone curve gives is the target's Tmin; the trim lifts it when it acts
 * where Tmin is not 0:
 * <ul>
 *   <li>A: in the absolute PQ domain, black = PQ^-1(PQ(Tmin)^P);</li>
 *   <li>B: in linear light over Tmax, black = (Tmin / Tmax)^P x Tmax.</li>
 * </ul>
 * The display code of that black is its BT.1886 code over [Tmin, Tmax] with the target's POWER 2.2 (black at Tmin = code
 * 0). The trims are the ones of the AVS report's test files (trim_power 1855, 1784, and 1341, a laser projector with Tmax
 * 380.7 nit of its dolby_factory_02.cfg, and 169.2 nit = the same at a 150 inch DV screen). The stock floor 0.1 nit
 * reproduces the grey black of the report (4..7 codes at 1855 / 1784, 18..22 at 1341: above the projector's dynamic
 * black threshold of 0x13 codes, so it stops dimming); the corrected floor brings the lift to about nothing.
 */
class DvModelTest {
    static final double TMAX = 380.7, TMAX_150 = 169.2, G = 2.2;
    /** dynamicBlack.ini ultra_black_threshold 0x13 (the FPGA's black frame test), read as 10-bit codes. */
    static final int DBLE_BLACK = 0x13;
    static final int[] TRIMS = {1855, 1784, 1341};

    static double power(int trim) {
        return trim / 4096.0 + 0.5;
    }

    /** The luminance in nit of a PQ signal (0..1), the way back of DvTarget.pq. */
    static double nit(double pq) {
        double e = Math.pow(Math.max(pq, 0), 4096.0 / 2523 / 128);
        return 10000.0 * Math.pow(Math.max(e - 3424.0 / 4096, 0) / (2413.0 / 4096 * 32 - 2392.0 / 4096 * 32 * e), 16384.0 / 2610);
    }

    /** Model A: the trim in the absolute PQ domain. */
    static double blackA(double tmin, int trim) {
        return nit(Math.pow(DvTarget.pq(tmin), power(trim)));
    }

    /** Model B: the trim in linear light over Tmax. */
    static double blackB(double tmin, double tmax, int trim) {
        return Math.pow(tmin / tmax, power(trim)) * tmax;
    }

    /** The 10-bit display code of {@code nit} on the target [tmin, tmax] with POWER 2.2 (BT.1886 form). */
    static int code(double nit, double tmin, double tmax) {
        double a = Math.pow(tmax, 1 / G), b = Math.pow(tmin, 1 / G);
        return (int) Math.round(Math.max(0, (Math.pow(nit, 1 / G) - b) / (a - b)) * 1023);
    }

    int[] liftA(double tmin, double tmax) {
        int[] c = new int[TRIMS.length];
        for (int k = 0; k < c.length; k++) c[k] = code(blackA(tmin, TRIMS[k]), tmin, tmax);
        return c;
    }

    int[] liftB(double tmin, double tmax) {
        int[] c = new int[TRIMS.length];
        for (int k = 0; k < c.length; k++) c[k] = code(blackB(tmin, tmax, TRIMS[k]), tmin, tmax);
        return c;
    }

    @Test void aNeutralTrimLiftsNothing() {
        for (double tmin : new double[] {0.1, DvTarget.CORRECTED}) {
            assertThat(code(blackA(tmin, 2048), tmin, TMAX)).isEqualTo(0);
            assertThat(code(blackB(tmin, TMAX, 2048), tmin, TMAX)).isEqualTo(0);
        }
    }

    @Test void theStockFloorReproducesTheReport() {
        assertThat(liftA(0.1, TMAX)).isEqualTo(new int[] {4, 5, 18});
        assertThat(liftB(0.1, TMAX)).isEqualTo(new int[] {5, 7, 22});
        assertThat(liftA(0.1, TMAX_150)).isEqualTo(new int[] {6, 8, 26});
        assertThat(liftB(0.1, TMAX_150)).isEqualTo(new int[] {6, 9, 29});
        // the strongest trim greys the black past the dynamic black's threshold (it stops dimming)
        assertThat(liftA(0.1, TMAX)[2]).isAtLeast(DBLE_BLACK - 1);
        assertThat(liftB(0.1, TMAX)[2]).isAtLeast(DBLE_BLACK);
        assertThat(blackA(0.1, 1341)).isWithin(0.001).of(0.330);     // 0.33 nit instead of 0.1
    }

    @Test void theCorrectedFloorLiftsAboutNothing() {
        double t = DvTarget.CORRECTED;
        assertThat(liftA(t, TMAX)).isEqualTo(new int[] {1, 2, 6});
        assertThat(liftB(t, TMAX)).isEqualTo(new int[] {2, 2, 9});
        for (double tmax : new double[] {TMAX, TMAX_150}) {
            int[] a = liftA(t, tmax), b = liftB(t, tmax);
            for (int k = 0; k < TRIMS.length; k++) {
                // below the dynamic black's threshold at every trim, at the largest DV screen too
                assertThat(Math.max(a[k], b[k])).isLessThan(DBLE_BLACK);
                // the black the trim adds above the target's own black: under a tenth of the stock floor's, in both
                // models, and at most 0.03 nit (stock: up to 0.31 nit)
                double ca = blackA(t, TRIMS[k]) - t, cb = blackB(t, tmax, TRIMS[k]) - t;
                assertThat(ca).isLessThan((blackA(0.1, TRIMS[k]) - 0.1) / 10);
                assertThat(cb).isLessThan((blackB(0.1, tmax, TRIMS[k]) - 0.1) / 10);
                assertThat(Math.max(ca, cb)).isLessThan(0.03);
            }
            // the two milder trims: at most 3 codes, under 0.006 nit above the target's black
            for (int k = 0; k < 2; k++) {
                assertThat(Math.max(a[k], b[k])).isAtMost(3);
                assertThat(blackB(t, tmax, TRIMS[k]) - t).isLessThan(0.006);
            }
        }
        assertThat(blackB(0.1, TMAX, 1341) - 0.1).isGreaterThan(0.3);
        // what 0.001 nit (the vendor's own floor on a DLP model with global dimming) would give: about the same
        assertThat(liftA(0.001, TMAX)).isEqualTo(new int[] {1, 1, 3});
    }

    @Test void nearBlackPatchesTheStockFloorLoses() {
        // the patches of the report's near black test: PQ codes of 0.005..0.1 nit; all below the stock floor are
        // under Tmin (the DM puts them into black), the corrected floor keeps every one of them above its own
        double[] patch = {0.005, 0.01, 0.02, 0.05, 0.1};
        int lostStock = 0, lostCorrected = 0;
        for (double p : patch) {
            if (p < 0.1) lostStock++;
            if (p < DvTarget.CORRECTED) lostCorrected++;
        }
        assertThat(lostStock).isEqualTo(4);
        assertThat(lostCorrected).isEqualTo(0);
        assertThat(Math.round(DvTarget.pq(0.005) * 1023)).isEqualTo(15);
        assertThat(Math.round(DvTarget.pq(0.1) * 1023)).isEqualTo(64);
    }
}
