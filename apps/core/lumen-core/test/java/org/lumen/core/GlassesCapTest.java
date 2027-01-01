// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.Executor;

import org.junit.jupiter.api.Test;
import org.lumen.moduleapi.CorePort;
import org.lumen.moduleapi.CoreProtocol;

/**
 * The Bluetooth 3D glasses over an engine that the test plays. Each time the place is taken or given back the remote is gone for some seconds, so the faults are: a place that goes back and comes again
 * without need, one that stays without its module, a broadcast into a dark room, and a failure that nobody can get out of.
 */
final class GlassesCapTest {
    static final CoreCalls.Caller A = CoreApiTest.A, B = CoreApiTest.B;
    private static final String READY = "ready", ON = "on";

    /** The engine as its contract says: the same wish changes nothing, a failure stays one until nothing is wanted, and everything else works at once. */
    static final class Engine implements GlassesCap.Unit {
        /** What was wanted, in order, without what was wanted already: "-", "ready" or "on", with the numbers that are not the first ones. */
        final List<String> wanted = new ArrayList<>();
        GlassesCap.Wish wish = GlassesCap.Wish.NOTHING;
        GlassesCap.Look look = GlassesCap.Look.OFF;
        /** What becomes of each try. */
        GlassesCap.Look fails;
        boolean awake = true, leaves;

        @Override public void want(GlassesCap.Wish now) {
            boolean failed = look.state().equals("failed") || look.state().equals("other_firmware");
            if (now.equals(wish) && !(failed && !now.place())) return;
            wish = now;
            wanted.add(now.place() ? (now.broadcast() ? ON : READY) + (now.swap() ? " swapped" : "") + (now.guardUs() == 1200 ? "" : " guard " + now.guardUs())
                    + (now.trimUs() == 0 ? "" : " trim " + now.trimUs()) : "-");
            if (!now.place()) look = GlassesCap.Look.OFF;
            else if (!failed) look = fails != null ? fails : new GlassesCap.Look(now.broadcast() ? ON : READY, null);
        }

        @Override public GlassesCap.Look look() { return look; }

        @Override public boolean awake() { return awake; }

        @Override public boolean leaves() { return leaves; }

        List<String> news() {
            List<String> out = List.copyOf(wanted);
            wanted.clear();
            return out;
        }
    }

    private final Engine engine = new Engine();
    private final List<String> events = new ArrayList<>();
    private long now;
    private final TreeMap<Long, List<Runnable>> later = new TreeMap<>();
    private final Map<String, CoreCalls.Capability> caps = new LinkedHashMap<>();
    private final CoreCalls core = new CoreCalls(() -> null, () -> "", () -> 0L, caps);
    private final CoreApiTest.Deaths deaths = new CoreApiTest.Deaths();
    private final GlassesCap cap = new GlassesCap(engine, (name, value) -> events.add(name + "=" + value),
            (job, afterMs) -> later.computeIfAbsent(now + afterMs, t -> new ArrayList<>()).add(job));

    GlassesCapTest() {
        caps.put(CoreProtocol.CAP_SESSION, new CoreSessions(deaths, core::clientGone));
        caps.put(CoreProtocol.CAP_GLASSES, cap);
    }

    private void pass(long ms) {
        long end = now + ms;
        while (!later.isEmpty() && later.firstKey() <= end) {
            Map.Entry<Long, List<Runnable>> due = later.pollFirstEntry();
            now = Math.max(now, due.getKey());
            due.getValue().forEach(Runnable::run);
        }
        now = end;
    }

    private Map<String, Object> ask(CoreCalls.Caller who, String op, Object... args) {
        Map<String, Object> a = new LinkedHashMap<>();
        for (int k = 0; k < args.length; k += 2) a.put((String) args[k], args[k + 1]);
        return core.call(who, op, a);
    }

    private void open(CoreCalls.Caller who) { ask(who, "session.open", CoreProtocol.KEY_TOKEN, who.pkg); }

