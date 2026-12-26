// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.moduleapi;

import static com.google.common.truth.Truth.assertThat;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.junit.jupiter.api.Test;

/** CorePort and ModuleLink: how a module asks Core and reads its answer, also one that is not there or has something else under the key. */
public final class CorePortTest {
    private static Map<String, Object> answer(Object value) {
        Map<String, Object> r = new HashMap<>();
        r.put("k", value);
        r.put(CoreProtocol.KEY_OK, value);
        return r;
    }

    @Test
    public void onlyTrueIsTrue() {
        assertThat(CorePort.ok(answer(true))).isTrue();
        assertThat(CorePort.b(answer(true), "k")).isTrue();
        for (Object no : new Object[] {false, "true", 1, null}) {
            assertThat(CorePort.ok(answer(no))).isFalse();
            assertThat(CorePort.b(answer(no), "k")).isFalse();
        }
        assertThat(CorePort.ok(null)).isFalse();
        assertThat(CorePort.b(null, "k")).isFalse();
    }

    @Test
    public void numbers() {
        assertThat(CorePort.i(answer(7), "k", -1)).isEqualTo(7);
        assertThat(CorePort.i(answer(7L), "k", -1)).isEqualTo(7);
        assertThat(CorePort.i(answer("7"), "k", -1)).isEqualTo(-1);
        assertThat(CorePort.i(answer(7), "other", -1)).isEqualTo(-1);
        assertThat(CorePort.i(null, "k", -1)).isEqualTo(-1);
    }

    @Test
    public void texts() {
        assertThat(CorePort.s(answer("on"), "k")).isEqualTo("on");
        assertThat(CorePort.s(answer(1), "k")).isNull();
        assertThat(CorePort.s(null, "k")).isNull();
    }

    /** What Core has been asked, and one answer for all of it. */
    private static final class Asked implements CorePort {
        final List<String> calls = new ArrayList<>();
        Map<String, Object> answer = answer(true);

        @Override public Map<String, Object> call(String op, Map<String, Object> args) {
            calls.add(op + new TreeMap<>(args));
            return answer;
        }
    }

    @Test
    public void aModuleAsksForItsRowsAndItsStoreByName() {
        Asked core = new Asked();
        core.answer.put(CoreProtocol.KEY_VALUE, "5.1");
        assertThat(core.row("mcpcm")).isEqualTo("5.1");
        assertThat(core.row("mcpcm", "off")).isTrue();
        assertThat(core.setting("slots")).isEqualTo("5.1");
        assertThat(core.setting("slots", "a")).isTrue();
        assertThat(core.setting("slots", null)).isTrue();
        core.note("mcpcm", "eARC");
        core.note("mcpcm", null);
        assertThat(core.call(CoreProtocol.OP_INFO)).isSameInstanceAs(core.answer);
        assertThat(core.calls).containsExactly("rows.value{id=mcpcm}", "rows.set{id=mcpcm, value=off}", "settings.get{key=slots}",
                "settings.put{key=slots, value=a}", "settings.remove{key=slots}", "settings.put{key=note.mcpcm, value=eARC}",
                "settings.remove{key=note.mcpcm}", "info{}").inOrder();
    }

    @Test
    public void aCoreThatDoesNotAnswerHasNoValue() {
        Asked core = new Asked();
        core.answer = answer(false);
        assertThat(core.row("mcpcm")).isNull();
        assertThat(core.row("mcpcm", "off")).isFalse();
        assertThat(core.setting("slots")).isNull();
        assertThat(core.setting("slots", "a")).isFalse();
        assertThat(core.setting("slots", null)).isFalse();
    }

    @Test
    public void whatThisProjectorHas() {
        Map<String, Object> caps = new HashMap<>();
        caps.put(CoreProtocol.KEY_NAMES, new String[] {"frames", "hud", "light"});
        caps.put(CoreProtocol.KEY_VERBS, new String[] {"info|feed", "info|line"});
        assertThat(CorePort.has(caps, "frames", "feed")).isTrue();
        assertThat(CorePort.has(caps, "hud", "line")).isTrue();
        assertThat(CorePort.has(caps, "frames", "line")).isFalse();
        assertThat(CorePort.has(caps, "frames", "fee")).isFalse();
        assertThat(CorePort.has(caps, "stereo", "info")).isFalse();
        assertThat(CorePort.has(caps, "light", "dim")).isFalse();             // a name without its verbs
        assertThat(CorePort.has(answer(false), "frames", "feed")).isFalse();
        assertThat(CorePort.has(Map.of(CoreProtocol.KEY_NAMES, new String[] {"frames"}), "frames", "feed")).isFalse();
        assertThat(CorePort.has(null, "frames", "feed")).isFalse();
    }

    /** A thread of the module that is still at work when the session ends would take something that nobody gives back. */
    @Test
    public void nothingGoesToCoreAfterTheEndOfTheSession() {
        Asked core = new Asked();
        ModuleLink link = new ModuleLink(core);
        assertThat(link.open("token")).isTrue();
        link.close();
        link.close();
        assertThat(CorePort.ok(link.call("stereo.set", CoreProtocol.KEY_VALUE, "sbs"))).isFalse();
        assertThat(link.open("token")).isFalse();
        assertThat(link.events()).isEmpty();
        assertThat(core.calls).containsExactly("session.open{token=token}", "session.close{}").inOrder();
    }

    /** Every answer has the number of Core's newest event. A module hears of what happens from its first call on, and asks only when there is something. */
    @Test
    public void itAsksForEventsOnlyWhenThereAreNewOnes() {
        for (long before : new long[] {0, 7}) {
            long[] newest = {before};
            List<Object> polls = new ArrayList<>();
            ModuleLink link = new ModuleLink((op, args) -> {
                Map<String, Object> r = answer(true);
                r.put(CoreProtocol.KEY_EVENT_SEQ, newest[0]);
                if (!op.equals("events.poll")) return r;
                polls.add(args.get(CoreProtocol.KEY_SINCE));
                r.put(CoreProtocol.KEY_NAMES, new String[] {"source", "feature"});
                r.put(CoreProtocol.KEY_VALUES, new String[] {"hdmi1", "a=b"});
                r.put(CoreProtocol.KEY_SEQ, newest[0]);
                return r;
            });
            link.call(CoreProtocol.OP_INFO);
            assertThat(link.events()).isEmpty();
            newest[0] += 2;
            assertThat(link.events()).isEmpty();                               // no answer has said so yet
            link.call(CoreProtocol.OP_INFO);
            List<String> heard = new ArrayList<>();
            for (String[] e : link.events()) heard.add(e[0] + " " + e[1]);
            assertThat(heard).containsExactly("source hdmi1", "feature a=b").inOrder();
            assertThat(link.events()).isEmpty();
            assertThat(polls).containsExactly(before);
        }
    }

    /** A Core that breaks off in the middle of its answer: what is whole counts. */
    @Test
    public void anEventWithoutItsOtherHalfIsLeftOut() {
        for (int[] lengths : new int[][] {{2, 1}, {1, 2}}) {
            ModuleLink link = new ModuleLink((op, args) -> {
                Map<String, Object> r = answer(true);
                r.put(CoreProtocol.KEY_NAMES, Arrays.copyOf(new String[] {"source", "feature"}, lengths[0]));
                r.put(CoreProtocol.KEY_VALUES, Arrays.copyOf(new String[] {"hdmi1", "a=b"}, lengths[1]));
                r.put(CoreProtocol.KEY_SEQ, 1L);
                return r;
            });
            assertThat(link.events()).hasSize(1);
        }
    }
}
