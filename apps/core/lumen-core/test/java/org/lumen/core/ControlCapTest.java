// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.lumen.moduleapi.CoreProtocol;
import org.lumen.control.Projector;

/**
 * Capability "control" through CoreCalls, as the network API app sees it: every verb is one question or one order to the menu
 * engine, and its answer comes back whole. A module of the Store gets nothing of it, for these act like the remote in the
 * user's hand.
 */
final class ControlCapTest {
    static final CoreCalls.Caller APP = new CoreCalls.Caller(false, true, "uid:1000 api", 1000, "org.lumen.module.netapi"),
            MODULE = new CoreCalls.Caller(true, false, "uid:10077 a", 10077, "org.lumen.module.a");

    /** The menu engine: what it was asked, and what it answers. */
    static final class Engine implements Projector {
        final List<String> asked = new ArrayList<>();
        boolean takes = true, awake = true, hasMemory;
        int[] volume = {15, 7};
        Boolean muted, pictureOff;
        String input = "hdmi1", busy;
        List<String> inputs = Arrays.asList("home", "hdmi1");
        LensMemory memory;
        boolean hasCorners;
        Corners corners;
        Outcome end = Outcome.DONE;

        private Outcome did(String what) {
            asked.add(what);
            return end;
        }

        @Override public boolean key(String key, String action) { return did("key " + key + " " + action) != null && takes; }

        @Override public int[] volume() { return volume; }

        @Override public boolean setVolume(int step) { return did("volume " + step) != null && takes; }

        @Override public Boolean muted() { return muted; }

        @Override public boolean awake() { return awake; }

        @Override public Outcome standby() { return did("standby"); }

        @Override public Boolean pictureOff() { return pictureOff; }

        @Override public Outcome pictureOff(boolean off) { return did("picture off " + off); }

        @Override public List<String> inputs() { return inputs; }

        @Override public String input() { return input; }

        @Override public Outcome input(String input) { return did("input " + input); }

        @Override public Outcome autofocus() { return did("autofocus"); }

        @Override public void notice(String what, String arg) { did("notice " + what + " " + arg); }

        @Override public boolean hasLensMemory() { return hasMemory; }

        @Override public LensMemory lensMemory() { return memory; }

        @Override public String lensBusy() { return busy; }

        @Override public Set<String> lensMotors() { return new LinkedHashSet<>(Arrays.asList(FOCUS, SHIFT)); }

        @Override public Outcome lensStep(String motor, String dir, int steps) { return did("lens " + motor + " " + dir + " " + steps); }

        @Override public Outcome lensRecall(int id) { return did("recall " + id); }

        @Override public boolean hasCorners() { return hasCorners; }

        @Override public Corners corners() {
            did("read the corners");
            return corners;
        }

        @Override public Outcome cornerStep(String corner, String dir, int steps) { return did("corner " + corner + " " + dir + " " + steps); }

        @Override public Map<String, String> info() { return Collections.emptyMap(); }

        @Override public List<Feature> features() { return Collections.emptyList(); }

        @Override public Map<String, String> read() { return Collections.emptyMap(); }

        @Override public Outcome set(String id, String value) { throw new AssertionError("no verb of the remote"); }

        @Override public Outcome run(String id) { throw new AssertionError("no verb of the remote"); }

        @Override public Outcome open(String id) { throw new AssertionError("no verb of the remote"); }
    }

    private final Engine engine = new Engine();
    private Projector now = engine;
    private final CoreCalls core = new CoreCalls(() -> null, () -> "", () -> 0L, Collections.singletonMap(CoreProtocol.CAP_CONTROL, new ControlCap(() -> now)));

    private Map<String, Object> ask(CoreCalls.Caller who, String verb, Object... kv) {
        Map<String, Object> a = new HashMap<>();
        for (int i = 0; i < kv.length; i += 2) a.put((String) kv[i], kv[i + 1]);
        return core.call(who, CoreProtocol.CAP_CONTROL + "." + verb, a);
    }

    /** The answer without what every answer of Core has. */
    private Map<String, Object> facts(String verb, Object... kv) {
        Map<String, Object> r = ask(APP, verb, kv);
        assertWithMessage(verb).that(r.remove(CoreProtocol.KEY_OK)).isEqualTo(true);
        r.remove(CoreProtocol.KEY_EVENT_SEQ);
        return r;
    }

