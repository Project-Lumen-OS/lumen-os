// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import static com.google.common.truth.Truth.assertThat;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.lumen.moduleapi.CoreProtocol;
import org.lumen.moduleapi.ModuleLink;

/**
 * Capability "stereo" (Core API 6, StereoCap) through CoreCalls as a module sees it: the modes of the unit, a set with
 * the stock refusal passed on, the holder and the kill switch (only the mode the module set goes off; the user's own
 * change is never touched), the read limit, the receiver's limit, the events, and no verbs where the unit has no 3D.
 */
final class StereoCapTest {
    /** A family's 3D path: a stock menu row with its options, a refusal while no video plays, its read-back. */
    static final class Unit implements StereoCap.Unit {
        List<String> modes = Arrays.asList("sbs", "tb", "frame_packing");
        String mode = "off";
        boolean video = true;
        int reads, writes;
        boolean readBreaks;
        /** What the vendor does while it gets a mode. */
        Runnable onWrite = () -> { };
        final List<String> sent = new ArrayList<>();
        /** set: a write counts {@code writeInside} down and waits for {@code writeRelease} (the menu engine is busy) */
        volatile CountDownLatch writeInside, writeRelease;

        @Override public List<String> modes() { return modes; }

        @Override public String read() {
            reads++;
            if (readBreaks) throw new IllegalStateException("vendor");
            return mode;
        }

        @Override public String write(String m) throws Exception {
            writes++;
            onWrite.run();
            CountDownLatch in = writeInside;
            if (in != null) {
                in.countDown();
                if (!writeRelease.await(120, TimeUnit.SECONDS)) throw new IllegalStateException("never released");
            }
            if (!"off".equals(m) && !video) return "lumen_m_3d_no_video";
            sent.add(m);
            mode = m;
            return null;
        }

        @Override public long readMs() { return 5_000; }
    }

    static final class Rx implements StereoCap.Receiver {
        int reads;
        StereoCap.Reading next = new StereoCap.Reading(1, 1920, 2205, false, 0);
        /** set: a read counts {@code readInside} down and waits for {@code readRelease} (the receiver bridge is slow) */
        volatile CountDownLatch readInside, readRelease;

        @Override public StereoCap.Reading read() throws Exception {
            reads++;
            CountDownLatch in = readInside;
            if (in != null) {
                in.countDown();
                if (!readRelease.await(120, TimeUnit.SECONDS)) throw new IllegalStateException("never released");
            }
            return next;
        }

        @Override public long minMs() { return 1_000; }

        @Override public boolean periodic() { return true; }
    }

    static final CoreCalls.Caller A = new CoreCalls.Caller(true, false, "a", 10001, "org.lumen.module.a"),
            B = new CoreCalls.Caller(true, false, "b", 10002, "org.lumen.module.b");

    long now;
    Unit unit;
    Rx rx;
    CoreEvents events;
    StereoCap cap;
    CoreCalls core;

    @BeforeEach void setUp() {
        now = 100_000;
        unit = new Unit();
        rx = new Rx();
        events = new CoreEvents();
        cap = new StereoCap(unit, rx, events, () -> now);
        Map<String, CoreCalls.Capability> caps = new HashMap<>();
        caps.put(CoreProtocol.CAP_STEREO, cap);
        core = new CoreCalls(() -> null, () -> "", () -> 0L, caps);
        core.eventSeq(events::seq);
    }

    Map<String, Object> call(CoreCalls.Caller who, String verb, String value) {
        Map<String, Object> a = new HashMap<>();
        if (value != null) a.put(CoreProtocol.KEY_VALUE, value);
        return core.call(who, CoreProtocol.CAP_STEREO + "." + verb, a);
    }

    @Test void infoNamesTheModesAndTheModeNow() {
        Map<String, Object> r = call(A, "info", null);
        assertThat((String[]) r.get(CoreProtocol.KEY_OPTIONS)).asList().containsExactly("sbs", "tb", "frame_packing").inOrder();
        assertThat(r.get(CoreProtocol.KEY_VALUE)).isEqualTo("off");
        assertThat(r.get(CoreProtocol.KEY_HELD)).isEqualTo(false);
        assertThat(cap.limits()).containsEntry("modes", "sbs,tb,frame_packing");
        assertThat(cap.limits()).containsEntry("receiver_ms", "1000");
        assertThat(Arrays.asList(cap.verbs())).containsExactly("info", "set", "back", "receiver");
    }