    private Map<String, Object> info(CoreCalls.Caller who) { return ask(who, "glasses.info"); }

    /** {@code who} gets {@code value}, with more of the keys behind it. */
    private Map<String, Object> takes(CoreCalls.Caller who, String value, Object... more) {
        Map<String, Object> r = core.call(who, "glasses.set", CorePort.args(CoreProtocol.KEY_VALUE, value, more));
        assertWithMessage(value).that(r).containsAtLeast(CoreProtocol.KEY_OK, true, CoreProtocol.KEY_VALUE, value, CoreProtocol.KEY_HELD, true, CoreProtocol.KEY_BUSY, false);
        assertWithMessage(value).that(r).doesNotContainKey(CoreProtocol.KEY_REFUSED);
        return r;
    }

    private void refuses(CoreCalls.Caller who, String why, Object... args) {
        assertThat(ask(who, "glasses.set", args)).containsAtLeast(CoreProtocol.KEY_OK, true, CoreProtocol.KEY_REFUSED, true, CoreProtocol.KEY_REASON, why);
        assertWithMessage("a refusal changes nothing").that(engine.news()).isEmpty();
    }

    /** As on the projector: the family hears of the sleep first, and the end of the run comes behind it. */
    private void sleeps(CoreCalls.Caller who) {
        engine.awake = false;
        cap.asleep();
        ask(who, "session.close");
    }

    // ------------------------------------------------------------------ what can be asked

    @Test void whatItOffers() {
        assertThat(cap.verbs()).asList().containsExactly("info", "set", "back").inOrder();
        assertThat(cap.limits()).containsExactly("guard_min_us", "500", "guard_max_us", "3000", "trim_max_us", "2000");
        assertThat(ask(A, "glasses.send")).containsEntry(CoreProtocol.KEY_ERROR, CoreProtocol.ERR_UNKNOWN_OP);
        Map<String, Object> r = info(A);
        assertThat(r).containsAtLeast(CoreProtocol.KEY_STATE, "off", CoreProtocol.KEY_HELD, false, CoreProtocol.KEY_BUSY, false);
        for (String key : new String[] {"reason", "value", "swap_eyes", "guard_us", "trim_us"}) assertThat(r).doesNotContainKey(key);
        assertThat(engine.wanted).isEmpty();
    }

    @Test void theBroadcastStartsAndStopsInThePlaceThatIsTaken() {
        assertThat(takes(A, READY)).containsAtLeast(CoreProtocol.KEY_STATE, "ready", CoreProtocol.KEY_SWAP_EYES, false, CoreProtocol.KEY_GUARD_US, 1200, CoreProtocol.KEY_TRIM_US, 0);
        assertThat(takes(A, ON)).containsEntry(CoreProtocol.KEY_STATE, "on");
        takes(A, ON);
        takes(A, READY);
        assertThat(engine.news()).containsExactly("ready", "on", "ready").inOrder();
        assertThat(info(A)).containsAtLeast(CoreProtocol.KEY_HELD, true, CoreProtocol.KEY_VALUE, "ready");
    }

    /** A number that is left out, or is none, stays as this module had it. */
    @Test void eachNumberStaysUntilItIsNamed() {
        takes(A, ON, CoreProtocol.KEY_SWAP_EYES, true, CoreProtocol.KEY_TRIM_US, -2000);
        takes(A, ON, CoreProtocol.KEY_GUARD_US, 500);
        takes(A, ON, CoreProtocol.KEY_GUARD_US, "3000", CoreProtocol.KEY_TRIM_US, true, CoreProtocol.KEY_SWAP_EYES, 0);
        assertThat(engine.news()).containsExactly("on swapped trim -2000", "on swapped guard 500 trim -2000").inOrder();
        Map<String, Object> r = takes(A, READY, CoreProtocol.KEY_SWAP_EYES, false, CoreProtocol.KEY_GUARD_US, 3000, CoreProtocol.KEY_TRIM_US, 2000);
        assertThat(r).containsAtLeast(CoreProtocol.KEY_SWAP_EYES, false, CoreProtocol.KEY_GUARD_US, 3000, CoreProtocol.KEY_TRIM_US, 2000);
        assertThat(engine.news()).containsExactly("ready guard 3000 trim 2000");
    }

