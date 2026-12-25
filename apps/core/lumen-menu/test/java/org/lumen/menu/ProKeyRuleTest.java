// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import static com.google.common.truth.Truth.assertWithMessage;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

/**
 * A remote key that has one professional picture setting (ProKeyRule): the rule, and every model with a page of professional
 * settings. Every setting there takes a key and none has a name twice, only the rows of one press (reset, delete) take none. How a key acts
 * on a page that a family builds itself: MenuRowsTest.
 */
final class ProKeyRuleTest {
    /** Profile rows that are no row of their own on the page or a list (ProKeyRule.kindOf): no key, by design. */
    private static final Set<String> NO_ROW = new HashSet<>(Arrays.asList(FeatureId.PICTURE_CUSTOM_NEW.id, FeatureId.BOOST.id,
            FeatureId.LAMP.id, FeatureId.PICTURE_MODE.id, FeatureId.PICTURE_ANTI_RBE_MODE.id, FeatureId.PROJECTION_MODE.id));

    @Test void everySettingOfThePageOfEveryModelTakesAKey() {
        int pages = 0;
        for (Model x : Model.all()) if (everySettingTakesAKey(x.code, x.menu, x.spec)) pages++;
        assertWithMessage("profiles with a professional page of their own rows: " + pages).that(pages > 0).isTrue();
    }

    @Test void whatAKeyDoesWithARow() {
        assertWithMessage("a switch flips").that(ProKeyRule.kind(true, false, false, false)).isEqualTo(ProKeyRule.Kind.FLIP);
        assertWithMessage("a slider or a choice in place gets the bar").that(ProKeyRule.kind(false, true, false, false)).isEqualTo(ProKeyRule.Kind.BAR);
        assertWithMessage("a row with a chevron opens its page").that(ProKeyRule.kind(false, false, true, true)).isEqualTo(ProKeyRule.Kind.OPEN);
        assertWithMessage("a one-shot row (no chevron) takes no key").that(ProKeyRule.kind(false, false, true, false)).isNull();
        assertWithMessage("a header or a note takes no key").that(ProKeyRule.kind(false, false, false, false)).isNull();
        List<String> keys = Arrays.asList("a", null, "b", "a", "c", "d");
        List<ProKeyRule.Kind> kinds = Arrays.asList(ProKeyRule.Kind.FLIP, ProKeyRule.Kind.BAR, ProKeyRule.Kind.BAR,
                ProKeyRule.Kind.BAR, null, ProKeyRule.Kind.OPEN);
        assertWithMessage("offered: page order, no row without a name or a kind, a name once")
                .that(ProKeyRule.offered(keys, kinds)).isEqualTo(Arrays.asList(0, 2, 5));
        assertWithMessage("the key of the bar on screen closes it").that(ProKeyRule.closesOwnBar("picture.gamma", "picture.gamma")).isTrue();
        assertWithMessage("another key does not close it as its own")
                .that(!ProKeyRule.closesOwnBar("picture.gamma", "picture.noise") && !ProKeyRule.closesOwnBar(null, "picture.noise")).isTrue();
    }

    @Test void aKeyActsOnlyOnAnOpenRow() {
        assertWithMessage("read: a switch flips with no window").that(ProKeyRule.act(ProKeyRule.Kind.FLIP, true, true, false, false)).isEqualTo(ProKeyRule.Act.FLIP);
        assertWithMessage("read: a slider or a choice shows the bar")
                .that(ProKeyRule.act(ProKeyRule.Kind.BAR, true, true, false, false)).isEqualTo(ProKeyRule.Act.BAR);
        for (ProKeyRule.Kind k : new ProKeyRule.Kind[]{ProKeyRule.Kind.FLIP, ProKeyRule.Kind.BAR}) {
            assertWithMessage("read " + k + ": hidden now = nothing").that(ProKeyRule.act(k, false, true, false, false)).isEqualTo(ProKeyRule.Act.NOTHING);
            assertWithMessage("read " + k + ": greyed now = nothing").that(ProKeyRule.act(k, true, false, false, false)).isEqualTo(ProKeyRule.Act.NOTHING);
            assertWithMessage("read " + k + ": the page refused (AI mode) = nothing")
                    .that(ProKeyRule.act(k, true, true, true, false)).isEqualTo(ProKeyRule.Act.NOTHING);
            assertWithMessage("read " + k + ": stock keeps the row closed = nothing")
                    .that(ProKeyRule.act(k, true, true, false, true)).isEqualTo(ProKeyRule.Act.NOTHING);
        }
        assertWithMessage("read: a page row never acts after a read (it opens at once)")
                .that(ProKeyRule.act(ProKeyRule.Kind.OPEN, true, true, false, false)).isEqualTo(ProKeyRule.Act.NOTHING);
    }

