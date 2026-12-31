// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.lumen.moduleapi.CoreProtocol;

/**
 * Capability "colorspace" (Core API level 12) through CoreCalls, as the Auto colour space module sees it, over a family whose
 * row keeps what it takes: the facts of the input, the pace of the reads, a write that answers with what the vendor kept, the
 * stock refusals, and the mark of what Auto stands for, which goes with its module.
 */
final class ColorSpaceCapTest {
    static final class Row implements ColorSpaceCap.Unit {
        List<String> options = Arrays.asList("auto", "bt709", "bt2020");
        final List<String> calls = new ArrayList<>();
        final ColorSpaceCap.Facts facts = new ColorSpaceCap.Facts();
        String refusal, kept = "auto";
        boolean dead, inGame, labels = true;

        @Override public List<String> options() { return options; }

        @Override public ColorSpaceCap.Facts read(boolean withValue) {
            calls.add(withValue ? "read all" : "read");
            facts.value = withValue ? kept : null;
            facts.mode = withValue ? "cinema" : null;
            return facts;
        }

        @Override public String write(String token) {
            calls.add("write " + token);
            if (dead) throw new IllegalStateException("no answer");
            if (refusal == null) kept = token;
            return refusal;
        }

        @Override public long minMs() { return 400; }

        @Override public boolean inGame() { return inGame; }

        @Override public boolean labels() { return labels; }

        @Override public ColorSpaceCap.Facts label() {
            calls.add("label");
            return facts;
        }
    }

    static final CoreCalls.Caller A = new CoreCalls.Caller(true, false, "a", 10001, "org.lumen.module.a"),
            B = new CoreCalls.Caller(true, false, "b", 10002, "org.lumen.module.b");

    private final Row row = new Row();
    private long now;
    private final ColorSpaceCap cap = new ColorSpaceCap(row, () -> now);
    private final CoreCalls core = new CoreCalls(() -> null, () -> "", () -> 0L, Collections.singletonMap(CoreProtocol.CAP_COLOR_SPACE, cap));

    private Map<String, Object> call(String verb, String key, Object value) {
        Map<String, Object> a = new HashMap<>();
        if (key != null) a.put(key, value);
        Map<String, Object> r = core.call(A, CoreProtocol.CAP_COLOR_SPACE + "." + verb, a);
        r.remove(CoreProtocol.KEY_EVENT_SEQ);
        return r;
    }

    private Map<String, Object> info(boolean withValue) { return call("info", CoreProtocol.KEY_ON, withValue); }

    private Map<String, Object> set(Object token) { return call("set", CoreProtocol.KEY_VALUE, token); }

    private Map<String, Object> auto(Object token) { return call("auto", CoreProtocol.KEY_VALUE, token); }

    @Test void theFactsOfTheInputAsFarAsTheyAreKnown() {
        assertThat(info(false).keySet()).containsExactly(CoreProtocol.KEY_OK, CoreProtocol.KEY_PORT, CoreProtocol.KEY_PRESENT, CoreProtocol.KEY_GAME, CoreProtocol.KEY_OPTIONS);
        row.facts.port = 2;
        row.facts.present = true;
        row.facts.game = true;
        row.facts.hdrType = 1;
        row.facts.label = 3;
        row.facts.switchable = false;
        now += 400;
        Map<String, Object> r = info(true);
        assertThat((String[]) r.get(CoreProtocol.KEY_OPTIONS)).asList().containsExactly("auto", "bt709", "bt2020").inOrder();
        assertThat(r).containsAtLeast(CoreProtocol.KEY_PORT, 2, CoreProtocol.KEY_PRESENT, true, CoreProtocol.KEY_GAME, true, CoreProtocol.KEY_HDR_TYPE, 1,
                CoreProtocol.KEY_LABEL, 3, CoreProtocol.KEY_SWITCHABLE, false, CoreProtocol.KEY_VALUE, "auto", CoreProtocol.KEY_MODE, "cinema");
        assertThat(row.calls).containsExactly("read", "read all").inOrder();
    }