    @Test void whatIsNoValueOrBeyondTheLimits() {
        for (String wrong : new String[] {"off", "starting", "", null}) refuses(A, "value", CoreProtocol.KEY_VALUE, wrong);
        refuses(A, "value");
        for (int guard : new int[] {499, 3001, 0, -1200}) refuses(A, "value", CoreProtocol.KEY_VALUE, ON, CoreProtocol.KEY_GUARD_US, guard);
        for (int trim : new int[] {-2001, 2001, Integer.MIN_VALUE, Integer.MAX_VALUE}) refuses(A, "value", CoreProtocol.KEY_VALUE, ON, CoreProtocol.KEY_TRIM_US, trim);
        assertThat(info(A)).containsEntry(CoreProtocol.KEY_HELD, false);
        takes(A, ON, CoreProtocol.KEY_TRIM_US, 500);
        engine.news();
        refuses(A, "value", CoreProtocol.KEY_VALUE, READY, CoreProtocol.KEY_TRIM_US, 9000);
        assertThat(info(A)).containsAtLeast(CoreProtocol.KEY_VALUE, "on", CoreProtocol.KEY_TRIM_US, 500);
    }

    @Test void nothingStartsInASleepOrOnTheWayDown() {
        engine.awake = false;
        refuses(A, "not_now", CoreProtocol.KEY_VALUE, READY);
        refuses(A, "value", CoreProtocol.KEY_VALUE, "off");
        engine.awake = true;
        engine.leaves = true;
        refuses(A, "not_now", CoreProtocol.KEY_VALUE, ON);
        engine.leaves = false;
        takes(A, ON);
    }

    @Test void backIsAtOnce() {
        takes(A, ON, CoreProtocol.KEY_GUARD_US, 2000);
        engine.news();
        Map<String, Object> r = ask(A, "glasses.back");
        assertThat(r).containsAtLeast(CoreProtocol.KEY_STATE, "off", CoreProtocol.KEY_HELD, false);
        assertThat(r).doesNotContainKey(CoreProtocol.KEY_VALUE);
        assertThat(engine.news()).containsExactly("-");
        ask(A, "glasses.back");
        pass(10 * GlassesCap.CLAIM_MS);
        assertThat(engine.news()).isEmpty();
        takes(A, ON);
        assertWithMessage("a new beginning").that(engine.news()).containsExactly("on");
    }

    // ------------------------------------------------------------------ two modules

    @Test void anotherModuleWaits() {
        takes(A, ON);
        engine.news();
        refuses(B, "busy", CoreProtocol.KEY_VALUE, ON);
        assertThat(info(B)).containsAtLeast(CoreProtocol.KEY_BUSY, true, CoreProtocol.KEY_HELD, false, CoreProtocol.KEY_STATE, "on", CoreProtocol.KEY_VALUE, "on");
        ask(B, "glasses.back");
        core.clientGone(B);
        pass(10 * GlassesCap.CLAIM_MS);
        assertThat(engine.news()).isEmpty();
        ask(A, "glasses.back");
        takes(B, ON);
    }