    /** "ok", or why not. */
    private String order(String verb, Object... kv) {
        Map<String, Object> r = ask(APP, verb, kv);
        return Boolean.TRUE.equals(r.get(CoreProtocol.KEY_OK)) ? "ok" : (String) r.get(CoreProtocol.KEY_ERROR);
    }

    @Test void onlyTheImagesOwnAppsActLikeTheRemote() {
        for (String verb : ControlCap.VERBS) assertWithMessage(verb).that(ask(MODULE, verb).get(CoreProtocol.KEY_ERROR)).isEqualTo(CoreProtocol.ERR_DENIED);
        ControlCap cap = new ControlCap(() -> now);
        assertThat(cap.call(CoreProtocol.CONTROL_STANDBY, null, "somebody").get(CoreProtocol.KEY_ERROR)).isEqualTo(CoreProtocol.ERR_DENIED);
        assertThat(engine.asked).isEmpty();
    }

    @Test void everyVerbHasAnAnswer() {
        for (String verb : ControlCap.VERBS) assertWithMessage(verb).that(order(verb)).isAnyOf("ok", CoreProtocol.ERR_BAD_ARGS);
        assertThat(order("nope")).isEqualTo(CoreProtocol.ERR_UNKNOWN_OP);
        now = null;
        assertThat(order("nope")).isEqualTo(CoreProtocol.ERR_UNKNOWN_OP);
    }

    @Test void beforeTheMenuIsThereNothingIsReady() {
        now = null;
        assertThat(order(CoreProtocol.CONTROL_AWAKE)).isEqualTo(CoreProtocol.ERR_NOT_READY);
        ControlCap broken = new ControlCap(() -> { throw new IllegalStateException("menu"); });
        assertThat(broken.call(CoreProtocol.CONTROL_AWAKE, null, APP).get(CoreProtocol.KEY_ERROR)).isEqualTo(CoreProtocol.ERR_NOT_READY);
    }

    @Test void keysAndVolume() {
        assertThat(order(CoreProtocol.CONTROL_KEY, CoreProtocol.KEY_ID, "home", CoreProtocol.KEY_VALUE, "click")).isEqualTo("ok");
        assertThat(order(CoreProtocol.CONTROL_VOLUME_SET, CoreProtocol.KEY_VALUE, 9)).isEqualTo("ok");
        assertThat(order(CoreProtocol.CONTROL_VOLUME_SET, CoreProtocol.KEY_VALUE, 3L)).isEqualTo("ok");
        assertThat(order(CoreProtocol.CONTROL_VOLUME_SET, CoreProtocol.KEY_VALUE, "12")).isEqualTo("ok");
        assertThat(engine.asked).containsExactly("key home click", "volume 9", "volume 3", "volume 12").inOrder();
        engine.takes = false;
        assertThat(order(CoreProtocol.CONTROL_KEY, CoreProtocol.KEY_ID, "home", CoreProtocol.KEY_VALUE, "click")).isEqualTo(CoreProtocol.ERR_FAILED);
        assertThat(order(CoreProtocol.CONTROL_VOLUME_SET, CoreProtocol.KEY_VALUE, 9)).isEqualTo(CoreProtocol.ERR_FAILED);
    }

    /** An order that is not whole reaches nobody. */
    @Test void ordersWithoutTheirArguments() {
        Object[][] bad = {
            {CoreProtocol.CONTROL_KEY, CoreProtocol.KEY_ID, "home"}, {CoreProtocol.CONTROL_KEY, CoreProtocol.KEY_VALUE, "click"},
            {CoreProtocol.CONTROL_KEY, CoreProtocol.KEY_ID, "", CoreProtocol.KEY_VALUE, "click"}, {CoreProtocol.CONTROL_KEY, CoreProtocol.KEY_ID, 3, CoreProtocol.KEY_VALUE, "click"},
            {CoreProtocol.CONTROL_VOLUME_SET}, {CoreProtocol.CONTROL_VOLUME_SET, CoreProtocol.KEY_VALUE, "loud"}, {CoreProtocol.CONTROL_VOLUME_SET, CoreProtocol.KEY_VALUE, 1.5},
            {CoreProtocol.CONTROL_PICTURE_OFF_SET}, {CoreProtocol.CONTROL_PICTURE_OFF_SET, CoreProtocol.KEY_ON, "on"}, {CoreProtocol.CONTROL_INPUT_SET},
            {CoreProtocol.CONTROL_NOTICE, CoreProtocol.KEY_VALUE, "123456"}, {CoreProtocol.CONTROL_LENS_RECALL},
            {CoreProtocol.CONTROL_LENS_STEP, CoreProtocol.KEY_VALUE, "near", CoreProtocol.KEY_STEPS, 1},
            {CoreProtocol.CONTROL_LENS_STEP, CoreProtocol.KEY_ID, "focus", CoreProtocol.KEY_STEPS, 1},
            {CoreProtocol.CONTROL_LENS_STEP, CoreProtocol.KEY_ID, "focus", CoreProtocol.KEY_VALUE, "near"},
            {CoreProtocol.CONTROL_CORNER_STEP, CoreProtocol.KEY_VALUE, "up", CoreProtocol.KEY_STEPS, 1},
            {CoreProtocol.CONTROL_CORNER_STEP, CoreProtocol.KEY_ID, "top_left", CoreProtocol.KEY_STEPS, 1},
            {CoreProtocol.CONTROL_CORNER_STEP, CoreProtocol.KEY_ID, "top_left", CoreProtocol.KEY_VALUE, "up"},
        };
        for (Object[] b : bad) {
            assertWithMessage(Arrays.toString(b)).that(order((String) b[0], Arrays.copyOfRange(b, 1, b.length))).isEqualTo(CoreProtocol.ERR_BAD_ARGS);
        }
        assertThat(engine.asked).isEmpty();
    }

