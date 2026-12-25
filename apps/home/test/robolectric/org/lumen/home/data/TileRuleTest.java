// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.data;

import static com.google.common.truth.Truth.assertWithMessage;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;

import org.junit.Test;

/**
 * Home's Projector row on an image without a projector app (data/TileRule): the JMGO KD11CN image has Lumen Home but
 * no projector app of its vendor yet, so every tile that would send SHOW_PANEL to nobody is left out; Android settings
 * and screen mirroring stay. With the projector app the row is as before (only the provider's unsupported tiles go).
 */
public final class TileRuleTest {
    static final String[] ALL = {"action:autofocus", "section:keystone", "section:picture", "section:sound", "section:eye",
            "action:lamp_standby", "action:sleep_timer", "section:general", "settings", "miracast"};

    static List<Card> row() {
        List<Card> out = new ArrayList<>();
        for (String i : ALL) {
            Card k = new Card(Card.TILE, "tile:" + i, i);
            k.intent = i;
            out.add(k);
        }
        return out;
    }

    static List<String> intents(List<Card> l) {
        List<String> out = new ArrayList<>();
        for (Card k : l) out.add(k.intent);
        return out;
    }

    @Test
    public void onlyTilesThatWork() throws Exception {
        List<Card> r = row();
        TileRule.keep(r, true, Collections.emptySet());
        assertWithMessage("projector app, no provider list: every tile, as before").that(intents(r)).isEqualTo(Arrays.asList(ALL));
        r = row();
        TileRule.keep(r, false, Collections.emptySet());
        assertWithMessage("no projector app: only Android settings and mirroring").that(intents(r)).isEqualTo(Arrays.asList("settings", "miracast"));
        r = row();
        TileRule.keep(r, true, new HashSet<>(Arrays.asList("section:eye", "tile:action:autofocus")));
        assertWithMessage("the provider's unsupported tile by intent goes").that(intents(r).contains("section:eye")).isFalse();
        assertWithMessage("the provider's unsupported tile by Card id goes").that(intents(r).contains("action:autofocus")).isFalse();
        assertWithMessage("the other tiles stay").that(intents(r).size()).isEqualTo(ALL.length - 2);
        r = row();
        TileRule.keep(r, false, new HashSet<>(Collections.singletonList("miracast")));
        assertWithMessage("no projector app and the provider list together").that(intents(r)).isEqualTo(Collections.singletonList("settings"));
        for (String i : ALL) {
            assertWithMessage("needsProjector " + i).that(TileRule.needsProjector(i)).isEqualTo(!i.equals("settings") && !i.equals("miracast"));
        }
        // InputSource builds the row through this rule with what the image has (no model check)
    }
}