    /** What only waits is his who comes, without another restart of Bluetooth. The numbers of the one before are not his. */
    @Test void aPlaceThatWaitsIsForWhoeverComes() {
        takes(A, ON, CoreProtocol.KEY_SWAP_EYES, true, CoreProtocol.KEY_GUARD_US, 2000, CoreProtocol.KEY_TRIM_US, 500);
        core.clientGone(A);
        engine.news();
        assertThat(info(B)).containsEntry(CoreProtocol.KEY_BUSY, false);
        ask(B, "glasses.back");
        assertWithMessage("it is not B's").that(engine.news()).isEmpty();
        takes(B, ON);
        pass(10 * GlassesCap.CLAIM_MS);
        ask(A, "glasses.back");
        assertThat(engine.news()).containsExactly("on");
        assertThat(info(B)).containsEntry(CoreProtocol.KEY_HELD, true);
    }

    // ------------------------------------------------------------------ the end of the module

    @Test void theEndOfTheModuleEndsTheBroadcastNowAndThePlaceSoon() {
        for (boolean dies : new boolean[] {true, false}) {
            open(A);
            takes(A, ON, CoreProtocol.KEY_TRIM_US, 500);
            engine.news();
            if (dies) deaths.kill(A.pkg);
            else core.clientGone(CoreCalls.Caller.of(A.uid, A.pkg));                  // the row went off, or the module was removed
            assertThat(engine.news()).containsExactly("ready trim 500");
            assertThat(info(A)).containsAtLeast(CoreProtocol.KEY_HELD, false, CoreProtocol.KEY_BUSY, false, CoreProtocol.KEY_STATE, "ready");
            pass(GlassesCap.GRACE_MS - 1);
            assertThat(engine.news()).isEmpty();
            pass(1);
            assertThat(engine.news()).containsExactly("-");
            pass(10 * GlassesCap.CLAIM_MS);
            assertThat(engine.news()).isEmpty();
            assertWithMessage("nobody looks any more").that(later).isEmpty();
        }
    }

    /** It was updated, or its process had crashed: the remote stays. */
    @Test void aModuleThatIsBackSoonFindsItAsItWas() {
        for (int k = 0; k < 3; k++) {
            takes(A, ON, CoreProtocol.KEY_GUARD_US, 2000);
            engine.news();
            core.clientGone(A);
            pass(GlassesCap.GRACE_MS - 1);
            assertThat(engine.news()).containsExactly("ready guard 2000");
            takes(A, ON);
            pass(10 * GlassesCap.CLAIM_MS);
            assertThat(engine.news()).containsExactly("on guard 2000");
        }
    }

    /** Its new process is there before Core has come to the undo of the old one. */
    @Test void theUndoOfAnOldLifeLeavesTheNewOneAlone() {
        List<Runnable> undo = new ArrayList<>();
        Executor slow = undo::add;
        core.goneThread(slow);
        takes(A, ON);
        core.clientGone(A);
        assertWithMessage("it is the same app, and its old life still has them").that(info(A)).containsAtLeast(CoreProtocol.KEY_HELD, false, CoreProtocol.KEY_BUSY, false);
        takes(A, ON);
        undo.forEach(Runnable::run);
        pass(10 * GlassesCap.CLAIM_MS);
        assertThat(engine.news()).containsExactly("on");
        assertThat(info(A)).containsEntry(CoreProtocol.KEY_HELD, true);
        undo.clear();
        core.clientGone(A);
        ask(A, "glasses.back");
        assertWithMessage("and back does not wait for the undo either").that(engine.news()).containsExactly("-");
        undo.forEach(Runnable::run);
        pass(10 * GlassesCap.CLAIM_MS);
        assertThat(engine.news()).isEmpty();
    }

    /** It has ended, and its next run lets go before it has set anything. */
    @Test void aPlaceThatWaitsGoesBackForItsOwnModule() {
        takes(A, ON);
        core.clientGone(A);
        engine.news();
        ask(A, "glasses.back");
        assertThat(engine.news()).containsExactly("-");
        pass(10 * GlassesCap.CLAIM_MS);
        assertThat(engine.news()).isEmpty();
    }

    // ------------------------------------------------------------------ sleep, wake and the end