    @Test void aSetIsHeldAndGoesOffWithTheModule() {
        Map<String, Object> r = call(A, "set", "tb");
        assertThat(r.get(CoreProtocol.KEY_OK)).isEqualTo(true);
        assertThat(r.get(CoreProtocol.KEY_HELD)).isEqualTo(true);
        assertThat(call(B, "info", null).get(CoreProtocol.KEY_BUSY)).isEqualTo(true);
        core.clientGone(A);
        assertThat(unit.mode).isEqualTo("off");
        assertThat(unit.sent).containsExactly("tb", "off").inOrder();
    }

    @Test void backGivesTheModuleModeBackOnlyToItsHolder() {
        call(A, "set", "sbs");
        call(B, "back", null);
        assertThat(unit.mode).isEqualTo("sbs");                               // B holds nothing
        call(A, "back", null);
        assertThat(unit.mode).isEqualTo("off");
    }

    @Test void theUsersOwnChangeIsNeverTouched() {
        call(A, "set", "sbs");
        unit.mode = "tb";                                                      // the user's menu row
        cap.changed("tb");
        core.clientGone(A);
        assertThat(unit.mode).isEqualTo("tb");
        assertThat(unit.sent).containsExactly("sbs");
    }

    @Test void aModeTheVendorChangedIsNotGivenBackEither() {
        call(A, "set", "sbs");
        unit.mode = "off";                                                     // the vendor ended it (no Core write)
        unit.mode = "tb";
        call(A, "back", null);
        assertThat(unit.sent).containsExactly("sbs");
        assertThat(unit.mode).isEqualTo("tb");
    }

    @Test void theLastModuleToSetHoldsIt() {
        call(A, "set", "sbs");
        call(B, "set", "tb");
        core.clientGone(A);                                                    // A no longer holds anything
        assertThat(unit.mode).isEqualTo("tb");
        core.clientGone(B);
        assertThat(unit.mode).isEqualTo("off");
    }

    @Test void theStockRefusalComesThrough() {
        unit.video = false;
        Map<String, Object> r = call(A, "set", "sbs");
        assertThat(r.get(CoreProtocol.KEY_REFUSED)).isEqualTo(true);
        assertThat(r.get(CoreProtocol.KEY_REASON)).isEqualTo("lumen_m_3d_no_video");
        assertThat(cap.held()).isNull();
    }

    @Test void onlyTheUnitsModesOrOff() {
        Map<String, Object> r = call(A, "set", "sbs_2d");
        assertThat(r.get(CoreProtocol.KEY_REASON)).isEqualTo(CoreProtocol.STEREO_NOT_A_MODE);
        assertThat(call(A, "set", null).get(CoreProtocol.KEY_REASON)).isEqualTo(CoreProtocol.STEREO_NOT_A_MODE);
        assertThat(unit.writes).isEqualTo(0);
    }

    @Test void theModeIsReadAtMostOncePerItsLimit() {
        call(A, "info", null);
        int first = unit.reads;
        now += 1_000;
        call(A, "info", null);
        assertThat(unit.reads).isEqualTo(first);
        now += 5_000;
        call(A, "info", null);
        assertThat(unit.reads).isEqualTo(first + 1);
    }

    @Test void everyChangeIsAnEvent() {
        ModuleLink l = new ModuleLink((op, a) -> core.call(A, op, a));
        Map<String, CoreCalls.Capability> caps = new HashMap<>();
        caps.put(CoreProtocol.CAP_STEREO, cap);
        caps.put(CoreProtocol.CAP_EVENTS, events);
        core = new CoreCalls(() -> null, () -> "", () -> 0L, caps);
        core.eventSeq(events::seq);
        l.call("info");
        call(A, "set", "frame_packing");
        cap.changed("off");
        l.call("info");                                                        // its answer carries the newest event
        List<String> seen = new ArrayList<>();
        for (String[] e : l.events()) seen.add(e[0] + "=" + e[1]);
        assertThat(seen).containsExactly("stereo=frame_packing", "stereo=off").inOrder();
    }

    @Test void theReceiverIsReadAtMostOncePerItsLimit() {
        Map<String, Object> r = call(A, "receiver", null);
        assertThat(r.get(CoreProtocol.KEY_STRUCTURE)).isEqualTo(0);
        assertThat(r.get(CoreProtocol.KEY_HEIGHT)).isEqualTo(2205);
        assertThat(r.get(CoreProtocol.KEY_PORT)).isEqualTo(1);
        rx.next = null;
        now += 500;
        assertThat(call(A, "receiver", null).get(CoreProtocol.KEY_HEIGHT)).isEqualTo(2205);    // the last reading
        assertThat(rx.reads).isEqualTo(1);
        now += 1_000;
        assertThat(call(A, "receiver", null).get(CoreProtocol.KEY_REASON)).isEqualTo(CoreProtocol.STEREO_NO_SIGNAL);
    }

