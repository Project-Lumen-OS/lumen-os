// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import java.util.Arrays;

/** Host test of ZoomScale against the stock HB dial (ZoomStateView) and the G0130 device table. */
public final class ZoomScaleTest {
    static int n, bad;
    static void eq(String what, Object got, Object want) {
        n++;
        boolean ok = (got instanceof int[] && want instanceof int[]) ? Arrays.equals((int[]) got, (int[]) want)
                : want == null ? got == null : want.equals(got);
        if (!ok) {
            bad++;
            System.out.println("FAIL " + what + ": got " + (got instanceof int[] ? Arrays.toString((int[]) got) : got)
                    + ", want " + (want instanceof int[] ? Arrays.toString((int[]) want) : want));
        }
    }

    public static void main(String[] a) {
        // G0130 table: 97 optical 0..12, 63(12,10) = 1 (device tests 2.8, zoombug 2026-10-31): 14 positions
        ZoomScale s = new ZoomScale(12, 1);
        eq("positions", s.positions(), 14);
        eq("last", s.last(), 13);
        // every position: the stock reads (98, 190) -> progress -> Size N of 14
        eq("p(190 -1)", s.progress(0, -1), 0);
        eq("size biggest", s.sizeNumber(0), 14);
        for (int c = 0; c <= 12; c++) {
            eq("p(98 " + c + ")", s.progress(c, 0), c + 1);
            eq("size 98 " + c, s.sizeNumber(c + 1), 13 - c);
        }
        eq("size smallest is 1", s.sizeNumber(s.last()), 1);
        // reads outside the table
        eq("98 13", s.progress(13, 0), -1);
        eq("98 -1", s.progress(-1, 0), -1);
        eq("190 -2", s.progress(0, -2), -1);
        eq("190 +1", s.progress(0, 1), -1);
        eq("190 with 98", s.progress(3, -1), -1);
        // every press, as stock setZoom$lambda$2 (smaller) / $4 (bigger)
        eq("smaller at 0", s.move(0, 1), new int[] {189, 0});
        eq("bigger at 1", s.move(1, -1), new int[] {189, -1});
        eq("bigger at 0 = end", s.move(0, -1), null);
        eq("smaller at last = end", s.move(13, 1), null);
        for (int p = 1; p < 13; p++) eq("smaller at " + p, s.move(p, 1), new int[] {95, p});       // 98 p-1 -> p
        for (int p = 2; p <= 13; p++) eq("bigger at " + p, s.move(p, -1), new int[] {95, p - 2});  // 98 p-1 -> p-2
        // walking the whole range smaller reaches Size 1, bigger reaches Size 14
        int p = 0;
        for (int i = 0; i < 20; i++) { int[] m = s.move(p, 1); if (m == null) break; p++; }
        eq("walk smaller ends at", s.sizeNumber(p), 1);
        for (int i = 0; i < 20; i++) { int[] m = s.move(p, -1); if (m == null) break; p--; }
        eq("walk bigger ends at", s.sizeNumber(p), 14);

        // a unit that reports one position more than it reaches (tester: "of 15", 1 never reachable)
        ZoomScale t = new ZoomScale(13, 1);
        eq("t positions", t.positions(), 15);
        eq("t refuse 95(13) at p 13", t.refusedAtEnd(13, 1), true);
        eq("t positions after", t.positions(), 14);
        eq("t now smallest", t.sizeNumber(13), 1);
        ZoomScale u = new ZoomScale(12, 2);
        eq("u positions", u.positions(), 15);
        eq("u refuse 189(-2) at p 1", u.refusedAtEnd(1, -1), true);
        eq("u limit after", u.limit(), 1);
        eq("u p of 190 -1", u.progress(0, -1), 0);
        eq("u biggest", u.sizeNumber(0), 14);
        // a refusal inside the range changes nothing
        ZoomScale v = new ZoomScale(12, 1);
        eq("v middle refusal", v.refusedAtEnd(5, 1), false);
        eq("v middle refusal bigger", v.refusedAtEnd(5, -1), false);
        eq("v positions kept", v.positions(), 14);
        // bounds
        eq("limit out of range = 0", new ZoomScale(12, 9).limit(), 0);
        eq("limit -1 = 0", new ZoomScale(12, -1).limit(), 0);
        boolean threw = false;
        try { new ZoomScale(0, 1); } catch (IllegalArgumentException e) { threw = true; }
        eq("max 0 refused", threw, true);

        // the Z9X stock dial with its digital tail: 117 optical 0..12, digital 0..36 (logs/z9x_zoom_103 02:13:46),
        // 153(12,10) = 1: 1 + 13 + 36 = 50 positions; the optical part is the 14-position scale above, unchanged
        ZoomScale z = new ZoomScale(12, 1, 36);
        eq("z positions", z.positions(), 50);
        eq("z optical last", z.opticalLast(), 13);
        eq("z last", z.last(), 49);
        eq("z digital", z.digital(), 36);
        eq("z biggest still the limit position", z.progress(0, -1, 0), 0);
        for (int c = 0; c <= 12; c++) eq("z p(98 " + c + ")", z.progress(c, 0, 0), c + 1);
        for (int d = 1; d <= 36; d++) eq("z p(digital " + d + ")", z.progress(12, 0, d), 13 + d);
        eq("z digital away from the optical end", z.progress(11, 0, 1), -1);
        eq("z digital with the limit read", z.progress(12, -1, 1), -1);
        eq("z digital beyond 117", z.progress(12, 0, 37), -1);
        eq("z digital negative", z.progress(12, 0, -1), -1);
        eq("z optical end lossless", z.isDigital(13), false);
        eq("z first digital", z.isDigital(14), true);
        eq("z last digital", z.isDigital(49), true);
        eq("z past the end", z.isDigital(50), false);
        eq("z limit not digital", z.isDigital(0), false);
        eq("z size of the optical end", z.sizeNumber(13), 37);
        eq("z smallest is 1", z.sizeNumber(49), 1);
        eq("z biggest is 50", z.sizeNumber(0), 50);
        // presses as stock: smaller at the optical end = 118(1), bigger at the first digital step = 118(0)
        eq("z smaller at the optical end", z.move(13, 1), new int[] {118, 1});
        eq("z bigger at digital 1", z.move(14, -1), new int[] {118, 0});
        eq("z bigger at the optical end", z.move(13, -1), new int[] {95, 11});
        eq("z smaller before the optical end", z.move(12, 1), new int[] {95, 12});
        for (int k = 14; k < 49; k++) eq("z smaller at " + k, z.move(k, 1), new int[] {118, k - 12});
        for (int k = 15; k <= 49; k++) eq("z bigger at " + k, z.move(k, -1), new int[] {118, k - 14});
        eq("z smaller at the end", z.move(49, 1), null);
        eq("z limit zone kept", z.move(0, 1), new int[] {189, 0});
        int q = 0;
        for (int i = 0; i < 80; i++) { if (z.move(q, 1) == null) break; q++; }
        eq("z walk smaller ends at", z.sizeNumber(q), 1);
        for (int i = 0; i < 80; i++) { if (z.move(q, -1) == null) break; q--; }
        eq("z walk bigger ends at", z.sizeNumber(q), 50);
        // a refused last digital step drops a digital position, never an optical one
        eq("z refuse 118(36)", z.refusedAtEnd(48, 1), true);
        eq("z digital after", z.digital(), 35);
        eq("z optical kept", z.max(), 12);
        eq("z refusal in the tail", z.refusedAtEnd(30, 1), false);
        // a bad 117 digital count means no tail
        eq("digital 201 = none", new ZoomScale(12, 1, 201).digital(), 0);
        eq("digital -3 = none", new ZoomScale(12, 1, -3).digital(), 0);
        eq("no tail = the old scale", new ZoomScale(12, 1, 0).positions(), 14);
        eq("no tail: no digital move", new ZoomScale(12, 1, 0).move(13, 1), null);

        System.out.println("ZoomScaleTest: " + (n - bad) + "/" + n + " passed");
        if (bad != 0) System.exit(1);
    }
}