    @Test void aSleepEndsTheBroadcastAndNotThePlace() {
        takes(A, ON, CoreProtocol.KEY_SWAP_EYES, true);
        engine.news();
        engine.awake = false;
        cap.asleep();
        assertWithMessage("before the module knows of it").that(engine.news()).containsExactly("ready swapped");
        assertThat(info(A)).containsAtLeast(CoreProtocol.KEY_HELD, true, CoreProtocol.KEY_VALUE, "ready");
        ask(A, "session.close");
        pass(1000 * GlassesCap.CLAIM_MS);
        assertThat(engine.news()).isEmpty();
        engine.awake = true;
        takes(A, ON);
        pass(10 * GlassesCap.CLAIM_MS);
        assertThat(engine.news()).containsExactly("on swapped");
    }

    /** The module was switched off or removed meanwhile, or does not start. From the first look at a projector that is awake it has a minute. */
    @Test void whoeverIsNotBackAfterTheWakeHasLostIt() {
        takes(A, ON);
        sleeps(A);
        pass(3 * GlassesCap.CLAIM_MS + 1000);
        engine.news();
        engine.awake = true;
        pass(GlassesCap.CLAIM_MS - 1000);                                              // the look that sees the wake
        pass(GlassesCap.CLAIM_MS - 1);
        assertThat(engine.news()).isEmpty();
        pass(1);
        assertThat(engine.news()).containsExactly("-");
        assertThat(later).isEmpty();
    }

    /** It sleeps again before the minute is over: that counts as no wake. */
    @Test void aShortWakeIsNoWake() {
        takes(A, ON);
        sleeps(A);
        engine.news();
        for (int k = 0; k < 3; k++) {
            engine.awake = true;
            pass(GlassesCap.CLAIM_MS);
            engine.awake = false;
            pass(GlassesCap.CLAIM_MS);
        }
        engine.awake = true;
        pass(GlassesCap.CLAIM_MS);
        assertThat(engine.news()).isEmpty();
        pass(GlassesCap.CLAIM_MS);
        assertThat(engine.news()).containsExactly("-");
    }

    /** The module ended while the projector was awake, and that fell asleep within the five seconds. */
    @Test void asleepBeforeThePlaceWentBack() {
        takes(A, ON);
        core.clientGone(A);
        engine.awake = false;
        cap.asleep();
        engine.news();
        pass(10 * GlassesCap.CLAIM_MS);
        assertThat(engine.news()).isEmpty();
        engine.awake = true;
        pass(2 * GlassesCap.CLAIM_MS);
        assertThat(engine.news()).containsExactly("-");
    }

    @Test void aSleepWithoutGlassesAsksNothing() {
        cap.asleep();
        takes(A, READY);
        engine.news();
        cap.asleep();
        ask(A, "glasses.back");
        engine.news();
        cap.asleep();
        assertThat(engine.news()).isEmpty();
    }

    /** The restart gives the place back. Bluetooth would only hold the way down up. */
    @Test void onTheWayDownThePlaceStays() {
        takes(A, ON);
        engine.news();
        engine.leaves = true;
        cap.asleep();
        core.clientGone(A);
        pass(10 * GlassesCap.CLAIM_MS);
        assertThat(engine.news()).containsExactly("ready");
        assertThat(later).isEmpty();
    }

    // ------------------------------------------------------------------ failures