    /** A Z9X keeps the colour space out of a game, and a Core of before says nothing: for a module both have to look the same. */
    @Test void onlyAStockWithTheItemInItsGameMenuSaysSo() {
        row.facts.game = true;
        assertThat(info(true)).doesNotContainKey(CoreProtocol.KEY_IN_GAME);
        row.inGame = true;
        now += 400;
        assertThat(info(true)).containsAtLeast(CoreProtocol.KEY_IN_GAME, true, CoreProtocol.KEY_GAME, true);
        assertThat(set("bt2020")).containsEntry(CoreProtocol.KEY_IN_GAME, true);
    }

    /** A family that says nothing of the two has neither. */
    @Test void aFamilyThatSaysNothingOfThem() throws Exception {
        ColorSpaceCap.Unit plain = new ColorSpaceCap.Unit() {
            @Override public List<String> options() { return row.options; }

            @Override public ColorSpaceCap.Facts read(boolean withValue) { return row.facts; }

            @Override public String write(String token) { return null; }

            @Override public long minMs() { return 400; }
        };
        ColorSpaceCap of = new ColorSpaceCap(plain, () -> now);
        assertThat(of.verbs()).asList().containsExactly("info", "set", "auto").inOrder();
        assertThat(of.call("info", new HashMap<>(), A)).doesNotContainKey(CoreProtocol.KEY_IN_GAME);
        assertThat(plain.label().port).isEqualTo(0);
    }

    /** The look every few seconds costs its own call and nothing else, and it is no answer to the question for the facts. */
    @Test void theLabelAlone() {
        now = 5_000;
        row.facts.port = 2;
        row.facts.label = 3;
        assertThat(call("label", null, null)).containsExactly(CoreProtocol.KEY_OK, true, CoreProtocol.KEY_PORT, 2, CoreProtocol.KEY_LABEL, 3);
        row.facts.label = null;
        now += 399;
        assertWithMessage("a module that asks too fast").that(call("label", null, null)).containsAtLeast(CoreProtocol.KEY_LABEL, 3, CoreProtocol.KEY_LIMITED, true);
        now++;
        assertThat(call("label", null, null)).containsExactly(CoreProtocol.KEY_OK, true, CoreProtocol.KEY_PORT, 2);
        assertThat(info(false)).doesNotContainKey(CoreProtocol.KEY_LIMITED);
        assertThat(row.calls).containsExactly("label", "label", "read").inOrder();
        row.labels = false;
        assertThat(cap.verbs()).asList().containsExactly("info", "set", "auto").inOrder();
        assertThat(call("label", null, null)).containsEntry(CoreProtocol.KEY_ERROR, CoreProtocol.ERR_UNKNOWN_OP);
    }

    /** A module that asks too fast gets the last answer and is told so; the costly value is read when that one lacks it. */
    @Test void aReadHasItsPace() {
        assertThat(info(false)).doesNotContainKey(CoreProtocol.KEY_LIMITED);
        now = 399;
        assertThat(info(false)).containsEntry(CoreProtocol.KEY_LIMITED, true);
        assertThat(row.calls).containsExactly("read");
        assertThat(info(true)).containsEntry(CoreProtocol.KEY_VALUE, "auto");
        assertThat(info(true)).containsAtLeast(CoreProtocol.KEY_VALUE, "auto", CoreProtocol.KEY_LIMITED, true);
        assertThat(info(false)).containsEntry(CoreProtocol.KEY_LIMITED, true);
        assertThat(row.calls).containsExactly("read", "read all").inOrder();
        now += 400;
        assertThat(info(false)).doesNotContainKey(CoreProtocol.KEY_LIMITED);
        assertThat(row.calls).containsExactly("read", "read all", "read").inOrder();
        assertThat(core.call(A, "colorspace.info", null)).containsEntry(CoreProtocol.KEY_LIMITED, true);
    }

