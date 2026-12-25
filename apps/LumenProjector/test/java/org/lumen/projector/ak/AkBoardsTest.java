// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.ak;

import static com.google.common.truth.Truth.assertWithMessage;

import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * The boards of the auto keystone, which the vendor's camera has to find: as large and as dark as the pictures of the stock that they were
 * measured on, with its four markers (ArUco, four by four) at their places.
 */
final class AkBoardsTest {
    /** The top left of the cells of each marker on the short throw boards. */
    private static final float[][] LCK_AT = {{420, 349}, {1360, 349}, {1360, 591}, {420, 591}};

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

    @Test void eachIsThePictureOfTheStock() {
        String[] keys = {AkBoards.AK4, AkBoards.LCK1, AkBoards.LCK2, AkBoards.LCK3, AkBoards.LCK4};
        long[] stockDark = {350350, 486118, 480200, 480200, 481218};
        // of every corner of every rectangle: one pixel changes it
        long[] print = {-6969300666115646731L, -6781218478215972005L, 3466105948724409747L, -1211388279891837805L,
                -2187728093124631333L};
        for (int k = 0; k < keys.length; k++) {
            AkBoards b = AkBoards.of(keys[k]);
            assertWithMessage(keys[k] + " exists").that(b).isNotNull();
            assertWithMessage(keys[k] + " key").that(b.key()).isEqualTo(keys[k]);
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
            assertWithMessage(keys[k] + " black area = the stock picture's dark area").that(area).isEqualTo(stockDark[k]);
            long fp = 0;
            for (float[] r : rs) for (float v : r) fp = fp * 1_000_003L + (long) v;
            assertWithMessage(keys[k] + " geometry fingerprint").that(fp).isEqualTo(print[k]);
            assertWithMessage(keys[k] + " inside the frame").that(inside).isTrue();
            assertWithMessage(keys[k] + " no overlapping rects").that(overlap).isFalse();
            assertWithMessage(keys[k] + " caption only under AK4").that(b.caption()).isEqualTo(AkBoards.AK4.equals(keys[k]));
            if (b.caption()) assertWithMessage(keys[k] + " y 999 and below free for the caption").that(bottom <= AkPatternSpec.CAPTION_TOP).isTrue();
            assertWithMessage(keys[k] + " no white rects").that(countWhite(b)).isEqualTo(0);
        }
    }

    @Test void theMarkersOfTheFourMarkerBoard() {
        AkBoards ak4 = AkBoards.of(AkBoards.AK4);
        float[][] ak4At = {{420, 350}, {1360, 350}, {1360, 590}, {420, 589}};
        for (int id = 0; id < 4; id++) {
            assertWithMessage("AK4 marker " + id).that(marker(ak4, ak4At[id][0], ak4At[id][1], false)).isEqualTo(id);
            assertWithMessage("AK4 marker " + id + " black border").that(ring(ak4, ak4At[id][0], ak4At[id][1], true)).isTrue();
        }
    }

    @Test void theMarkersOfTheShortThrowBoards() {
        for (String key : new String[] {AkBoards.LCK2, AkBoards.LCK3}) {
            AkBoards b = AkBoards.of(key);
            for (int id = 0; id < 4; id++) {
                assertWithMessage(key + " marker " + id).that(marker(b, LCK_AT[id][0], LCK_AT[id][1], false)).isEqualTo(id);
                assertWithMessage(key + " marker " + id + " black border").that(ring(b, LCK_AT[id][0], LCK_AT[id][1], true)).isTrue();
            }
        }
    }

    /** The first and the last are white on black. */
    @Test void theirInvertedMarkers() {
        for (String key : new String[] {AkBoards.LCK1, AkBoards.LCK4}) {
            AkBoards b = AkBoards.of(key);
            for (int id = 0; id < 4; id++) {
                assertWithMessage(key + " inverted marker " + id).that(marker(b, LCK_AT[id][0], LCK_AT[id][1], true)).isEqualTo(id);
                assertWithMessage(key + " inverted marker " + id + " white quiet ring").that(ring(b, LCK_AT[id][0], LCK_AT[id][1], false)).isTrue();
            }
            assertWithMessage(key + " frame left bar").that(b.black(360, 500)).isTrue();
            assertWithMessage(key + " frame bar between the markers").that(b.black(500, 540)).isTrue();
            assertWithMessage(key + " frame right side").that(b.black(1560, 700)).isTrue();
            assertWithMessage(key + " inside the frame is white").that(b.black(400, 330)).isFalse();
        }
    }

    @Test void anUnknownNameIsNoBoard() {
        assertWithMessage("unknown board").that(AkBoards.of("ak2_two")).isNull();
        assertWithMessage("no board").that(AkBoards.of(null)).isNull();
    }

    private static int countWhite(AkBoards b) {
        int[] n = {0};
        b.whiteRects((l, t, r, bt) -> n[0]++);
        return n[0];
    }
}
