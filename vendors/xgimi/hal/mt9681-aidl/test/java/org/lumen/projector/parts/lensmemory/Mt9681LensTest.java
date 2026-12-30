// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.lensmemory;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.lumen.projector.geometry.GeometryOwed;
import org.lumen.projector.geometry.Keystone;
import org.lumen.projector.geometry.LensSnapshot;
import org.lumen.projector.parts.zoom.ZoomHal;
import org.lumen.projector.picture.PictureHal;

/** What the vendor of an MT9681 projector gets when Lumen puts a stored lens position back. The order of the steps is the shared part's (LensRestoreTest). */
public final class Mt9681LensTest {
    private static final int[] FULL = new int[8], SMALLER = {20, 0, 0, 0, 0, 0, 0, 12};

    private final List<String> sent = new ArrayList<>();
    private Keystone.Grid grid = new Keystone.Grid(Keystone.MODE_FOUR_POINT);
    /** What the vendor's check of new corners says, null when its answer gets lost. */
    private Boolean check = true;
    /** The vendor rounds the corners by so much, and it may have another kind of keystone after the write. */
    private int rounds;
    private boolean warps;

    /** The answers of the other calls, by their names. */
    private final Map<String, Object> answers = new HashMap<>();

    private final InvocationHandler vendor = (proxy, m, args) -> {
        if (m.getName().equals("keystoneGet")) return grid == null ? null : grid.copy();
        sent.add(m.getName() + (args == null || args[0] instanceof Keystone.Grid ? "" : Arrays.toString(args)));
        if (m.getName().equals("keystoneCheck")) {
            if (check == null) throw new IOException("lost");
            return check;
        }
        if (m.getName().equals("keystoneApply")) {
            grid = warps ? new Keystone.Grid(Keystone.MODE_FOUR_POINT + 1) : ((Keystone.Grid) args[0]).copy();
            for (int i = 0; i < Keystone.POINTS; i++) if (grid.x[i] != 0) grid.x[i] += rounds;
            return false;                                              // its 0 for done arrives as a no
        }
        return answers.getOrDefault(m.getName(), m.getReturnType() == int.class ? (Object) 0 : null);
    };
    private final Mt9681Lens lens = new Mt9681Lens(as(ZoomHal.class), as(PictureHal.class));

    private <T> T as(Class<T> hal) { return hal.cast(Proxy.newProxyInstance(hal.getClassLoader(), new Class<?>[] {hal}, vendor)); }

    /** What a dead process has left open is closed by the next one, so the zoom session is written down for as long as it is open. */
    @Test
    void theSessionOfTheZoomIsOwedWhileItIsOpen() throws Exception {
        GeometryOwed.paid(GeometryOwed.ZOOM);                          // of another test
        lens.zoomStart();
        assertThat(GeometryOwed.owed(GeometryOwed.ZOOM)).isTrue();
        lens.zoomFinish();
        assertThat(GeometryOwed.owed(GeometryOwed.ZOOM)).isFalse();
        assertThat(sent).containsExactly("zoomStart", "zoomFinish").inOrder();
    }

    @Test
    void eachAxisHasItsOwnNumberAtTheVendor() throws Exception {
        answers.put("shiftAim", true);
        assertThat(lens.shiftAim(LensSnapshot.Axis.H, -300)).isTrue();
        answers.put("shiftAim", false);
        assertWithMessage("a refusal").that(lens.shiftAim(LensSnapshot.Axis.V, 1200)).isFalse();
        assertThat(sent).containsExactly("shiftAim[9, -300]", "shiftAim[10, 1200]").inOrder();
    }

