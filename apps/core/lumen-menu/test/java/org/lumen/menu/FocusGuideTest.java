// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import static com.google.common.truth.Truth.assertWithMessage;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * The picture of the remote on the focus page is data (vendors/xgimi/remotes/focus_guide.tsv): every model with that hint has the picture that
 * the rule of the stock (RemoteFocusCell) gives for the remote it comes with. Only the B990C has the key on its side.
 */
final class FocusGuideTest {
    private final List<String[]> rules = new ArrayList<>();
    /** The version of the remote that a model ships with. */
    private final Map<String, String> remotes = new LinkedHashMap<>();

    @BeforeEach void read() {
        for (String line : Model.file("vendors/xgimi/remotes/focus_guide.tsv").split("\n")) {
            if (line.isEmpty() || line.startsWith("#")) continue;
            String[] f = line.split("\t");
            if (f[0].equals("rule") && f.length == 6) rules.add(f);
            else if (f[0].equals("model") && f.length == 4) remotes.put(f[1], f[2]);
            else assertWithMessage("well-formed row: " + line).fail();
        }
    }

    @Test void theRulesOfTheStockInItsOrder() {
        assertWithMessage("rules: the stock RemoteFocusCell order ends with the catch-all")
                .that(!rules.isEmpty() && rules.get(rules.size() - 1)[1].equals("*")).isTrue();
        assertWithMessage("the B990C remote has the side key, its neighbours the front key")
                .that(token(rules, "B990C_CY01").equals("focus_guide_side") && token(rules, "B980C_CY02").equals("focus_guide_front")
                        && token(rules, "B970C_CY07_CY_V1.0.4").equals("focus_guide_front")).isTrue();
        assertWithMessage("an unknown or empty version has no picture (stock: the old paddle remote)")
                .that(token(rules, "").equals("-") && token(rules, "X123").equals("-")).isTrue();
        assertWithMessage("B995C (a press is manual focus there) has no Lumen text yet").that(token(rules, "B995C_CY01")).isEqualTo("-");
        for (String[] r : rules) {
            String t = r[2];
            assertWithMessage("rule " + r[1] + ": a token the module draws").that(t.equals("-") || MenuProfile.HINT_PICTURES.contains(t)).isTrue();
        }
    }

    @Test void everyModelShowsItsOwnRemote() {
        int checked = 0;
        for (Model x : Model.all()) {
            MenuProfile p = x.menu;
            String hint = p.hints().get(FeatureId.FOCUS_GUIDE);
            if (hint == null) continue;
            checked++;
            String remote = remotes.get(p.model());
            assertWithMessage("%s: vendors/xgimi/remotes/focus_guide.tsv has no row \"model\" with the remote of %s", x, p.model()).that(remote).isNotNull();
            String want = token(rules, remote);
            assertWithMessage(x + ": focus.guide = " + want + " (remote " + remote + "), has " + hint).that(hint).isEqualTo(want);
        }
        assertWithMessage("the MT9681 profiles were checked (" + checked + ")").that(checked >= 5).isTrue();
    }

    /** Stock RemoteFocusCell: the first rule whose any substring the upper-case version contains, '*' takes the rest. */
    private static String token(List<String[]> rules, String version) {
        String v = version.toUpperCase(java.util.Locale.ROOT);
        for (String[] r : rules) {
            if (r[1].equals("*")) return r[2];
            for (String m : r[1].split("\\|")) if (v.contains(m)) return r[2];
        }
        return "-";
    }
}
