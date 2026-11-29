// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.hdmi;

import java.util.ArrayList;
import java.util.List;

/**
 * AreaReset against the stock player start (xhplayer checkAndResetDisplayArea): the integer screen / timing factor, the
 * 4K output that resets at every start, a full 1080p area that sends nothing, an unread area, the aspect ratio read at
 * the moment of the reset and a failing read that sends nothing.
 */
public final class AreaResetTest {
    private static int fails, checks;

    private static void eq(String what, Object want, Object got) {
        checks++;
        if (!String.valueOf(want).equals(String.valueOf(got))) {
            fails++;
            System.out.println("FAIL " + what + ": want " + want + ", got " + got);
        }
    }

    static final class Fake implements AreaReset.Host {
        int[] area, timing;
        int[] screen = {1920, 1080};
        int aspect = 1;
        boolean failArea;
        final List<String> calls = new ArrayList<>();

        @Override public int[] area() {
            if (failArea) throw new IllegalStateException("151 not delivered");
            calls.add("151");
            return area;
        }
        @Override public int[] timing() { calls.add("57"); return timing; }
        @Override public int[] screen() { return screen; }
        @Override public int aspect() { calls.add("36"); return aspect; }
        @Override public boolean restore(int ratio) { calls.add("171(" + ratio + ")"); return true; }
        @Override public void log(String line) { }
    }

    private static List<String> run(int[] area, int[] timing, int aspect) {
        Fake f = new Fake();
        f.area = area;
        f.timing = timing;
        f.aspect = aspect;
        AreaReset.onPlayerStart(f);
        return f.calls;
    }

    public static void main(String[] a) {
        // the X50 / HB output timing is 3840 x 2160 on a 1920 x 1080 screen: 1920 / 3840 = 0 in ints, reset every time
        eq("4K output, full 16:9 area: reset with the 36 value", List.of("151", "57", "36", "171(1)"),
                run(new int[] {0, 0, 3840, 2160}, new int[] {3840, 2160}, 1));
        eq("4K output, 21:9: reset with 5", List.of("151", "57", "36", "171(5)"),
                run(new int[] {0, 257, 3840, 1646}, new int[] {3840, 2160}, 5));
        // a 1080p output: the factor is 1, a full area sends nothing, a lower or narrower one resets
        eq("1080p output, full area: nothing sent", List.of("151", "57"),
                run(new int[] {0, 0, 1920, 1080}, new int[] {1920, 1080}, 1));
        eq("1080p output, shifted 21:9 band: reset", List.of("151", "57", "36", "171(5)"),
                run(new int[] {0, 100, 1920, 823}, new int[] {1920, 1080}, 5));
        eq("1080p output, 4:3 box: reset with 0", List.of("151", "57", "36", "171(0)"),
                run(new int[] {240, 0, 1440, 1080}, new int[] {1920, 1080}, 0));
        // an unread area counts as 0 x 0 (stock DisplayArea(0, 0, 0, 0))
        eq("area unread: reset", List.of("151", "57", "36", "171(1)"), run(null, new int[] {1920, 1080}, 1));
        // no timing (0): stock factor 1
        eq("timing 0 x 0: factor 1, full area sends nothing", List.of("151", "57"),
                run(new int[] {0, 0, 1920, 1080}, new int[] {0, 0}, 1));
        eq("needed: the integer factor of a 4K timing is 0", true,
                AreaReset.needed(new int[] {0, 0, 3840, 2160}, new int[] {3840, 2160}, new int[] {1920, 1080}));
        eq("needed: a full 1080p area", false,
                AreaReset.needed(new int[] {0, 0, 1920, 1080}, new int[] {1920, 1080}, new int[] {1920, 1080}));
        eq("needed: one line short", true,
                AreaReset.needed(new int[] {0, 0, 1920, 1079}, new int[] {1920, 1080}, new int[] {1920, 1080}));
        Fake f = new Fake();
        f.failArea = true;
        f.timing = new int[] {3840, 2160};
        AreaReset.onPlayerStart(f);
        eq("a failing 151 read ends the check: nothing sent", List.of(), f.calls);

        System.out.println("AreaResetTest: " + (checks - fails) + " passed, " + fails + " failed");
        if (fails > 0) System.exit(1);
    }
}