    /** The engine heals what it can by itself. Whoever switches the module off and on wants another try of the rest, and a module that only sets a number does not. */
    @Test void aNewLifeTriesAnew() {
        for (GlassesCap.Look bad : List.of(new GlassesCap.Look("failed", "chip"), new GlassesCap.Look("other_firmware", null))) {
            for (boolean late : new boolean[] {true, false}) {
                List<Runnable> undo = new ArrayList<>();
                core.goneThread(late ? undo::add : Runnable::run);
                engine.fails = bad;
                Map<String, Object> r = takes(A, ON);
                assertThat(r).containsEntry(CoreProtocol.KEY_STATE, bad.state());
                assertThat(r.get(CoreProtocol.KEY_REASON)).isEqualTo(bad.reason());
                engine.news();
                takes(A, ON, CoreProtocol.KEY_TRIM_US, 500);
                assertWithMessage("no new try").that(engine.news()).containsExactly("on trim 500");
                core.clientGone(A);
                engine.fails = null;
                engine.news();
                assertThat(takes(A, ON)).containsEntry(CoreProtocol.KEY_STATE, "on");
                assertWithMessage("the numbers stay").that(engine.news()).containsExactly("-", "on trim 500").inOrder();
                undo.forEach(Runnable::run);
                ask(A, "glasses.back");
            }
        }
    }

    /** Each try may take the remote away twice, and after a wake nobody has asked for one. */
    @Test void aWakeIsNoNewTry() {
        engine.fails = new GlassesCap.Look("failed", "service");
        takes(A, ON);
        for (int k = 0; k < 3; k++) {
            sleeps(A);
            pass(3 * GlassesCap.CLAIM_MS);
            engine.news();
            engine.awake = true;
            pass(k * GlassesCap.CLAIM_MS / 2);                                         // before the look that sees the wake, and after it
            assertThat(takes(A, ON)).containsAtLeast(CoreProtocol.KEY_STATE, "failed", CoreProtocol.KEY_REASON, "service");
            assertWithMessage("wake " + k).that(engine.news()).containsExactly("on");
        }
        // off and on is one, also before Core has come to the end of the old run, and so is another module
        for (boolean late : new boolean[] {true, false}) {
            List<Runnable> undo = new ArrayList<>();
            core.goneThread(late ? undo::add : Runnable::run);
            core.clientGone(A);
            engine.news();
            takes(A, ON);
            assertWithMessage("late " + late).that(engine.news()).containsExactly("-", "on").inOrder();
            undo.forEach(Runnable::run);
        }
        sleeps(A);
        engine.news();
        engine.awake = true;
        takes(B, ON);
        assertThat(engine.news()).containsExactly("-", "on").inOrder();
    }

    @Test void aFailureThatNobodyHasAnyMoreIsForgotten() {
        engine.fails = new GlassesCap.Look("failed", "restart");
        takes(A, ON);
        core.clientGone(A);
        assertThat(info(B)).containsAtLeast(CoreProtocol.KEY_STATE, "failed", CoreProtocol.KEY_REASON, "restart");
        pass(GlassesCap.GRACE_MS);
        assertThat(info(B)).containsEntry(CoreProtocol.KEY_STATE, "off");
        assertThat(info(B)).doesNotContainKey(CoreProtocol.KEY_REASON);
    }

    // ------------------------------------------------------------------ the events

    @Test void eachNewStateIsOneEvent() {
        cap.changed(GlassesCap.Look.OFF);
        assertWithMessage("it was off").that(events).isEmpty();
        cap.changed(new GlassesCap.Look("starting", null));
        cap.changed(new GlassesCap.Look("starting", null));
        cap.changed(new GlassesCap.Look("failed", "no_chip"));
        cap.changed(new GlassesCap.Look("failed", "chip"));
        cap.changed(new GlassesCap.Look("failed", "chip"));
        cap.changed(GlassesCap.Look.OFF);
        assertThat(events).containsExactly("glasses=starting", "glasses=failed", "glasses=failed", "glasses=off").inOrder();
    }

    /** Whoever hears it may ask Core at once, from any thread. */
    @Test void anEventHoldsNothingUp() {
        List<Boolean> held = new ArrayList<>();
        GlassesCap[] own = new GlassesCap[1];
        own[0] = new GlassesCap(engine, (name, value) -> held.add(Thread.holdsLock(own[0])), Debt.ONCE);
        own[0].changed(new GlassesCap.Look("starting", null));
        assertThat(held).containsExactly(false);
    }
}