    @Test void noThreeDNoVerbs() {
        unit.modes = new ArrayList<>();
        assertThat(cap.verbs()).isEmpty();
        assertThat(cap.limits()).isEmpty();
        assertThat(call(A, "info", null).get(CoreProtocol.KEY_ERROR)).isEqualTo(CoreProtocol.ERR_UNKNOWN_OP);
    }

    @Test void noReceiverWithoutTheBridge() {
        StereoCap c = new StereoCap(unit, null, events, () -> now);
        assertThat(Arrays.asList(c.verbs())).doesNotContain("receiver");
        assertThat(c.limits()).doesNotContainKey("receiver_ms");
    }

    /** The pattern of a user report's ANR (hdmi_audio): nothing the main or a HAL thread calls waits for a receiver read. */
    @Test void nothingWaitsForAReceiverRead() throws Exception {
        rx.readInside = new CountDownLatch(1);
        rx.readRelease = new CountDownLatch(1);
        call(A, "set", "sbs");
        Map<String, Runnable> main = MainThreadWaits.actions();
        main.put("the unit's change", () -> cap.changed("sbs"));
        main.put("the kill switch of another module", () -> core.clientGone(B));
        main.put("info", () -> call(B, "info", null));
        main.put("set of another module", () -> call(B, "set", "tb"));
        main.put("back of the former holder", () -> call(A, "back", null));
        main.put("limits", cap::limits);
        main.put("held", cap::held);
        List<String> found = MainThreadWaits.check(() -> call(A, "receiver", null), rx.readInside, rx.readRelease, main);
        assertThat(found).isEmpty();
        assertThat(unit.mode).isEqualTo("tb");
        assertThat(cap.held()).isEqualTo("tb");
    }

    /** While a module's set waits for the unit, the unit's change, the kill switch and a fresh info answer at once. */
    @Test void nothingWaitsForAModeWriteAndAModuleGoneMeanwhileGivesItsModeBack() throws Exception {
        List<Runnable> worker = Collections.synchronizedList(new ArrayList<>());
        StereoCap c = new StereoCap(unit, rx, events, () -> now, worker::add);
        Map<String, CoreCalls.Capability> caps = new HashMap<>();
        caps.put(CoreProtocol.CAP_STEREO, c);
        CoreCalls k = new CoreCalls(() -> null, () -> "", () -> 0L, caps);
        k.call(B, "stereo.info", new HashMap<>());                          // read now: a fresh info needs no unit call
        unit.writeInside = new CountDownLatch(1);
        unit.writeRelease = new CountDownLatch(1);
        Map<String, Object> sbs = new HashMap<>(Map.of(CoreProtocol.KEY_VALUE, "sbs"));
        Map<String, Runnable> main = MainThreadWaits.actions();
        main.put("the unit's change", () -> c.changed("off"));
        main.put("the kill switch of the module that sets", () -> k.clientGone(A));
        main.put("the kill switch of another module", () -> k.clientGone(B));
        main.put("info", () -> k.call(B, "stereo.info", new HashMap<>()));
        main.put("receiver", () -> k.call(B, "stereo.receiver", new HashMap<>()));
        main.put("held", c::held);
        List<String> found = MainThreadWaits.check(() -> k.call(A, "stereo.set", sbs), unit.writeInside, unit.writeRelease, main);
        assertThat(found).isEmpty();
        assertThat(c.held()).isEqualTo("sbs");                               // the set went through
        assertThat(worker).hasSize(2);                                       // A's kill switch, and the end of A's call that outlived it: queued, never run here
        unit.writeInside = null;
        for (Runnable undo : worker) undo.run();                             // the second one finds nothing
        assertThat(unit.mode).isEqualTo("off");
        assertThat(unit.sent).containsExactly("sbs", "off").inOrder();
        assertThat(c.held()).isNull();
        worker.clear();
        k.clientGone(A);
        assertThat(worker).isEmpty();                                        // nothing of A's left
    }

    /** The memory that outlives Core until the next boot. */
    private static final class Kept implements StereoCap.Mark {
        String mode = "";

        @Override public String get() { return mode; }

        @Override public void set(String mode) { this.mode = mode; }
    }