    @Test void theKeysOfTheBar() {
        assertWithMessage("bar: RIGHT +1, LEFT -1")
                .that(ProKeyRule.step(ProKeyRule.DPAD_RIGHT, false) == 1 && ProKeyRule.step(ProKeyRule.DPAD_LEFT, false) == -1).isTrue();
        assertWithMessage("bar: mirrored in a right to left language")
                .that(ProKeyRule.step(ProKeyRule.DPAD_RIGHT, true) == -1 && ProKeyRule.step(ProKeyRule.DPAD_LEFT, true) == 1).isTrue();
        assertWithMessage("bar: UP, DOWN, OK do not step")
                .that(ProKeyRule.step(ProKeyRule.DPAD_UP, false) == 0 && ProKeyRule.step(ProKeyRule.DPAD_DOWN, true) == 0
                        && ProKeyRule.step(ProKeyRule.DPAD_CENTER, false) == 0).isTrue();
        assertWithMessage("bar: OK, ENTER, UP, DOWN close it")
                .that(ProKeyRule.closes(ProKeyRule.DPAD_CENTER) && ProKeyRule.closes(ProKeyRule.ENTER) && ProKeyRule.closes(ProKeyRule.NUMPAD_ENTER)
                        && ProKeyRule.closes(ProKeyRule.DPAD_UP) && ProKeyRule.closes(ProKeyRule.DPAD_DOWN)).isTrue();
        assertWithMessage("bar: LEFT, RIGHT, BACK (4) and media keys are not its close keys")
                .that(!ProKeyRule.closes(ProKeyRule.DPAD_LEFT) && !ProKeyRule.closes(ProKeyRule.DPAD_RIGHT) && !ProKeyRule.closes(4)
                        && !ProKeyRule.closes(85)).isTrue();
        assertWithMessage("the bar goes 3 s after the last key").that(ProKeyRule.HIDE_MS).isEqualTo(3_000);
    }

    @Test void aChoiceOfOffAndOnIsASwitch() {
        // a choice of exactly off, on is drawn as a switch (RowForm): it flips; any other choice steps
        MenuProfile two = Model.made("\"picture.memc\": {\"options\": [\"off\", \"on\"]}, \"hdmi.range\": {\"options\": [\"auto\", \"full\", \"limited\"]}");
        assertWithMessage("an off / on choice flips with no bar").that(ProKeyRule.kindOf(FeatureId.PICTURE_MEMC, two)).isEqualTo(ProKeyRule.Kind.FLIP);
        assertWithMessage("a choice of more values gets the bar").that(ProKeyRule.kindOf(FeatureId.HDMI_RANGE, two)).isEqualTo(ProKeyRule.Kind.BAR);
    }

    /** False for a model without a professional page of its profile. */
    private static boolean everySettingTakesAKey(String model, MenuProfile p, MenuSpec spec) {
        FeatureId page = null;
        for (FeatureId f : new FeatureId[]{FeatureId.PICTURE_SETTINGS, FeatureId.PICTURE_PRO}) {
            if (spec.pages.containsKey(f)) page = f;
        }
        if (page == null) return false;
        List<String> keys = new ArrayList<>();
        List<ProKeyRule.Kind> kinds = new ArrayList<>();
        List<String> none = new ArrayList<>();
        for (FeatureId f : spec.pageRowsOf(page)) {
            if (f == FeatureId.PICTURE_PQ) {                // one slider row per picture slider (MenuPages.add)
                for (String item : p.items(f)) { keys.add(FeatureId.pq(item).id); kinds.add(ProKeyRule.Kind.BAR); }
                continue;
            }
            ProKeyRule.Kind k = ProKeyRule.kindOf(f, p);
            if (f.kind == FeatureKind.ACTION || f.kind == FeatureKind.INFO) {
                assertWithMessage(model + ": the one-shot row " + f.id + " takes no key").that(k).isNull();
            }
            if (f.kind == FeatureKind.TOGGLE) assertWithMessage(model + ": the switch " + f.id + " flips with no bar").that(k).isEqualTo(ProKeyRule.Kind.FLIP);
            if (f.kind == FeatureKind.CHOICE && p.options(f).equals(Arrays.asList("off", "on"))) {
                assertWithMessage(model + ": the off / on choice " + f.id + " is a switch: it flips with no bar").that(k).isEqualTo(ProKeyRule.Kind.FLIP);
            }
            keys.add(f.id);
            kinds.add(k);
            if (k == null) none.add(f.id + ":" + f.kind);
        }
        List<Integer> offered = ProKeyRule.offered(keys, kinds);
        Set<String> unique = new HashSet<>(keys);
        assertWithMessage(model + ": every row of " + page.id + " has its own name (" + keys.size() + " rows)").that(unique.size()).isEqualTo(keys.size());
        boolean onlyOneShot = true;
        for (String n : none) {
            onlyOneShot &= n.endsWith(":ACTION") || n.endsWith(":INFO") || NO_ROW.contains(n.substring(0, n.indexOf(':')));
        }
        assertWithMessage(model + ": every setting row takes a key, only one-shot or list rows do not " + none).that(onlyOneShot).isTrue();
        assertWithMessage(model + ": offered = every row with a kind (" + offered.size() + ")").that(offered.size() == keys.size() - none.size()).isTrue();
        return true;
    }
}