    /** What cannot be read now is left out, or 0 for the volume; it is never guessed. */
    @Test void whatTheProjectorSaysOfItself() {
        assertThat(facts(CoreProtocol.CONTROL_VOLUME)).containsExactly(CoreProtocol.KEY_MAX, 15, CoreProtocol.KEY_VALUE, 7);
        engine.muted = false;
        assertThat(facts(CoreProtocol.CONTROL_VOLUME)).containsEntry(CoreProtocol.KEY_ON, false);
        for (int[] none : new int[][] {null, {}, {15}}) {
            engine.volume = none;
            assertThat(facts(CoreProtocol.CONTROL_VOLUME)).containsAtLeast(CoreProtocol.KEY_MAX, 0, CoreProtocol.KEY_VALUE, 0);
        }
        assertThat(facts(CoreProtocol.CONTROL_AWAKE)).containsExactly(CoreProtocol.KEY_ON, true);
        engine.awake = false;
        assertThat(facts(CoreProtocol.CONTROL_AWAKE)).containsExactly(CoreProtocol.KEY_ON, false);
        assertThat(facts(CoreProtocol.CONTROL_PICTURE_OFF)).isEmpty();
        engine.pictureOff = true;
        assertThat(facts(CoreProtocol.CONTROL_PICTURE_OFF)).containsExactly(CoreProtocol.KEY_ON, true);
        assertThat(facts(CoreProtocol.CONTROL_INPUT)).containsExactly(CoreProtocol.KEY_VALUE, "hdmi1");
        engine.input = null;
        assertThat(facts(CoreProtocol.CONTROL_INPUT)).isEmpty();
        assertThat((String[]) facts(CoreProtocol.CONTROL_INPUTS).get(CoreProtocol.KEY_IDS)).asList().containsExactly("home", "hdmi1").inOrder();
        engine.inputs = null;
        assertThat((String[]) facts(CoreProtocol.CONTROL_INPUTS).get(CoreProtocol.KEY_IDS)).isEmpty();
    }

    /** Each order reaches the engine once, and how it ended is the answer, a refusal with its reason. */
    @Test void ordersAndHowTheyEnd() {
        Object[][] orders = {
            {"standby", CoreProtocol.CONTROL_STANDBY}, {"picture off true", CoreProtocol.CONTROL_PICTURE_OFF_SET, CoreProtocol.KEY_ON, true},
            {"input hdmi2", CoreProtocol.CONTROL_INPUT_SET, CoreProtocol.KEY_VALUE, "hdmi2"}, {"autofocus", CoreProtocol.CONTROL_AUTOFOCUS},
            {"lens focus near 3", CoreProtocol.CONTROL_LENS_STEP, CoreProtocol.KEY_ID, "focus", CoreProtocol.KEY_VALUE, "near", CoreProtocol.KEY_STEPS, 3},
            {"corner top_left up 5", CoreProtocol.CONTROL_CORNER_STEP, CoreProtocol.KEY_ID, "top_left", CoreProtocol.KEY_VALUE, "up", CoreProtocol.KEY_STEPS, 5},
            {"recall 4", CoreProtocol.CONTROL_LENS_RECALL, CoreProtocol.KEY_SLOT, 4},
        };
        for (Object[] o : orders) {
            engine.asked.clear();
            Object[] args = Arrays.copyOfRange(o, 2, o.length);
            engine.end = Projector.Outcome.DONE;
            assertThat(order((String) o[1], args)).isEqualTo("ok");
            engine.end = Projector.Outcome.refused("lens_moving");
            Map<String, Object> r = ask(APP, (String) o[1], args);
            assertThat(r.get(CoreProtocol.KEY_ERROR)).isEqualTo(CoreProtocol.ERR_REFUSED);
            assertThat(r.get(CoreProtocol.KEY_REASON)).isEqualTo("lens_moving");
            assertThat(engine.asked).containsExactly(o[0], o[0]);
        }
    }