    /** Core dies while a module holds a mode, and the next one knows no holder: the 3D would stay over a flat picture, because Auto 3D takes it for the user's. */
    @Test void a3dModeThatADeadCoreHasLeftGoesOff() throws Exception {
        Kept kept = new Kept();
        List<String> all = new ArrayList<>();
        for (String[] c : new String[][] {{"tb", "tb"}, {"off", "off"}, {"sbs", "sbs"}}) {
            unit.mode = "off";
            StereoCap before = new StereoCap(unit, null, events, () -> now, Runnable::run, kept);
            before.call("set", tb(), A);
            assertThat(kept.mode).isEqualTo("tb");
            unit.mode = c[0];                                              // what shows when the next Core starts
            StereoCap next = new StereoCap(unit, null, events, () -> now, Runnable::run, kept);
            next.call("info", null, B);                                    // somebody looks before Core comes to it
            assertThat(next.left()).isTrue();
            all.add(c[0] + " " + unit.mode);
            assertThat(next.call("info", null, B)).containsEntry(CoreProtocol.KEY_VALUE, unit.mode);      // and Core knows it without another look
            assertThat(kept.mode).isEmpty();
        }
        assertThat(all).containsExactly("tb off", "off off", "sbs sbs").inOrder();      // sbs is the choice of the user
    }

    private static Map<String, Object> tb() { return new HashMap<>(Map.of(CoreProtocol.KEY_VALUE, "tb")); }

    /** The module is back first and has set its mode again: it stays. And a projector that says nothing yet is asked again. */
    @Test void a3dModeThatIsHeldAgainStays() throws Exception {
        Kept kept = new Kept();
        new StereoCap(unit, null, events, () -> now, Runnable::run, kept).call("set", tb(), A);
        StereoCap next = new StereoCap(unit, null, events, () -> now, Runnable::run, kept);
        unit.mode = null;
        assertThat(next.left()).isFalse();
        assertThat(kept.mode).isEqualTo("tb");
        unit.readBreaks = true;
        assertThat(next.left()).isFalse();
        assertThat(kept.mode).isEqualTo("tb");
        unit.readBreaks = false;
        unit.mode = "tb";
        next.call("set", tb(), A);
        assertThat(next.left()).isTrue();
        assertThat(unit.mode).isEqualTo("tb");
        next.clientGone(A);
        assertThat(unit.mode).isEqualTo("off");
        assertThat(kept.mode).isEmpty();
    }

    /** Core may die while the vendor switches, so the mark is there before the mode. An off needs none. */
    @Test void theMarkComesBeforeTheMode() throws Exception {
        Kept kept = new Kept();
        List<String> marks = new ArrayList<>();
        unit.onWrite = () -> marks.add(kept.mode);
        StereoCap c = new StereoCap(unit, null, events, () -> now, Runnable::run, kept);
        c.call("set", new HashMap<>(Map.of(CoreProtocol.KEY_VALUE, "off")), A);
        c.call("set", tb(), A);
        assertThat(marks).containsExactly("", "tb").inOrder();
    }

    /** A mode that the projector refuses is held by nobody. */
    @Test void aRefusedModeLeavesNoMark() throws Exception {
        Kept kept = new Kept();
        StereoCap c = new StereoCap(unit, null, events, () -> now, Runnable::run, kept);
        unit.video = false;
        c.call("set", tb(), A);
        assertThat(kept.mode).isEmpty();
    }

    private List<String> events() {
        Map<String, Object> r = events.call("poll", new HashMap<>(), A);
        List<String> out = new ArrayList<>();
        for (String v : (String[]) r.get(CoreProtocol.KEY_VALUES)) out.add(v);
        return out;
    }

    /** The mode a module set is known without another question to the vendor, and told once. */
    @Test void aSetIsToldAtOnceAndOnce() {
        call(A, "info", null);
        int reads = unit.reads;
        assertThat(call(A, "set", "sbs").get(CoreProtocol.KEY_VALUE)).isEqualTo("sbs");
        call(A, "set", "sbs");
        assertThat(events()).containsExactly("off", "sbs").inOrder();
        assertThat(unit.reads).isEqualTo(reads);
        now += unit.readMs();                                                  // its time is over, to the millisecond
        call(A, "info", null);
        assertThat(unit.reads).isEqualTo(reads + 1);
    }

    @Test void backAnswersWithTheModeAfterIt() {
        call(A, "set", "sbs");
        Map<String, Object> r = call(A, "back", null);
        assertThat(r).containsAtLeast(CoreProtocol.KEY_VALUE, "off", CoreProtocol.KEY_HELD, false, CoreProtocol.KEY_BUSY, false);
        assertThat(events()).containsExactly("sbs", "off").inOrder();
        call(A, "set", "sbs");
        unit.mode = "tb";                                                      // the vendor's own change, that nobody told
        assertThat(call(A, "back", null).get(CoreProtocol.KEY_VALUE)).isEqualTo("tb");
        assertThat(events()).containsExactly("sbs", "off", "sbs", "tb").inOrder();
    }