    @Test
    void theOtherCallsGoAsTheyAreAndSoDoTheirAnswers() throws Exception {
        int[] steps = {0, 6, 1}, limit = {0, -2};
        answers.putAll(Map.of("zoomStep", steps, "zoomLimitStep", limit, "shiftHalls", "the halls", "irisLevel", 40, "lightLevel", 5, "zoomOptical", -1, "zoomDigital", -2, "zoomLimit", -3));
        assertThat(lens.zoomStep()).isEqualTo(steps);
        assertThat(lens.zoomLimitStep()).isEqualTo(limit);
        assertThat(lens.shiftHalls()).isEqualTo("the halls");
        assertThat(lens.irisLevel()).isEqualTo(40);
        assertThat(lens.lightLevel()).isEqualTo(5);
        sent.clear();
        assertThat(lens.zoomOptical(7)).isEqualTo(-1);
        assertThat(lens.zoomDigital(2)).isEqualTo(-2);
        assertThat(lens.zoomLimit(-1)).isEqualTo(-3);
        lens.irisLevelSet(60);
        lens.lightLevelSet(8);
        assertThat(sent).containsExactly("zoomOptical[7]", "zoomDigital[2]", "zoomLimit[-1]", "irisLevelSet[60]", "lightLevelSet[8]").inOrder();
    }

    @Test
    void theSharesAreTheTwoReadsOfTheLensShiftPage() throws Exception {
        answers.put("shiftPosition", "0.43,0.00");
        assertThat(lens.shiftShares()).isEqualTo(new int[] {-43, -43});
        answers.put("shiftPosition", "");
        assertThat(lens.shiftShares()).isNull();
    }

    @Test
    void theLevelsOfTheLightAreThoseOfTheMenu() {
        for (int level = -1; level <= 12; level++) assertWithMessage("" + level).that(lens.lightTakes(level)).isEqualTo(level >= 1 && level <= 10);
    }

    @Test
    void theFourCornersGoIntoTheGridThatIsThereAndTheRestOfItStays() throws Exception {
        grid.x[40] = 1920;
        grid.y[40] = 1080;
        assertThat(lens.corners()).isEqualTo(FULL);
        assertWithMessage("they stand already").that(lens.cornersBack(FULL)).isTrue();
        assertThat(sent).isEmpty();
        assertThat(lens.cornersBack(SMALLER)).isTrue();
        assertThat(sent).containsExactly("keystoneCheck", "keystoneApply").inOrder();
        assertThat(lens.corners()).isEqualTo(SMALLER);
        assertThat(grid.x[Keystone.CORNER[0]]).isEqualTo(20);
        assertThat(grid.y[Keystone.CORNER[3]]).isEqualTo(12);
        assertThat(grid.x[40]).isEqualTo(1920);
        assertThat(grid.y[40]).isEqualTo(1080);
    }

    /** The vendor answers no in any case, so only the corners that are read after it count. */
    @Test
    void cornersAreBackWhenTheVendorHasThemGiveOrTakeItsRounding() throws Exception {
        for (int r = 0; r <= 5; r++) {
            grid = new Keystone.Grid(Keystone.MODE_FOUR_POINT);
            rounds = r;
            assertWithMessage("" + r).that(lens.cornersBack(SMALLER)).isEqualTo(r <= 3);
        }
    }

    @Test
    void cornersThatTheVendorsCheckRefusesAreNotWritten() throws Exception {
        check = false;
        assertThat(lens.cornersBack(SMALLER)).isFalse();
        assertThat(sent).containsExactly("keystoneCheck");
        check = null;
        assertThrows(IOException.class, () -> lens.cornersBack(SMALLER));
        assertThat(sent).doesNotContain("keystoneApply");
    }

    /** The four corners mean nothing in the vendor's other kinds of keystone: they are not written there. */
    @Test
    void cornersAreNotForAnotherKindOfKeystone() throws Exception {
        warps = true;
        assertWithMessage("another kind after the write").that(lens.cornersBack(SMALLER)).isFalse();
        sent.clear();
        assertThat(lens.corners()).isNull();
        assertThat(lens.cornersBack(SMALLER)).isFalse();
        grid = null;
        assertThat(lens.corners()).isNull();
        assertThat(lens.cornersBack(SMALLER)).isFalse();
        assertThat(sent).isEmpty();
    }
}
