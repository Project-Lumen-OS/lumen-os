// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// No package line: test/ui/build_corner.sh writes the package of the corner page it builds with (that of CornerActivity).

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import java.util.ArrayList;
import java.util.List;

/**
 * Test walk only (test/ui/build_corner.sh puts it under the vendor transport's four keystone calls, never in an
 * image): the vendor's four-point keystone of the MT9681 FPGA units (DisplayManager 16 get / 64 check / 15 set,
 * KstPoint in 3840x2160 output pixels, whole numbers) in memory. The corners sit in the 4-point grid as stock returns them (Keystone.CORNER: TL 0,
 * TR 1, BR 10, BL 9); a corner past the frame or more than a quarter of the picture inwards (kstAdjust.ini
 * KstAdjustLimit 1/4 of the FPGA units) is refused by the check. {@link State} answers the corners and every set call
 * (test/ui/corner_ui_test.py); an extra "reset" puts the full frame back and forgets the calls.
 */
public final class CornerWalkVendor {
    static final CornerWalkVendor ONE = new CornerWalkVendor();
    private static final int W = 3840, H = 2160;

    private final int[] x = new int[4], y = new int[4];
    private final List<String> sets = new ArrayList<>();

    private CornerWalkVendor() {
        frame();
    }

    private void frame() {
        x[0] = 0;     y[0] = 0;          // TL
        x[1] = W - 1; y[1] = 0;          // TR
        x[2] = W - 1; y[2] = H - 1;      // BR
        x[3] = 0;     y[3] = H - 1;      // BL
    }

    synchronized Keystone.Grid get() {
        Keystone.Grid g = new Keystone.Grid(Keystone.MODE_FOUR_POINT);
        for (int c = 0; c < 4; c++) {
            g.x[Keystone.CORNER[c]] = x[c];
            g.y[Keystone.CORNER[c]] = y[c];
        }
        return g;
    }

    synchronized boolean check(Keystone.Grid g) {
        for (int c = 0; c < 4; c++) {
            int px = g.x[Keystone.CORNER[c]], py = g.y[Keystone.CORNER[c]];
            boolean left = c == 0 || c == 3, top = c == 0 || c == 1;
            int ox = left ? px : W - 1 - px, oy = top ? py : H - 1 - py;   // inwards from its own frame corner
            if (ox < 0 || oy < 0 || ox > W / 4 || oy > H / 4) return false;
        }
        return true;
    }

    synchronized boolean apply(Keystone.Grid g) {
        if (!check(g)) {
            sets.add("refused");
            return false;
        }
        StringBuilder b = new StringBuilder();
        for (int c = 0; c < 4; c++) {
            x[c] = g.x[Keystone.CORNER[c]];
            y[c] = g.y[Keystone.CORNER[c]];
            b.append(c == 0 ? "" : ";").append(x[c]).append(',').append(y[c]);
        }
        sets.add(b.toString());
        return true;
    }

    synchronized void reset() {
        frame();
        sets.add("reset");
    }

    synchronized String state() {
        StringBuilder b = new StringBuilder("corners=");
        for (int c = 0; c < 4; c++) b.append(c == 0 ? "" : ";").append(x[c]).append(',').append(y[c]);
        return b.append(" sets=").append(sets.size()).toString();
    }

    /** {@code am broadcast -n PACKAGE/.CornerWalkVendor\$State [--ez reset true]}: the corners. */
    public static final class State extends BroadcastReceiver {
        @Override public void onReceive(Context c, Intent i) {
            if (i.getBooleanExtra("reset", false)) {
                synchronized (ONE) {
                    ONE.frame();
                    ONE.sets.clear();
                }
            }
            setResultData(ONE.state());
        }
    }
}