    /** The vendor refuses the off, or is dead: what is on screen is still the module's mode, and nobody is told otherwise. */
    @Test void aVendorThatDoesNotSwitchOff() {
        StereoCap.Unit stuck = new StereoCap.Unit() {
            @Override public List<String> modes() { return unit.modes; }

            @Override public String read() {
                if (!unit.video) throw new IllegalStateException("no answer");
                return unit.mode;
            }

            @Override public String write(String m) throws Exception {
                if (!"off".equals(m)) return unit.write(m);
                if (!unit.video) throw new IllegalStateException("no answer");
                return CoreProtocol.STEREO_VENDOR;
            }

            @Override public long readMs() { return 5_000; }
        };
        for (boolean answers : new boolean[] {true, false}) {
            events = new CoreEvents();
            unit.video = true;
            StereoCap c = new StereoCap(stuck, rx, events, () -> now);
            core = new CoreCalls(() -> null, () -> "", () -> 0L, new HashMap<>(Map.of(CoreProtocol.CAP_STEREO, c)));
            call(A, "set", "sbs");
            unit.video = answers;
            assertThat(call(A, "back", null)).containsAtLeast(CoreProtocol.KEY_VALUE, "sbs", CoreProtocol.KEY_HELD, false);
            assertThat(events()).containsExactly("sbs");
            assertThat(call(A, "set", "off").get(CoreProtocol.KEY_REASON)).isEqualTo(CoreProtocol.STEREO_VENDOR);
        }
    }

    /** The unit reports its own changes to Core from its start on, and a mode the user picks is no module's any more. */
    @Test void theUnitsOwnChangesReachTheModules() {
        List<java.util.function.Consumer<String>> told = new ArrayList<>();
        StereoCap.Unit speaking = new StereoCap.Unit() {
            @Override public List<String> modes() { return unit.modes; }

            @Override public String read() { return unit.read(); }

            @Override public String write(String m) throws Exception { return unit.write(m); }

            @Override public long readMs() { return unit.readMs(); }

            @Override public void listen(java.util.function.Consumer<String> changed) { told.add(changed); }
        };
        cap = new StereoCap(speaking, rx, events, () -> now);
        core = new CoreCalls(() -> null, () -> "", () -> 0L, new HashMap<>(Map.of(CoreProtocol.CAP_STEREO, cap)));
        call(A, "set", "sbs");
        assertThat(told).hasSize(1);
        told.get(0).accept("tb");
        assertThat(events()).containsExactly("sbs", "tb").inOrder();
        assertThat(call(A, "info", null)).containsAtLeast(CoreProtocol.KEY_VALUE, "tb", CoreProtocol.KEY_HELD, false);
        assertThat(cap.held()).isNull();
        told.get(0).accept(null);                                              // no answer is no change
        assertThat(events()).hasSize(2);
    }

    /**
     * Whoever switches 3D off ends the hold of the module before it. Else the user who then picks the same mode in the menu would
     * lose it when that module ends.
     */
    @Test void anOffOfAnotherModuleEndsTheHold() {
        call(A, "set", "sbs");
        assertThat(call(B, "set", "off")).containsAtLeast(CoreProtocol.KEY_HELD, false, CoreProtocol.KEY_BUSY, false);
        assertThat(cap.held()).isNull();
        unit.mode = "sbs";                                                     // the user's menu row
        cap.changed("sbs");
        core.clientGone(A);
        assertThat(unit.mode).isEqualTo("sbs");
        assertThat(unit.sent).containsExactly("sbs", "off").inOrder();
        call(A, "set", "tb");
        assertThat(call(A, "set", "off").get(CoreProtocol.KEY_HELD)).isEqualTo(false);      // and its own off as well
    }

    @Test void theReceiverIsReadAgainWhenItsTimeIsOver() {
        call(A, "receiver", null);
        now += 999;
        call(A, "receiver", null);
        assertThat(rx.reads).isEqualTo(1);
        now += 1;
        call(A, "receiver", null);
        assertThat(rx.reads).isEqualTo(2);
        assertThat(call(A, "nope", null).get(CoreProtocol.KEY_ERROR)).isEqualTo(CoreProtocol.ERR_UNKNOWN_OP);
    }
}