    @Test void aNoticeWithAndWithoutItsText() {
        assertThat(order(CoreProtocol.CONTROL_NOTICE, CoreProtocol.KEY_ID, Projector.NOTICE_PAIR_CODE, CoreProtocol.KEY_VALUE, "123456")).isEqualTo("ok");
        assertThat(order(CoreProtocol.CONTROL_NOTICE, CoreProtocol.KEY_ID, Projector.NOTICE_PAIRED)).isEqualTo("ok");
        assertThat(engine.asked).containsExactly("notice pair_code 123456", "notice paired null").inOrder();
    }

    /** No lens memory, one that cannot be read now, and one with its positions are three answers. */
    @Test void theLensMemory() {
        assertThat(facts(CoreProtocol.CONTROL_LENS_MEMORY)).containsExactly(CoreProtocol.KEY_ON, false);
        engine.hasMemory = true;
        assertThat(facts(CoreProtocol.CONTROL_LENS_MEMORY)).containsExactly(CoreProtocol.KEY_ON, true);
        engine.memory = new Projector.LensMemory(Arrays.asList(new Projector.LensSlot(3, "Cinema"), new Projector.LensSlot(8, null)), 8, true);
        Map<String, Object> r = facts(CoreProtocol.CONTROL_LENS_MEMORY);
        assertThat((int[]) r.get(CoreProtocol.KEY_SLOTS)).isEqualTo(new int[] {3, 8});
        assertThat((String[]) r.get(CoreProtocol.KEY_NAMES)).asList().containsExactly("Cinema", "").inOrder();
        assertThat(r).containsAtLeast(CoreProtocol.KEY_ON, true, CoreProtocol.KEY_CURRENT, 8, CoreProtocol.KEY_MOVING, true);
    }

    /** No manual keystone, corners that cannot be read now, and the corners are three answers. Whether they are there is asked without a read. */
    @Test void theFourCorners() {
        assertThat(facts(CoreProtocol.CONTROL_CORNERS)).containsExactly(CoreProtocol.KEY_ON, false);
        assertThat(facts(CoreProtocol.CONTROL_CORNERS, CoreProtocol.KEY_POINTS, true)).containsExactly(CoreProtocol.KEY_ON, false);
        engine.hasCorners = true;
        assertThat(facts(CoreProtocol.CONTROL_CORNERS)).containsExactly(CoreProtocol.KEY_ON, true);
        assertThat(engine.asked).isEmpty();
        assertThat(facts(CoreProtocol.CONTROL_CORNERS, CoreProtocol.KEY_POINTS, true)).containsExactly(CoreProtocol.KEY_ON, true);
        engine.corners = new Projector.Corners(1920, 1080, new int[] {1, 3, 5, 7}, new int[] {2, 4, 6, 8});
        Map<String, Object> r = facts(CoreProtocol.CONTROL_CORNERS, CoreProtocol.KEY_POINTS, true);
        assertThat((int[]) r.remove(CoreProtocol.KEY_POINTS)).isEqualTo(new int[] {1, 2, 3, 4, 5, 6, 7, 8});
        assertThat(r).containsExactly(CoreProtocol.KEY_ON, true, CoreProtocol.KEY_WIDTH, 1920, CoreProtocol.KEY_HEIGHT, 1080);
    }

    @Test void theLensMotors() {
        assertThat(facts(CoreProtocol.CONTROL_LENS_BUSY)).isEmpty();
        engine.busy = "keystone";
        assertThat(facts(CoreProtocol.CONTROL_LENS_BUSY)).containsExactly(CoreProtocol.KEY_REASON, "keystone");
        assertThat((String[]) facts(CoreProtocol.CONTROL_LENS_MOTORS).get(CoreProtocol.KEY_NAMES)).asList().containsExactly("focus", "shift").inOrder();
    }
}
