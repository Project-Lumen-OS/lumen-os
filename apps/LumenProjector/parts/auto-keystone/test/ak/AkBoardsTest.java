// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.ak;

import java.util.List;

/**
 * Host check of the measured boards ({@link AkBoards}): the black area equals the dark area of the stock picture each
 * was measured on (AK4: the vendor's public/AK/2.png, 350350 px; LCK1 .. 4: SystemUI ak2_bg_lck1 .. 4), no two rects
 * overlap, everything is inside the 1920 x 1080 frame, the four ArUco DICT_4X4_50 markers decode to ids 0 .. 3 at
 * their measured places (inverted on LCK1 / LCK4, inside the black frame), and only AK4 leaves room for the caption.
 * Run from AkStepsTest (sh test/ak/run.sh).
 */
final class AkBoardsTest {
    private static int failed, passed;

    private static void eq(String what, Object want, Object got) {
        if (want == got || (want != null && want.equals(got))) {
            passed++;
        } else {
            failed++;
            System.out.println("FAIL " + what + ": want " + want + ", got " + got);
        }
    }

    /** The id of the marker whose 4 x 4 data cells start at (x, y); -1 when the bits are no id 0 .. 3. */
    private static int marker(AkBoards b, float x, float y, boolean inverted) {
        int bits = 0;
        for (int r = 0; r < 4; r++) {
            for (int c = 0; c < 4; c++) {
                boolean black = b.black(x + c * AkBoards.CELL + 17.5f, y + r * AkBoards.CELL + 17.5f);
                bits = (bits << 1) | ((inverted ? black : !black) ? 1 : 0);
            }
        }
        for (int id = 0; id < 4; id++) if (AkPatternSpec.ARUCO_4X4_50[id] == bits) return id;
        return -1;
    }

    /** The ring of cells round the data cells is all black (standard) or all white (inverted). */
    private static boolean ring(AkBoards b, float x, float y, boolean black) {
        for (int i = -1; i <= 4; i++) {
            for (int j = -1; j <= 4; j++) {
                if (i >= 0 && i <= 3 && j >= 0 && j <= 3) continue;
                if (b.black(x + j * AkBoards.CELL + 17.5f, y + i * AkBoards.CELL + 17.5f) != black) return false;
            }
        }
        return true;
    }

    static int[] run() {
        String[] keys = {AkBoards.AK4, AkBoards.LCK1, AkBoards.LCK2, AkBoards.LCK3, AkBoards.LCK4};
        long[] stockDark = {350350, 486118, 480200, 480200, 481218};
        // every coordinate pinned: a rolling hash of l, t, r, b over the rects in their order (any 1 px shift changes it)
        long[] print = {-6969300666115646731L, -6781218478215972005L, 3466105948724409747L, -1211388279891837805L,
                -2187728093124631333L};
        for (int k = 0; k < keys.length; k++) {
            AkBoards b = AkBoards.of(keys[k]);
            eq(keys[k] + " exists", true, b != null);
            if (b == null) continue;
            eq(keys[k] + " key", keys[k], b.key());
            List<float[]> rs = b.rectList();
            long area = 0;
            boolean inside = true, overlap = false;
            float bottom = 0;
            for (int i = 0; i < rs.size(); i++) {
                float[] r = rs.get(i);
                area += (long) ((r[2] - r[0]) * (r[3] - r[1]));
                bottom = Math.max(bottom, r[3]);
                if (r[0] < 0 || r[1] < 0 || r[2] > AkPatternSpec.W || r[3] > AkPatternSpec.H || r[2] <= r[0] || r[3] <= r[1]) {
                    inside = false;
                }
                for (int j = 0; j < i; j++) {
                    float[] q = rs.get(j);
                    if (r[0] < q[2] && q[0] < r[2] && r[1] < q[3] && q[1] < r[3]) overlap = true;
                }
            }
            eq(keys[k] + " black area = the stock picture's dark area", stockDark[k], area);
            long fp = 0;
            for (float[] r : rs) for (float v : r) fp = fp * 1_000_003L + (long) v;
            eq(keys[k] + " geometry fingerprint", print[k], fp);
            eq(keys[k] + " inside the frame", true, inside);
            eq(keys[k] + " no overlapping rects", false, overlap);
            eq(keys[k] + " caption only under AK4", AkBoards.AK4.equals(keys[k]), b.caption());
            if (b.caption()) eq(keys[k] + " y 999 and below free for the caption", true, bottom <= AkPatternSpec.CAPTION_TOP);
            eq(keys[k] + " no white rects", 0, countWhite(b));
        }
        // markers at their measured places: (data cells' top left) and ids TL 0, TR 1, BR 2, BL 3
        AkBoards ak4 = AkBoards.of(AkBoards.AK4);
        float[][] ak4At = {{420, 350}, {1360, 350}, {1360, 590}, {420, 589}};
        for (int id = 0; id < 4; id++) {
            eq("AK4 marker " + id, id, marker(ak4, ak4At[id][0], ak4At[id][1], false));
            eq("AK4 marker " + id + " black border", true, ring(ak4, ak4At[id][0], ak4At[id][1], true));
        }
        float[][] lckAt = {{420, 349}, {1360, 349}, {1360, 591}, {420, 591}};
        for (String key : new String[] {AkBoards.LCK2, AkBoards.LCK3}) {
            AkBoards b = AkBoards.of(key);
            for (int id = 0; id < 4; id++) {
                eq(key + " marker " + id, id, marker(b, lckAt[id][0], lckAt[id][1], false));
                eq(key + " marker " + id + " black border", true, ring(b, lckAt[id][0], lckAt[id][1], true));
            }
        }
        for (String key : new String[] {AkBoards.LCK1, AkBoards.LCK4}) {
            AkBoards b = AkBoards.of(key);
            for (int id = 0; id < 4; id++) {
                eq(key + " inverted marker " + id, id, marker(b, lckAt[id][0], lckAt[id][1], true));
                eq(key + " inverted marker " + id + " white quiet ring", true, ring(b, lckAt[id][0], lckAt[id][1], false));
            }
            eq(key + " frame left bar", true, b.black(360, 500));
            eq(key + " frame bar between the markers", true, b.black(500, 540));
            eq(key + " frame right side", true, b.black(1560, 700));
            eq(key + " inside the frame is white", false, b.black(400, 330));
        }
        eq("unknown board", null, AkBoards.of("ak2_two"));
        eq("no board", null, AkBoards.of(null));
        System.out.println("AkBoardsTest: " + passed + " passed, " + failed + " failed");
        return new int[] {passed, failed};
    }

    private static int countWhite(AkBoards b) {
        int[] n = {0};
        b.whiteRects((l, t, r, bt) -> n[0]++);
        return n[0];
    }
}
