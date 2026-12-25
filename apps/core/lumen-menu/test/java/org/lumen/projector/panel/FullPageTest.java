// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertWithMessage;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.lumen.menu.FeatureId;
import org.lumen.menu.FeatureKind;
import org.lumen.menu.MenuProfile;
import org.lumen.menu.MenuSpec;
import org.lumen.menu.MenuState;
import org.lumen.menu.Model;
import org.lumen.menu.Trait;

/**
 * Every page of every model as the list that the menu makes of it (headers, rows, lines of text): with each combination of grey rows it is
 * walked with UP and DOWN by the rules that AllSettingsView runs, and with each combination of hidden rows its headers are asked as RowBinder asks.
 */
final class FullPageTest {
    private static final int HEADER = 0, ROW = 1, TEXT = 2;
    /** Feature-level combinations are enumerated in full up to this many rows on a page, sampled above. */
    private static final int FULL_BITS = 14;

    /** One line of the list: its kind, the feature of a row (null for a header or a hint line), its group. */
    private static final class Line {
        final int kind, group;
        final FeatureId feature;

        Line(int kind, FeatureId feature, int group) {
            this.kind = kind;
            this.feature = feature;
            this.group = group;
        }

        @Override public String toString() { return kind == HEADER ? "--" : kind == TEXT ? "text" : String.valueOf(feature); }
    }

    /**
     * The lines of a list of groups (a section page, or a page of the menu's own rows in buildPage order, sec null): the
     * light level is a slider row outside the light bar's own section (the stock image page starts with it).
     */
    private static List<Line> lines(MenuProfile p, List<MenuSpec.Group> groups, String sec) {
        List<Line> out = new ArrayList<>();
        int g = 0;
        for (MenuSpec.Group gr : groups) {
            if (gr.header != null) out.add(new Line(HEADER, null, g));
            for (FeatureId f : gr.rows) {
                if (FeatureId.BOOST == f || FeatureId.LAMP == f && MenuSpec.LAMP.equals(sec)) out.add(new Line(TEXT, f, g));
                else if (FeatureId.PICTURE_PQ == f) for (String it : p.items(f)) out.add(new Line(ROW, FeatureId.pq(it), g));
                else if (f.kind == FeatureKind.CHOICE && f.is(Trait.INLINE_RADIO)) for (String o : p.options(f)) out.add(new Line(ROW, f, g));
                else out.add(new Line(ROW, f, g));
            }
            g++;
        }
        return out;
    }

    /** UP / DOWN through the page with the rows of {@code greyed} unusable: every usable row in order, the end shown. */
    private static void walk(String where, List<Line> ls, Set<FeatureId> greyed) {
        boolean[] can = new boolean[ls.size()];
        List<Integer> usable = new ArrayList<>();
        for (int i = 0; i < ls.size(); i++) {
            can[i] = ls.get(i).kind == ROW && !greyed.contains(ls.get(i).feature);
            if (can[i]) usable.add(i);
        }
        if (usable.isEmpty()) return;
        int first = usable.get(0), last = usable.get(usable.size() - 1);
        List<Integer> seen = new ArrayList<>();
        seen.add(first);
        boolean endShown = MenuLayout.listEnd(can, first, true);
        for (int at = first, n = 0; n <= ls.size(); n++) {
            int to = MenuLayout.listTarget(can, at, true);
            if (to == at) break;
            seen.add(to);
            boolean end = MenuLayout.listEnd(can, to, true);
            if (!(end == (to == last))) throw new AssertionError(where + ": DOWN onto " + ls.get(to) + " scrolls to the end only at the last usable row");
            endShown |= end;
            at = to;
        }
        if (!(seen.equals(usable))) throw new AssertionError(where + ": DOWN visits every usable row in order " + seen + " vs " + usable);
        if (!(endShown)) throw new AssertionError(where + ": the rows under the last usable row (" + ls.subList(last + 1, ls.size()) + ") never come into view");
        if (!(MenuLayout.listTarget(can, last, true) == last)) throw new AssertionError(where + ": DOWN at the last usable row stays in the list");
        if (!(MenuLayout.listEnd(can, last, true))) throw new AssertionError(where + ": DOWN again at the last usable row shows the end");
        boolean topShown = MenuLayout.listEnd(can, last, false);
        int at = last;
        for (int n = 0; n <= ls.size(); n++) {
            int to = MenuLayout.listTarget(can, at, false);
            if (to == at) break;
            topShown |= MenuLayout.listEnd(can, to, false);
            at = to;
        }
        if (!(at == first && topShown)) throw new AssertionError(where + ": UP back to the first usable row shows the top (headers above it)");
    }

