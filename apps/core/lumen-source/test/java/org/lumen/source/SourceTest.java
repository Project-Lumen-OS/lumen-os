// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.source;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** The remote's Source key: the cycle of the stock, quick presses, the text of the card, and the table of every model. */
final class SourceTest {
    private static final int H = SourceCycle.HOME, N = SourceCycle.NONE;
    /** After the last port the Z9X, the HB, the MT9681 projectors and the others go Home, the Play 6 stays among its ports. */
    private static final SourceRule HOME = rule("home"), FIRST = rule("first");

    private static SourceRule rule(String afterLast) {
        return SourceRule.parse("# the key on this model\nafter_last\t" + afterLast + "\twhy\nosd_ms\t3000\n");
    }

    private static int next(SourceRule r, int[] ports, Set<Integer> connected, int from) {
        return SourceCycle.next(r, ports, connected, from);
    }

    @Test void fromHomeTheFirstConnectedPortComesFirst() {
        int[] two = {1, 2};
        assertThat(next(HOME, two, Set.of(1, 2), H)).isEqualTo(1);
        assertThat(next(HOME, two, Set.of(2), H)).isEqualTo(2);
        assertWithMessage("nothing connected").that(next(HOME, two, Set.of(), H)).isEqualTo(1);
    }

    @Test void onAPortTheNextOneComesConnectedOrNotAndHomeAfterTheLast() {
        int[] two = {1, 2};
        assertThat(next(HOME, two, Set.of(1, 2), 1)).isEqualTo(2);
        assertWithMessage("HDMI 2 is empty").that(next(HOME, two, Set.of(1), 1)).isEqualTo(2);
        assertThat(next(HOME, two, Set.of(1, 2), 2)).isEqualTo(H);
        assertThat(next(HOME, two, Set.of(), 2)).isEqualTo(H);
        assertWithMessage("a third port comes before Home").that(next(HOME, new int[] {1, 2, 3}, Set.of(3), 2)).isEqualTo(3);
    }

    @Test void withoutAnotherPortThereIsNoStep() {
        assertWithMessage("on the one port").that(next(HOME, new int[] {2}, Set.of(2), 2)).isEqualTo(N);
        assertWithMessage("no input registered").that(next(HOME, new int[0], Set.of(), H)).isEqualTo(N);
    }

    @Test void theOnePortOfThePlay6() {
        int[] one = {1};
        assertThat(next(FIRST, one, Set.of(1), H)).isEqualTo(1);
        assertThat(next(FIRST, one, Set.of(), H)).isEqualTo(1);
        assertWithMessage("on HDMI the key does nothing").that(next(FIRST, one, Set.of(1), 1)).isEqualTo(N);
        assertWithMessage("after a last port the first one again").that(next(FIRST, new int[] {1, 2}, Set.of(), 2)).isEqualTo(1);
    }

    @Test void quickPressesGoOnFromTheLastStepNotFromTheScreen() {
        SourcePress s = new SourcePress();
        int[] two = {1, 2};
        List<Integer> go = new ArrayList<>(), shown = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            SourceStep step = s.press(1000 + i * 250, HOME, two, Set.of(1, 2), i < 3 ? H : 1);     // what the screen says comes late
            go.add(step.go);
            shown.add(step.shown);
        }
        assertThat(go).containsExactly(1, 2, H, 1, 2, H).inOrder();
        assertWithMessage("the card names each step").that(shown).isEqualTo(go);
    }

    @Test void afterTheCardIsGoneThePressStartsFromTheScreen() {
        SourcePress s = new SourcePress();
        int[] two = {1, 2};
        s.press(1000, HOME, two, Set.of(1, 2), H);
        s.press(1500, HOME, two, Set.of(1, 2), H);
        assertWithMessage("the time counts from the last press").that(s.burst(1500 + HOME.osdMs - 1, HOME)).isTrue();
        assertThat(s.burst(1500 + HOME.osdMs, HOME)).isFalse();
        SourceStep later = s.press(1510 + HOME.osdMs, HOME, two, Set.of(1, 2), 2);
        assertThat(later.from).isEqualTo(2);
        assertThat(later.go).isEqualTo(H);
    }

    @Test void quickPressesOnTheOnePortStayThereAndTheCardKeepsNamingIt() {
        SourcePress s = new SourcePress();
        List<Integer> go = new ArrayList<>(), shown = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            SourceStep step = s.press(i * 300, FIRST, new int[] {1}, Set.of(1), H);
            go.add(step.go);
            shown.add(step.shown);
        }
        assertThat(go).containsExactly(1, N, N).inOrder();
        assertThat(shown).containsExactly(1, 1, 1).inOrder();
    }

    @ParameterizedTest
    @ValueSource(strings = {"after_last\thome\n", "osd_ms\t3000\n", "after_last\tnext\nosd_ms\t3000\n", "after_last\thome\nosd_ms\t50\n",
            "after_last\thome\nosd_ms\t3000\nskip\tyes\n", "after_last home\n"})
    void aTableWithAMistakeIsRefused(String table) {
        try {
            SourceRule.parse(table);
        } catch (RuntimeException refused) {
            return;
        }
        throw new AssertionError("taken: " + table);
    }

    @Test void theCardNamesThePortAndTheDevice() {
        assertThat(OsdText.line("HDMI 1", "PlayStation 5")).isEqualTo("HDMI 1 \u00b7 PlayStation 5");
        assertThat(OsdText.line("HDMI 1", "Xbox")).isEqualTo("HDMI 1 \u00b7 Xbox");
        assertThat(OsdText.line("HDMI 2", null)).isEqualTo("HDMI 2");
        assertThat(OsdText.line("HDMI 2", "  ")).isEqualTo("HDMI 2");
        assertWithMessage("the same word once").that(OsdText.line("Console", "console")).isEqualTo("Console");
        for (String placeholder : new String[] {"Playback_1", "Playback 2", "Recorder_1", "TV", "Audio System", "Tuner_3"}) {
            assertWithMessage("a made-up name of Android: " + placeholder).that(OsdText.line("HDMI 1", placeholder)).isEqualTo("HDMI 1");
        }
    }

    /** The table in the projector app of every model whose menu has the inputs. */
    @Test void everyModelHasItsTable() throws IOException {
        Set<String> models = new TreeSet<>();
        Map<String, SourceRule> rules = new TreeMap<>();
        for (String line : Files.readAllLines(Path.of(System.getProperty("lumen.models"), "recipes.tsv"))) {
            String[] row = line.split("[\\t ]+");      // MODEL, APP, and the words of a line of its recipe
            if (row[1].equals("LumenProjector") && row[2].equals("menu")
                    && Files.readString(Path.of(System.getProperty("lumen.models"), row[0], "menu.json")).contains("\"input\"")) models.add(row[0]);
            if (row.length == 5 && row[4].equals("assets/lumen_source/source.tsv")) {
                rules.put(row[0], SourceRule.parse(Files.readString(Path.of(System.getProperty("lumen.root"), row[3]))));
            }
        }
        assertThat(models).isNotEmpty();
        assertThat(rules.keySet()).isEqualTo(models);
        rules.forEach((model, rule) -> {
            assertWithMessage(model + " goes Home after its last port").that(rule.homeAfterLast).isEqualTo(!model.equals("g0058"));
            assertWithMessage(model + ": the time of the stock's card").that(rule.osdMs).isEqualTo(3000);
        });
    }
}