    @Test void aWriteAnswersWithWhatTheVendorKept() {
        now = 5_000;
        info(false);
        Map<String, Object> r = set("bt2020");
        assertThat(r).containsEntry(CoreProtocol.KEY_VALUE, "bt2020");
        assertThat(r).doesNotContainKey(CoreProtocol.KEY_LIMITED);
        assertThat(info(true)).containsAtLeast(CoreProtocol.KEY_VALUE, "bt2020", CoreProtocol.KEY_LIMITED, true);     // that read counts for the pace
        assertThat(row.calls).containsExactly("read", "write bt2020", "read all").inOrder();
    }

    /** After a refusal nobody knows what is on screen: the next look is a new one, however soon it comes. */
    @Test void aRefusalOrADeadVendorComesThroughAndEndsTheLastAnswer() {
        info(true);
        row.refusal = "lumen_note_ai";
        Map<String, Object> r = set("bt709");
        assertThat(r).containsAtLeast(CoreProtocol.KEY_REFUSED, true, CoreProtocol.KEY_REASON, "lumen_note_ai");
        assertThat(info(true)).doesNotContainKey(CoreProtocol.KEY_LIMITED);
        row.dead = true;
        assertThat(set("bt709")).containsAtLeast(CoreProtocol.KEY_REFUSED, true, CoreProtocol.KEY_REASON, CoreProtocol.COLORSPACE_VENDOR);
        assertThat(row.calls).containsExactly("read all", "write bt709", "read all", "write bt709").inOrder();
    }

    @Test void onlyAValueOfTheRowIsWritten() {
        for (Object bad : new Object[] {null, "", "p3", 2}) {
            assertThat(set(bad)).containsAtLeast(CoreProtocol.KEY_REFUSED, true, CoreProtocol.KEY_REASON, CoreProtocol.COLORSPACE_NOT_A_VALUE);
        }
        assertThat(core.call(A, "colorspace.set", null)).containsEntry(CoreProtocol.KEY_REASON, CoreProtocol.COLORSPACE_NOT_A_VALUE);
        assertThat(row.calls).isEmpty();
    }

    @Test void whatAutoStandsForGoesWithItsModule() {
        assertThat(cap.autoToken()).isNull();
        assertThat(auto("bt2020")).containsExactly(CoreProtocol.KEY_OK, true);
        assertThat(cap.autoToken()).isEqualTo("bt2020");
        assertThat(auto("p3")).containsAtLeast(CoreProtocol.KEY_REFUSED, true, CoreProtocol.KEY_REASON, CoreProtocol.COLORSPACE_NOT_A_VALUE);
        core.clientGone(B);
        assertThat(cap.autoToken()).isEqualTo("bt2020");
        core.clientGone(CoreCalls.Caller.of(10001, "org.lumen.module.a"));
        assertThat(cap.autoToken()).isNull();
        for (Object none : new Object[] {"", null, 7}) {
            auto("bt709");
            assertThat(auto(none)).containsExactly(CoreProtocol.KEY_OK, true);
            assertThat(cap.autoToken()).isNull();
        }
        auto("bt709");
        core.call(A, "colorspace.auto", null);
        assertThat(cap.autoToken()).isNull();
        auto("bt709");
        row.options = Arrays.asList("auto", "bt2020");                     // another picture mode, whose row has no such value
        assertThat(cap.autoToken()).isNull();
    }

    @Test void aUnitWithoutTheRowHasNoSuchCapability() {
        assertThat(cap.verbs()).asList().containsExactly("info", "set", "auto", "label").inOrder();
        assertThat(cap.limits()).containsExactly("options", "auto,bt709,bt2020", "min_ms", "400");
        assertThat(call("nope", null, null)).containsEntry(CoreProtocol.KEY_ERROR, CoreProtocol.ERR_UNKNOWN_OP);
        row.options = Collections.emptyList();
        assertThat(cap.verbs()).isEmpty();
        assertThat(cap.limits()).isEmpty();
        assertThat(info(false)).containsEntry(CoreProtocol.KEY_ERROR, CoreProtocol.ERR_UNKNOWN_OP);
        assertThat(row.calls).isEmpty();
    }
}