    /**
     * Rows of {@code hidden} gone: a header is shown exactly while its group keeps a row (never a header alone), a line
     * only with a row above it too (never at the top).
     */
    private static void headers(String where, MenuSpec spec, List<Line> ls, Set<FeatureId> hidden, List<MenuSpec.Group> groups) {
        MenuState.Builder b = MenuState.builder();
        for (FeatureId f : hidden) b.hide(f);
        MenuState st = b.build();
        for (int i = 0; i < ls.size(); i++) {
            Line l = ls.get(i);
            if (l.kind != HEADER) continue;
            MenuSpec.Group g = groups.get(l.group);
            boolean line = MenuSpec.LINE.equals(g.header);
            List<FeatureId> above = new ArrayList<>();
            for (int k = 0; k < l.group; k++) above.addAll(groups.get(k).rows);
            boolean shown = line ? spec.lineShown(above, g.rows, st) : spec.headerShown(g.rows, st);
            boolean rowsBelow = false, rowsAbove = false;
            for (int k = i + 1; k < ls.size() && ls.get(k).group == l.group; k++) {
                rowsBelow |= ls.get(k).kind == ROW && !st.hidden(ls.get(k).feature);     // RowBinder's rows
            }
            for (int k = 0; k < i; k++) rowsAbove |= ls.get(k).kind == ROW && !st.hidden(ls.get(k).feature);
            if (!(shown == (rowsBelow && (!line || rowsAbove)))) throw new AssertionError(where + ": header " + g.header + " shown " + shown + " with rows " + rowsBelow + (line ? ", rows above " + rowsAbove : ""));
        }
    }

    private static List<FeatureId> features(List<Line> ls) {
        List<FeatureId> out = new ArrayList<>();
        for (Line l : ls) {
            FeatureId f = l.kind == ROW ? l.feature : null;
            if (f != null && !out.contains(f)) out.add(f);
        }
        return out;
    }

    private static Set<FeatureId> subset(List<FeatureId> fs, long mask) {
        Set<FeatureId> s = new HashSet<>();
        for (int i = 0; i < fs.size(); i++) if ((mask >> i & 1) != 0) s.add(fs.get(i));
        return s;
    }

    private static List<Long> masks(int n) {
        List<Long> out = new ArrayList<>();
        if (n <= FULL_BITS) { for (long m = 0; m < 1L << n; m++) out.add(m); return out; }
        java.util.Random r = new java.util.Random(7);
        for (int k = 0; k < n; k++) { out.add(1L << k); out.add(((1L << n) - 1) & ~((1L << k) - 1)); }
        for (int k = 0; k < 4096; k++) out.add(r.nextLong() & ((1L << n) - 1));
        return out;
    }

    @ParameterizedTest @MethodSource("org.lumen.menu.Model#all")
    void everyPageIsWalkedWithEveryRowGreyAndHidden(Model x) {
        Map<String, List<MenuSpec.Group>> pages = new LinkedHashMap<>(x.spec.sections);
        // the pages of the menu's own rows too: the page of the picture settings has headers
        x.spec.pages.forEach((page, groups) -> pages.put("page " + page, groups));
        assertWithMessage(x + ": its pages").that(pages.size()).isAtLeast(3);
        pages.forEach((name, groups) -> {
            List<Line> ls = lines(x.menu, groups, x.spec.sections.containsKey(name) ? name : null);
            List<FeatureId> fs = features(ls);
            for (long m : masks(fs.size())) {
                walk(x + "/" + name, ls, subset(fs, m));
                headers(x + "/" + name, x.spec, ls, subset(fs, m), groups);
            }
        });
    }

    /** All settings, Picture, on a Z9X HB without HDMI: its three HDMI rows are grey and the last ones of the page. */
    @Test void theGreyRowsUnderTheLastOneComeIntoView() {
        // The profile also names the G0148 tree's rainbow reduction (picture.anti_rbe, stock dapengfhm: the last
        // picture row, right after Reset all), which the adapter hides on the G0130 of the photo (AidlFeatures)
        MenuProfile hb = Model.of("g0130").menu;
        MenuSpec spec = Model.of("g0130").spec;
        Set<FeatureId> offHdmi = new HashSet<>(Arrays.asList(FeatureId.HDMI_RANGE, FeatureId.HDMI_EDID, FeatureId.PICTURE_ASPECT));
        for (FeatureId last : new FeatureId[] {FeatureId.PICTURE_RESET_ALL, FeatureId.PICTURE_ANTI_RBE}) {
            String unit = last == FeatureId.PICTURE_RESET_ALL ? "HB G0130 picture: " : "HB G0148 picture: ";
            List<Line> ls = lines(hb, spec.sections.get(MenuSpec.PICTURE), MenuSpec.PICTURE);
            if (last == FeatureId.PICTURE_RESET_ALL) ls.removeIf(l -> l.feature == FeatureId.PICTURE_ANTI_RBE);
            boolean[] can = new boolean[ls.size()];
            int at = -1;
            for (int i = 0; i < ls.size(); i++) {
                can[i] = ls.get(i).kind == ROW && !offHdmi.contains(ls.get(i).feature);
                if (ls.get(i).feature == last) at = i;
            }
            if (!(at > 0 && ls.get(at + 1).kind == HEADER && ls.size() == at + 5)) throw new AssertionError(unit + last + ", then the HDMI header and its three rows " + ls);
            if (!(last == FeatureId.PICTURE_RESET_ALL || at > 0 && ls.get(at - 1).feature == FeatureId.PICTURE_RESET_ALL)) throw new AssertionError(unit + "rainbow reduction right after Reset all, as the stock dapengfhm tree " + ls);
            if (!(at > 0 && MenuLayout.listTarget(can, at - 1, true) == at && MenuLayout.listEnd(can, at, true))) throw new AssertionError(unit + "DOWN onto " + last + " scrolls to the end, the greyed HDMI rows come into view");
        }
        MenuState off = MenuState.builder().disable(FeatureId.HDMI_RANGE).build();
        if (!(spec.headerShown(spec.sections.get(MenuSpec.PICTURE).get(1).rows, off))) throw new AssertionError("HB picture: greyed HDMI rows keep their header");
    }
}
