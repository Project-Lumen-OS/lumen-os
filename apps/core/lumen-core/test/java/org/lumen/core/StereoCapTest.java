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
        final List<String> sent = new ArrayList<>();
        /** set: a write counts {@code writeInside} down and waits for {@code writeRelease} (the menu engine is busy) */
        volatile CountDownLatch writeInside, writeRelease;

        @Override public List<String> modes() { return modes; }

        @Override public String read() {
            reads++;
            return mode;
        }

        @Override public String write(String m) throws Exception {
            writes++;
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
        assertThat(worker).hasSize(1);                                       // A's kill switch: queued, never run here
        unit.writeInside = null;
        worker.get(0).run();
        assertThat(unit.mode).isEqualTo("off");
        assertThat(unit.sent).containsExactly("sbs", "off").inOrder();
        assertThat(c.held()).isNull();
        worker.clear();
        k.clientGone(A);
        assertThat(worker).isEmpty();                                        // nothing of A's left
    }
}
