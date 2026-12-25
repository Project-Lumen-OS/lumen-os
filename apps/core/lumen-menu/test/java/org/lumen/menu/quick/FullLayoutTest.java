// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu.quick;

import static com.google.common.truth.Truth.assertWithMessage;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.lumen.menu.FeatureId;

/** FullLayout: All settings as the user arranged it. */
final class FullLayoutTest {
    private static final FeatureId[] v = FeatureId.values();
    private static final FeatureId r1 = v[0], r2 = v[1], r3 = v[2], r4 = v[3], r5 = v[4];
    private static final List<FeatureId> g1 = Arrays.asList(r1, r2, r3), g2 = Arrays.asList(r4, r5);
    private static final List<List<FeatureId>> groups = Arrays.asList(g1, g2);
    private static final String sec = "picture", other = "sound";

    private final FullLayout e = FullLayout.EMPTY;
    /** The first row one place down. */
    private final FullLayout m = e.move(sec, groups, r1, 1);

    @Test void aHiddenRowLeavesThePageAndNotTheEditor() {
        assertWithMessage("empty keeps the stock order").that(e.arrange(sec, g1).equals(g1) && e.ordered(sec, g2).equals(g2)).isTrue();
        assertWithMessage("empty shows every row").that(e.shown(sec, r1) && e.isEmpty()).isTrue();

        FullLayout h = e.toggle(sec, r2);
        assertWithMessage("a hidden row leaves the page").that(h.arrange(sec, g1).equals(Arrays.asList(r1, r3)) && !h.shown(sec, r2)).isTrue();
        assertWithMessage("a hidden row stays in the editor's list").that(h.ordered(sec, g1)).isEqualTo(g1);
        assertWithMessage("hiding is per section").that(h.shown(other, r2) && h.arrange(other, g1).equals(g1)).isTrue();
        assertWithMessage("toggle twice shows it again").that(h.toggle(sec, r2).arrange(sec, g1).equals(g1) && h.toggle(sec, r2).isEmpty()).isTrue();
        assertWithMessage("layouts are immutable").that(e.isEmpty() && e.shown(sec, r2)).isTrue();
    }

    @Test void aRowMovesInsideItsGroup() {
        assertWithMessage("down swaps with the next row").that(m != null && m.arrange(sec, g1).equals(Arrays.asList(r2, r1, r3))).isTrue();
        assertWithMessage("other groups keep their order").that(m != null && m.arrange(sec, g2).equals(g2)).isTrue();
        assertWithMessage("other sections keep their order").that(m != null && m.arrange(other, g1).equals(g1)).isTrue();
        assertWithMessage("up at the top of a group stays").that(e.move(sec, groups, r1, -1)).isNull();
        assertWithMessage("down at the end of a group stays (never into the next group)").that(e.move(sec, groups, r3, 1)).isNull();
        assertWithMessage("a row of no group stays").that(e.move(sec, Arrays.asList(g1), r4, 1)).isNull();
        assertWithMessage("delta 0 is no move").that(e.move(sec, groups, r2, 0)).isNull();
        FullLayout m2 = m.move(sec, groups, r1, 1);
        assertWithMessage("moves add up").that(m2 != null && m2.arrange(sec, g1).equals(Arrays.asList(r2, r3, r1))).isTrue();
        assertWithMessage("a big delta moves one place").that(e.move(sec, groups, r1, 5).arrange(sec, g1)).isEqualTo(Arrays.asList(r2, r1, r3));
        FullLayout mh = m.toggle(sec, r1);
        assertWithMessage("hidden and moved together")
                .that(mh.arrange(sec, g1).equals(Arrays.asList(r2, r3)) && mh.ordered(sec, g1).equals(Arrays.asList(r2, r1, r3))).isTrue();
    }

    @Test void rowsThatCameOrWentWithAnUpdate() {
        List<FeatureId> grown = Arrays.asList(r1, r2, r3, v[5]);
        assertWithMessage("a row that came with an update stands at the end of its group").that(m.arrange(sec, grown)).isEqualTo(Arrays.asList(r2, r1, r3, v[5]));
        assertWithMessage("a row the projector lacks is never shown").that(m.arrange(sec, Arrays.asList(r1, r3))).isEqualTo(Arrays.asList(r1, r3));
    }

    @Test void aPageIsResetAlone() {
        FullLayout two = m.toggle(other, r4);
        FullLayout rs = two.reset(sec);
        assertWithMessage("reset takes one page back").that(rs.arrange(sec, g1).equals(g1) && !rs.shown(other, r4)).isTrue();
        assertWithMessage("reset of the last change is empty").that(m.reset(sec).isEmpty()).isTrue();
        FullLayout both = m.move(other, groups, r4, 1);
        assertWithMessage("reset keeps the order of other pages")
                .that(both != null && both.reset(sec).arrange(other, g2).equals(Arrays.asList(r5, r4)) && both.reset(sec).arrange(sec, g1).equals(g1)).isTrue();
    }

    @Test void whatIsStoredComesBackAndJunkDoesNot() {
        String w = m.toggle(sec, r1).toggle(other, r5).write();
        FullLayout back = FullLayout.parse(w);
        assertWithMessage("JSON round trip " + w).that(back != null && back.write().equals(w)).isTrue();
        assertWithMessage("JSON keeps the order and the hidden rows")
                .that(back != null && back.arrange(sec, g1).equals(Arrays.asList(r2, r3)) && !back.shown(other, r5)).isTrue();
        assertWithMessage("nothing stored is null").that(FullLayout.parse(null) == null && FullLayout.parse("  ") == null).isTrue();
        assertWithMessage("broken JSON is null").that(FullLayout.parse("{\"v\": 1, \"order\": ") == null && FullLayout.parse("[1]") == null).isTrue();
        assertWithMessage("a newer version is never read").that(FullLayout.parse("{\"v\": 2, \"order\": {}, \"hidden\": []}")).isNull();
        assertWithMessage("no version is never read").that(FullLayout.parse("{\"order\": {}, \"hidden\": []}")).isNull();
        FullLayout junk = FullLayout.parse("{\"v\": 1, \"order\": {\"picture\": [\"no.such.row\", \"" + r2.id + "\", \"" + r2.id + "\", 7]},"
                + " \"hidden\": [\"picture/no.such.row\", \"nosection\", 5, \"picture/" + r3.id + "\"]}");
        assertWithMessage("unknown rows, doubles and non text are dropped").that(junk != null && junk.arrange(sec, g1).equals(Arrays.asList(r2, r1))).isTrue();
        assertWithMessage("unknown rows are not written back")
                .that(junk != null && !junk.write().contains("no.such.row") && !junk.write().contains("nosection")).isTrue();
        String q = e.toggle("a\"b\\c", r1).write();
        assertWithMessage("section names are escaped " + q).that(FullLayout.parse(q) != null && !FullLayout.parse(q).shown("a\"b\\c", r1)).isTrue();
    }
}
