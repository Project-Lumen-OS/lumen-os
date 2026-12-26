// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.menu.FeatureId;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.ResultKind;
import org.lumen.projector.hal.Gmpf2Base;
import org.lumen.projector.hal.GmpfBase;
import org.lumen.projector.hal.PutMode;
import org.robolectric.RobolectricTestRunner;

/** The rows Projection and Rear projection: what goes to the vendor, and that it is asked first how things stand now. */
@RunWith(RobolectricTestRunner.class)
public final class PlacementRowsTest {
    private final List<String> sent = new ArrayList<>();
    private int put;
    private boolean auto;

    private final class Vendor extends GmpfBase<String> {
        Vendor() { super(null, null, null); }

        @Override public PutMode getPutMode() { return PutMode.fromWire(put); }

        @Override public boolean getAutoReverse() { return auto; }

        @Override public boolean setAutoReverse(boolean on) { sent.add("flip " + on); auto = on; return true; }

        @Override public void setPutMode(PutMode m) { sent.add("put " + m.wire); put = m.wire; }
    }

    private final class Vendor2 extends Gmpf2Base<String> {
        Vendor2() { super(null, null, null); }

        @Override public boolean disablePushPullScreenForCeiling() { sent.add("push-pull off"); return true; }
    }

    private Result write(PlacementRows rows, FeatureId row, String value, boolean confirmed) throws Exception {
        sent.clear();
        return rows.write(row, value, confirmed, new Vendor(), new Vendor2());
    }

    private static PlacementRows z9x() { return new PlacementRows(PlacementRows.Question.FLIP_OR_CEILING, true, true); }

    private static PlacementRows play6() { return new PlacementRows(PlacementRows.Question.FLIP, false, false); }

    private static PlacementRows hb() { return new PlacementRows(PlacementRows.Question.CEILING, false, true); }

    @Test
    public void nothingIsSentBeforeTheAnswer() throws Exception {
        Result r = write(z9x(), FeatureId.PROJECTION_MODE, "ceiling", false);
        assertThat(r.kind).isEqualTo(ResultKind.ASK);
        assertThat(r.confirm.message).isEqualTo("panel_proj_confirm_ceiling");
        assertThat(sent).isEmpty();
        assertThat(write(z9x(), FeatureId.PROJECTION_MODE, "ceiling", true)).isNull();
        assertThat(sent).containsExactly("flip false", "put 1", "push-pull off").inOrder();
    }

    /** The vendor turned the picture by itself after the menu's last read: the write starts from where it is now. */
    @Test
    public void theAutoFlipMayHaveMovedThePutMode() throws Exception {
        auto = true;
        put = 1;
        assertThat(write(z9x(), FeatureId.PROJECTION_MODE, "ceiling", false)).isNull();
        assertThat(sent).containsExactly("flip false");                // it already hangs: no question, no put mode
    }

    @Test
    public void theRearSwitchKeepsTheAutoFlipWhereTheStockDoes() throws Exception {
        auto = true;
        assertThat(write(play6(), FeatureId.PROJECTION_REAR, "on", false).confirm.message).isEqualTo("panel_proj_confirm_flip");
        write(play6(), FeatureId.PROJECTION_REAR, "on", true);
        assertThat(sent).containsExactly("put 2");
        write(hb(), FeatureId.PROJECTION_REAR, "off", false);
        assertThat(sent).containsExactly("put 0");
        write(z9x(), FeatureId.PROJECTION_REAR, "on", true);
        assertThat(sent).containsExactly("flip false", "put 2").inOrder();
    }

    @Test
    public void thePlay6HasNoPushPullStep() throws Exception {
        write(play6(), FeatureId.PROJECTION_MODE, "ceiling", true);
        assertThat(sent).containsExactly("flip false", "put 1").inOrder();
    }

    /** Its stock asks before a projector that stands is hung, in front of the screen or behind it, and before nothing else. */
    @Test
    public void theHbAsksBeforeTheCeilingAlone() throws Exception {
        for (int desk : new int[] {0, 2}) {
            for (boolean flip : new boolean[] {false, true}) {
                put = desk;
                auto = flip;
                Result r = write(hb(), FeatureId.PROJECTION_MODE, "ceiling", false);
                assertThat(r.kind).isEqualTo(ResultKind.ASK);
                assertThat(r.confirm.message).isEqualTo("panel_proj_confirm_ceiling");
                assertThat(sent).isEmpty();
                assertThat(write(hb(), FeatureId.PROJECTION_MODE, "ceiling", true)).isNull();
                assertThat(sent).containsExactly("flip false", "put " + (desk + 1), "push-pull off").inOrder();
                auto = true;
                assertThat(write(hb(), FeatureId.PROJECTION_MODE, "ceiling", false)).isNull();          // it hangs already
                assertThat(sent).containsExactly("flip false");
                assertThat(write(hb(), FeatureId.PROJECTION_MODE, "table", false)).isNull();
                assertThat(sent).containsExactly("flip false", "put " + desk).inOrder();
                assertThat(write(hb(), FeatureId.PROJECTION_MODE, "auto", false)).isNull();
                assertThat(sent).containsExactly("flip true");
                assertThat(write(hb(), FeatureId.PROJECTION_REAR, desk == 0 ? "on" : "off", false)).isNull();
                assertThat(sent).containsExactly("put " + (2 - desk));
            }
        }
    }

    @Test
    public void aStockWithoutTheQuestionIsNotGivenOne() throws Exception {
        assertThat(write(new PlacementRows(PlacementRows.Question.NONE, false, true), FeatureId.PROJECTION_MODE, "ceiling", false)).isNull();
        assertThat(sent).containsExactly("flip false", "put 1", "push-pull off").inOrder();
    }

    @Test
    public void anUnknownPutModeIsNeverAGuess() throws Exception {
        put = 9;
        Result r = write(z9x(), FeatureId.PROJECTION_MODE, "table", true);
        assertThat(r.kind).isEqualTo(ResultKind.REFUSED);
        assertThat(r.reason).isEqualTo("toast_not_ready");
        assertThat(sent).isEmpty();
    }
}
