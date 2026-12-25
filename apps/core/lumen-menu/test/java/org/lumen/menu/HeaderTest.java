// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import static com.google.common.truth.Truth.assertWithMessage;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

/** The headers and the lines of every page (MenuSpec.headerShown and lineShown, which RowBinder asks): on screen only while a row of theirs is. A greyed row keeps them. */
final class HeaderTest {
    private static final MenuProfile hb = Model.of("g0130").menu;
    private static final MenuSpec spec = Model.of("g0130").spec;

    @Test void aHeaderIsThereWhileOneOfItsRowsIs() {
        for (String sec : spec.sections.keySet()) {
            for (MenuSpec.Group g : spec.sections.get(sec)) {
                if (g.header == null) continue;
                MenuState.Builder all = MenuState.builder();
                for (FeatureId f : g.rows) {
                    all.hide(f);
                    for (String it : hb.items(f)) all.hide(FeatureId.pq(it));
                }
                assertWithMessage(sec + "/" + g.header + ": every row hidden = no header").that(spec.headerShown(g.rows, all.build())).isFalse();
                for (FeatureId keep : g.rows) {
                    MenuState.Builder one = MenuState.builder();
                    for (FeatureId f : g.rows) if (f != keep) one.hide(f);
                    assertWithMessage(sec + "/" + g.header + ": " + keep + " alone keeps the header").that(spec.headerShown(g.rows, one.build())).isTrue();
                }
                assertWithMessage(sec + "/" + g.header + ": greyed rows keep their header")
                        .that(spec.headerShown(g.rows, MenuState.builder().disable(g.rows.get(0)).build())).isTrue();
            }
        }
    }

    @Test void theFourPictureSlidersAreOneRow() {
        MenuState pqGone = MenuState.builder().hide(FeatureId.pq("brightness")).hide(FeatureId.pq("contrast"))
                .hide(FeatureId.pq("saturation")).hide(FeatureId.pq("sharpness")).build();
        assertWithMessage("the picture sliders count as gone when all of them are").that(spec.rowShown(FeatureId.PICTURE_PQ, pqGone)).isFalse();
        assertWithMessage("one picture slider left keeps them")
                .that(spec.rowShown(FeatureId.PICTURE_PQ, MenuState.builder().hide(FeatureId.pq("brightness")).build())).isTrue();
    }

    @Test void aLineStandsBetweenTwoShownRows() {
        for (String dev : new String[] {"g0082", "g0058"}) {
            MenuSpec s = Model.of(dev).spec;
            List<MenuSpec.Group> gs = s.sections.get(MenuSpec.KEYSTONE);
            int at = -1;
            for (int i = 0; i < gs.size(); i++) if (MenuSpec.LINE.equals(gs.get(i).header)) at = i;
            assertWithMessage(dev + ": the Keystone page has its stock line between two groups").that(at > 0).isTrue();
            List<FeatureId> above = new ArrayList<>(), rows = gs.get(at).rows;
            for (int i = 0; i < at; i++) above.addAll(gs.get(i).rows);
            MenuState.Builder none = MenuState.builder(), below = MenuState.builder();
            for (FeatureId f : above) none.hide(f);
            for (FeatureId f : rows) below.hide(f);
            assertWithMessage(dev + ": the line shows between shown rows").that(s.lineShown(above, rows, MenuState.builder().build())).isTrue();
            assertWithMessage(dev + ": every row above hidden = no line on top").that(s.lineShown(above, rows, none.build())).isFalse();
            assertWithMessage(dev + ": every row below hidden = no line").that(s.lineShown(above, rows, below.build())).isFalse();
            for (FeatureId keep : above) {
                MenuState.Builder one = MenuState.builder();
                for (FeatureId f : above) if (f != keep) one.hide(f);
                assertWithMessage(dev + ": " + keep + " alone above keeps the line").that(s.lineShown(above, rows, one.build())).isTrue();
            }
            assertWithMessage(dev + ": a greyed row keeps it").that(s.lineShown(above, rows, MenuState.builder().disable(above.get(0)).build())).isTrue();
        }
    }
}
