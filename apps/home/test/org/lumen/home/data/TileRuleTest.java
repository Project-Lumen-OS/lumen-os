// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.data;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;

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

    public static void run() throws Exception {
        List<Card> r = row();
        TileRule.keep(r, true, Collections.emptySet());
        T.eq(intents(r), Arrays.asList(ALL), "projector app, no provider list: every tile, as before");
        r = row();
        TileRule.keep(r, false, Collections.emptySet());
        T.eq(intents(r), Arrays.asList("settings", "miracast"), "no projector app: only Android settings and mirroring");
        r = row();
        TileRule.keep(r, true, new HashSet<>(Arrays.asList("section:eye", "tile:action:autofocus")));
        T.eq(intents(r).contains("section:eye"), false, "the provider's unsupported tile by intent goes");
        T.eq(intents(r).contains("action:autofocus"), false, "the provider's unsupported tile by Card id goes");
        T.eq(intents(r).size(), ALL.length - 2, "the other tiles stay");
        r = row();
        TileRule.keep(r, false, new HashSet<>(Collections.singletonList("miracast")));
        T.eq(intents(r), Collections.singletonList("settings"), "no projector app and the provider list together");
        for (String i : ALL) {
            T.eq(TileRule.needsProjector(i), !i.equals("settings") && !i.equals("miracast"), "needsProjector " + i);
        }
        // InputSource builds the row through this rule with what the image has (no model check)
        File home = new File(System.getProperty("home.dir", "."));
        String src = new String(Files.readAllBytes(new File(home, "src/org/lumen/home/data/InputSource.java").toPath()),
                StandardCharsets.UTF_8);
        T.ok(src.contains("TileRule.keep(out, ProjectorBridge.hasProjectorApp(c), ProjectorBridge.unsupportedTiles(c));"),
                "InputSource.tiles keeps the row by the image's projector app and the provider list");
    }
}
