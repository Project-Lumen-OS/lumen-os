// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CountDownLatch;

import org.junit.jupiter.api.Test;
import org.lumen.moduleapi.CoreProtocol;

/**
 * The fans over a vendor that behaves as the one of the X50 and the TITAN Noir: it stores a step, brings it back by itself after a sleep and a restart, and goes back to Auto for good when
 * it gets too warm. The faults: a step that stays without its module or in another system, and one that is sent again after the vendor has taken it away.
 */
final class FanCapTest {
    static final CoreCalls.Caller A = CoreApiTest.A, B = CoreApiTest.B;

    static final class Vendor implements FanCap.Unit {
        final List<String> sent = new ArrayList<>();
        String has = "auto", refusal;
        /** A dark screen: the vendor has the fans for itself. It does not answer, takes a call without doing it, and loses a call. */
        boolean dark, silent, stubborn, lost;
        boolean awake = true, leaves;
        Runnable during = () -> { };

        @Override public String read() throws Exception {
            if (silent) throw new Exception("no vendor");
            return dark ? null : has;
        }

        @Override public String refuses(String now) {
            assertThat(now).isEqualTo(has);
            return refusal;
        }

        @Override public void write(String value) throws Exception {
            sent.add(value);
            during.run();
            if (lost) throw new Exception("lost");
            if (!stubborn) has = value;
        }

        @Override public boolean awake() { return awake; }

        @Override public boolean leaves() { return leaves; }
    }

    static final class Disk implements FanCap.Mark {
        String loan = "";
        boolean full;
        int writes;

        @Override public String get() { return loan; }

        @Override public boolean set(String now) {
            if (full && !now.isEmpty()) return false;
            loan = now;
            writes++;
            return true;
        }
    }

    private final Vendor vendor = new Vendor();
    private final Disk disk = new Disk();
    private long now;
    private final TreeMap<Long, List<Runnable>> later = new TreeMap<>();
    private Map<String, CoreCalls.Capability> caps;
    private CoreApiTest.Deaths deaths;
    private CoreCalls core;

    FanCapTest() { coreStarts(); }

    /** Core is there, with nothing but what is on the disk. */
    private void coreStarts() {
        later.clear();
        caps = new LinkedHashMap<>();
        core = new CoreCalls(() -> null, () -> "", () -> 0L, caps);
        deaths = new CoreApiTest.Deaths();
        caps.put(CoreProtocol.CAP_SESSION, new CoreSessions(deaths, core::clientGone));
        caps.put(CoreProtocol.CAP_FAN, new FanCap(vendor, disk, (job, afterMs) -> later.computeIfAbsent(now + afterMs, t -> new ArrayList<>()).add(job)));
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

    private Map<String, Object> ask(CoreCalls.Caller who, String op, String key, Object value) {
        Map<String, Object> args = new HashMap<>();
        if (key != null) args.put(key, value);
        return core.call(who, op, args);
    }

    private void open(CoreCalls.Caller who) { ask(who, "session.open", CoreProtocol.KEY_TOKEN, who.pkg); }

    private Map<String, Object> set(CoreCalls.Caller who, String value) { return ask(who, "fan.set", CoreProtocol.KEY_VALUE, value); }

    private Map<String, Object> info(CoreCalls.Caller who) { return ask(who, "fan.info", null, null); }

    private void takes(CoreCalls.Caller who, String value) {
        assertWithMessage(value).that(set(who, value)).containsAtLeast(CoreProtocol.KEY_OK, true, CoreProtocol.KEY_VALUE, value, CoreProtocol.KEY_HELD, !"auto".equals(value),
                CoreProtocol.KEY_BUSY, false);
    }

    /** {@code value}: what the fans have all the same, null when nobody knows. */
    private void refuses(CoreCalls.Caller who, String wanted, String why, String value) {
        Map<String, Object> r = set(who, wanted);
        assertWithMessage(wanted).that(r).containsAtLeast(CoreProtocol.KEY_OK, true, CoreProtocol.KEY_REFUSED, true, CoreProtocol.KEY_REASON, why);
        assertWithMessage(wanted).that(r.get(CoreProtocol.KEY_VALUE)).isEqualTo(value);
    }

    /** The projector sleeps: the run of the module ends, and its session with it. */
    private void sleeps(CoreCalls.Caller who) {
        vendor.awake = false;
        ask(who, "session.close", null, null);
        pass(0);
    }

    // ------------------------------------------------------------------ what can be chosen

    @Test void whatTheStockOffersAndNothingElse() {
        assertThat(FanCap.OPTIONS).containsExactly("auto", "1", "2", "3", "4", "5", "6", "7", "8", "9", "10").inOrder();
        assertThat(caps.get("fan").verbs()).asList().containsExactly("info", "set").inOrder();
        assertThat(caps.get("fan").limits()).containsExactly("options", "auto,1,2,3,4,5,6,7,8,9,10");
        assertThat((String[]) info(A).get(CoreProtocol.KEY_OPTIONS)).asList().containsExactlyElementsIn(FanCap.OPTIONS).inOrder();
        for (String wrong : new String[] {"0", "11", "off", "", null}) refuses(A, wrong, "value", null);
        assertThat(vendor.sent).isEmpty();
        assertThat(ask(A, "fan.back", null, null)).containsEntry(CoreProtocol.KEY_ERROR, CoreProtocol.ERR_UNKNOWN_OP);
    }

    @Test void eachStepIsSentOnce() {
        for (String step : FanCap.OPTIONS.subList(1, 11)) {
            takes(A, step);
            takes(A, step);
            assertThat(disk.loan).isEqualTo(A.pkg + " " + step);
        }
        assertThat(vendor.sent).containsExactlyElementsIn(FanCap.OPTIONS.subList(1, 11)).inOrder();
        assertWithMessage("nothing is written twice").that(disk.writes).isEqualTo(10);
        takes(A, "auto");
        assertThat(vendor.has).isEqualTo("auto");
        assertThat(disk.loan).isEmpty();
        takes(A, "auto");
        assertThat(vendor.sent).hasSize(11);
    }

    /** The user had chosen a step in the system of XGIMI: it is the module's from now on, and nothing has to be sent for it. */
    @Test void aStepThatIsThereAlready() {
        vendor.has = "4";
        takes(A, "4");
        assertThat(vendor.sent).isEmpty();
        takes(A, "auto");
        assertThat(vendor.has).isEqualTo("auto");
    }

    /** ... but the row says Auto. The answer tells what is there, and only a module that has taken the step gives Auto back. */
    @Test void autoOverAStepOfTheStockSaysWhatIsThere() {
        vendor.has = "4";
        assertThat(set(A, "auto")).containsAtLeast(CoreProtocol.KEY_OK, true, CoreProtocol.KEY_VALUE, "4", CoreProtocol.KEY_HELD, false);
        assertThat(set(A, "auto")).doesNotContainKey(CoreProtocol.KEY_REFUSED);
        core.clientGone(A);
        pass(10 * Debt.MAX_MS);
        assertThat(vendor.sent).isEmpty();
        takes(A, "4");
        takes(A, "auto");
        assertThat(vendor.sent).containsExactly("auto");
    }

    @Test void anotherModuleWaits() {
        takes(A, "5");
        refuses(B, "6", "busy", null);
        refuses(B, "auto", "busy", null);
        assertThat(info(B)).containsAtLeast(CoreProtocol.KEY_BUSY, true, CoreProtocol.KEY_HELD, false, CoreProtocol.KEY_VALUE, "5");
        core.clientGone(B);
        pass(0);
        assertThat(vendor.has).isEqualTo("5");
        takes(A, "auto");
        takes(B, "6");
    }

    // ------------------------------------------------------------------ the vendor says no

    @Test void whereTheStockHasNoMenuNothingIsSent() {
        vendor.refusal = "performance";
        refuses(A, "3", "performance", "auto");
        assertThat(vendor.sent).isEmpty();
        assertThat(disk.writes).isEqualTo(0);
        vendor.refusal = null;
        takes(A, "3");
        vendor.refusal = "performance";
        refuses(A, "5", "performance", "3");
        assertWithMessage("the step that it has stays its own").that(info(A)).containsEntry(CoreProtocol.KEY_HELD, true);
        takes(A, "auto");
        assertWithMessage("Auto is always allowed").that(vendor.has).isEqualTo("auto");
    }

    @Test void aCallThatFails() {
        vendor.stubborn = true;
        refuses(A, "3", "vendor", "auto");
        assertThat(disk.loan).isEmpty();
        assertThat(info(A)).containsEntry(CoreProtocol.KEY_HELD, false);
        vendor.stubborn = false;
        takes(A, "3");
        vendor.lost = true;
        refuses(A, "8", "vendor", "3");
        assertThat(disk.loan).isEqualTo(A.pkg + " 3");
        assertThat(info(A)).containsEntry(CoreProtocol.KEY_HELD, true);
    }

    @Test void aVendorThatDoesNotSayWhatItHas() {
        for (boolean silent : new boolean[] {true, false}) {
            vendor.silent = silent;
            vendor.dark = !silent;
            refuses(A, "3", "not_now", null);
            assertThat(info(A)).doesNotContainKey(CoreProtocol.KEY_VALUE);
        }
        assertThat(vendor.sent).isEmpty();
    }

    /** It dies on the way: the step may have come through, so it stays a loan, and the next call finds it. */
    @Test void aVendorThatDiesInTheMiddle() {
        vendor.during = () -> vendor.silent = true;
        refuses(A, "3", "not_now", null);
        assertThat(disk.loan).isEqualTo(A.pkg + " 3");
        vendor.silent = false;
        takes(A, "3");
        assertThat(vendor.sent).containsExactly("3");
        vendor.has = "auto";
        info(A);
        vendor.during = () -> vendor.silent = true;
        refuses(A, "4", "not_now", null);
        core.clientGone(A);
        pass(0);
        vendor.silent = false;
        vendor.during = () -> { };
        pass(Debt.FIRST_MS);
        assertThat(vendor.has).isEqualTo("auto");
    }

    /** The user wants Auto and the vendor stays on its step. The module hears that it is not done yet, and Core goes on by itself. */
    @Test void anAutoThatIsNotTaken() {
        takes(A, "3");
        vendor.stubborn = true;
        refuses(A, "auto", "not_now", "3");
        assertThat(disk.loan).isEqualTo(A.pkg + " 3");
        vendor.stubborn = false;
        pass(Debt.FIRST_MS);
        assertThat(vendor.has).isEqualTo("auto");
        assertThat(disk.loan).isEmpty();
    }

    /** The loan has to be on the disk before the vendor hears of it. */
    @Test void aDiskThatIsFullLendsNothing() {
        disk.full = true;
        refuses(A, "3", "not_now", "auto");
        assertThat(vendor.sent).isEmpty();
        vendor.has = "3";
        refuses(A, "3", "not_now", "3");
        assertThat(info(A)).containsEntry(CoreProtocol.KEY_HELD, false);
        vendor.has = "auto";
        disk.full = false;
        vendor.during = () -> assertThat(disk.loan).isEqualTo(A.pkg + " 3");
        takes(A, "3");
        vendor.during = () -> { };
        disk.full = true;
        refuses(A, "5", "not_now", "3");
        assertThat(info(A)).containsEntry(CoreProtocol.KEY_HELD, true);
    }

    // ------------------------------------------------------------------ too warm

    /** The vendor went back to Auto. It is told, and nothing is sent again or given back. */
    @Test void theHeatProtectionIsLeftAlone() {
        open(A);
        takes(A, "1");
        vendor.has = "auto";
        assertThat(info(A)).containsAtLeast(CoreProtocol.KEY_VALUE, "auto", CoreProtocol.KEY_HELD, false);
        deaths.kill(A.pkg);
        pass(10 * Debt.MAX_MS);
        assertThat(vendor.sent).containsExactly("1");
        takes(A, "2");
        assertWithMessage("a new choice of the user").that(vendor.has).isEqualTo("2");
    }

    /** ... and the process of the module ends before it has looked. The new one has the step on its row and asks for it, before or after Core knows of the end. */
    @Test void aModuleThatDiesInTheHeatHearsOfItWhenItIsBack() {
        for (int k = 0; k < 4; k++) {
            boolean known = k % 2 == 0, anotherLooks = k > 1;
            vendor.has = "auto";
            takes(A, "1");
            vendor.sent.clear();
            vendor.has = "auto";
            if (anotherLooks) assertThat(info(B)).containsEntry(CoreProtocol.KEY_BUSY, false);
            core.clientGone(A);
            if (known) pass(10 * Debt.MAX_MS);
            refuses(A, "1", "changed", "auto");
            pass(10 * Debt.MAX_MS);
            assertThat(vendor.sent).isEmpty();
            assertWithMessage("it has been told").that(disk.loan).isEmpty();
            takes(A, "1");
            assertWithMessage("chosen anew").that(vendor.sent).containsExactly("1");
            takes(A, "auto");
        }
    }

    /** The user chooses Auto when the vendor is there already: he has seen it, and the same step is a new choice after that. */
    @Test void autoAfterTheHeatEndsTheLoan() {
        takes(A, "1");
        vendor.has = "auto";
        takes(A, "auto");
        assertThat(disk.loan).isEmpty();
        takes(A, "1");
        assertThat(vendor.sent).containsExactly("1", "1");
    }

    /** Auto was sent by Core itself, and the answer got lost. That is no heat: the module that is back has its step again, and without it nothing is owed. */
    @Test void anAutoOfCoreIsNoHeat() {
        for (boolean back : new boolean[] {true, false}) {
            takes(A, "9");
            vendor.sent.clear();
            vendor.during = () -> vendor.silent = true;
            core.clientGone(A);
            pass(0);
            vendor.during = () -> { };
            vendor.silent = false;
            assertThat(vendor.has).isEqualTo("auto");
            if (back) takes(A, "9");
            pass(Debt.FIRST_MS);
            assertThat(vendor.sent).containsExactlyElementsIn(back ? List.of("auto", "9") : List.of("auto")).inOrder();
            assertThat(disk.loan).isEqualTo(back ? A.pkg + " 9" : "");
        }
    }

    /** A question of another module sees it too, and a dark screen is no Auto. */
    @Test void whoeverAsksSeesIt() {
        takes(A, "1");
        vendor.dark = true;
        assertThat(info(B)).containsEntry(CoreProtocol.KEY_BUSY, true);
        assertThat(disk.loan).isEqualTo(A.pkg + " 1");
        vendor.dark = false;
        vendor.has = "auto";
        assertThat(info(B)).containsEntry(CoreProtocol.KEY_BUSY, false);
        takes(B, "2");
        assertThat(disk.loan).isEqualTo(B.pkg + " 2");
    }

    // ------------------------------------------------------------------ another system starts after this one

    private FanCap fans() { return (FanCap) caps.get("fan"); }

    /** Lumen OS Live ends, and the vendor keeps what it has for the system of XGIMI. The row of the module is not told, so that Live has its step again at its next start. */
    @Test void aSystemThatIsLeftGivesAutoBack() {
        takes(A, "6");
        vendor.leaves = true;
        fans().leave();
        assertThat(vendor.has).isEqualTo("auto");
        assertThat(disk.loan).isEmpty();
        assertThat(info(A)).doesNotContainKey(CoreProtocol.KEY_VALUE);
        refuses(A, "7", "not_now", null);
        core.clientGone(A);
        pass(10 * Debt.MAX_MS);
        fans().leave();
        assertThat(vendor.sent).containsExactly("6", "auto").inOrder();
        vendor.leaves = false;
        coreStarts();
        takes(A, "6");
        assertThat(vendor.sent).containsExactly("6", "auto", "6").inOrder();
    }

    /** The final install writes for minutes and restarts without a word to the apps. The next look of the module is enough. */
    @Test void aLookOfTheModuleIsEnoughToLeave() {
        takes(A, "6");
        vendor.leaves = true;
        Map<String, Object> said = info(A);
        assertThat(said).doesNotContainKey(CoreProtocol.KEY_VALUE);
        assertThat(said).containsEntry(CoreProtocol.KEY_HELD, false);
        info(A);
        assertThat(vendor.sent).containsExactly("6", "auto").inOrder();
        vendor.leaves = false;
        assertWithMessage("it has failed, and the row follows the fans").that(info(A)).containsAtLeast(CoreProtocol.KEY_VALUE, "auto", CoreProtocol.KEY_HELD, false);
    }

    /** Also a step that waits for its module. One that nobody has lent belongs to the user of the stock. */
    @Test void onlyWhatWasLentGoesBack() {
        takes(A, "6");
        coreStarts();
        fans().leave();
        assertThat(vendor.has).isEqualTo("auto");
        vendor.has = "4";
        vendor.sent.clear();
        fans().leave();
        assertThat(vendor.sent).isEmpty();
    }

    /** It was too warm, or nobody knows whether it was: the next start does not send the step. */
    @Test void afterTheHeatTheNextStartHearsOfIt() {
        for (boolean dark : new boolean[] {false, true}) {
            vendor.has = "auto";
            takes(A, "6");
            vendor.sent.clear();
            vendor.has = "auto";
            vendor.dark = dark;
            vendor.during = () -> vendor.dark = false;
            fans().leave();
            assertThat(vendor.sent).containsExactlyElementsIn(dark ? List.of("auto") : List.of());
            vendor.during = () -> { };
            vendor.sent.clear();
            coreStarts();
            refuses(A, "6", "changed", "auto");
            assertThat(vendor.sent).isEmpty();
        }
    }

    /** The vendor does not take Auto at the end: the loan stays, and the next look tries again. */
    @Test void aLeaveThatFailsIsNotForgotten() {
        takes(A, "6");
        vendor.leaves = vendor.stubborn = true;
        info(A);
        assertThat(disk.loan).isEqualTo(A.pkg + " 6");
        vendor.stubborn = false;
        info(A);
        assertThat(vendor.has).isEqualTo("auto");
        assertThat(disk.loan).isEmpty();
    }

    // ------------------------------------------------------------------ the end of the module

    @Test void theEndOfTheModuleGivesAutoBack() {
        open(A);
        takes(A, "9");
        deaths.kill(A.pkg);
        assertWithMessage("whoever tells it does not wait").that(vendor.has).isEqualTo("9");
        pass(0);
        assertThat(vendor.has).isEqualTo("auto");
        takes(A, "9");
        core.clientGone(CoreCalls.Caller.of(A.uid, A.pkg));
        pass(0);
        assertWithMessage("switched off or removed").that(vendor.has).isEqualTo("auto");
        assertThat(disk.loan).isEmpty();
        assertThat(vendor.sent).containsExactly("9", "auto", "9", "auto").inOrder();
        assertThat(later).isEmpty();
    }

    /** It is back with a new process before the undo of the old one ran: what it has now is its own. */
    @Test void aModuleThatIsBackAtOnceKeepsItsStep() {
        takes(A, "9");
        core.clientGone(A);
        takes(A, "9");
        pass(10 * Debt.MAX_MS);
        assertThat(vendor.sent).containsExactly("9");
        assertThat(info(A)).containsEntry(CoreProtocol.KEY_HELD, true);
    }

    /** Refused, lost, or behind a dark screen, where the vendor would put its step back over it: asked again until it says Auto. */
    @Test void aWayBackThatFailsIsTriedAgain() {
        for (int fault = 0; fault < 4; fault++) {
            takes(A, "9");
            vendor.sent.clear();
            vendor.stubborn = fault == 0;
            vendor.lost = fault == 1;
            vendor.dark = fault == 2;
            vendor.silent = fault == 3;
            core.clientGone(A);
            pass(0);
            assertThat(disk.loan).isEqualTo(A.pkg + " 9");
            assertThat(vendor.sent).hasSize(fault < 2 ? 1 : 0);
            pass(Debt.FIRST_MS);
            assertThat(vendor.sent).hasSize(fault < 2 ? 2 : 0);
            pass(2 * Debt.FIRST_MS - 1);
            assertWithMessage("less and less often").that(vendor.sent).hasSize(fault < 2 ? 2 : 0);
            vendor.stubborn = vendor.lost = vendor.dark = vendor.silent = false;
            pass(1);
            assertThat(vendor.has).isEqualTo("auto");
            assertThat(disk.loan).isEmpty();
            pass(10 * Debt.MAX_MS);
            assertThat(vendor.sent).hasSize(fault < 2 ? 3 : 1);
        }
    }

    /** What is owed is his who takes it next. */
    @Test void anotherModuleTakesWhatIsOwed() {
        takes(A, "9");
        vendor.stubborn = true;
        core.clientGone(A);
        pass(0);
        vendor.stubborn = false;
        takes(B, "2");
        pass(10 * Debt.MAX_MS);
        assertThat(vendor.has).isEqualTo("2");
        core.clientGone(A);
        pass(0);
        assertThat(vendor.has).isEqualTo("2");
    }

    /** The main thread may tell that a module is gone while the vendor works on a step. */
    @Test void theKillSwitchNeverWaits() throws Exception {
        CountDownLatch inside = new CountDownLatch(1), release = new CountDownLatch(1);
        vendor.during = () -> {
            inside.countDown();
            try {
                release.await();
            } catch (InterruptedException e) {
                throw new AssertionError(e);
            }
        };
        FanCap cap = (FanCap) caps.get("fan");
        assertThat(MainThreadWaits.check(() -> set(A, "3"), inside, release, Map.of("the module is gone", () -> cap.clientGone(A), "another one", () -> cap.clientGone(B)))).isEmpty();
    }

    // ------------------------------------------------------------------ sleep, restart, the end of Core

    /** The vendor keeps the step over the standby, so nothing is sent at the sleep nor at the wake. */
    @Test void aSleepLeavesTheStepWithTheVendor() {
        open(A);
        takes(A, "6");
        sleeps(A);
        pass(10 * FanCap.CLAIM_MS);
        assertThat(info(A)).containsAtLeast(CoreProtocol.KEY_VALUE, "6", CoreProtocol.KEY_HELD, false, CoreProtocol.KEY_BUSY, false);
        vendor.awake = true;
        open(A);
        takes(A, "6");
        pass(10 * FanCap.CLAIM_MS);
        assertThat(vendor.sent).containsExactly("6");
        deaths.kill(A.pkg);
        pass(0);
        assertThat(vendor.has).isEqualTo("auto");
    }

    /** Before the module is back the vendor has gone to Auto, or the user has chosen in the system of XGIMI: that counts, and the module hears it. */
    @Test void aStepThatIsGoneIsNotSentAgain() {
        for (String has : new String[] {"auto", "8"}) {
            for (boolean restart : new boolean[] {true, false}) {
                vendor.has = "auto";
                takes(A, "6");
                vendor.sent.clear();
                sleeps(A);
                if (restart) coreStarts();
                vendor.has = has;
                vendor.awake = true;
                info(A);
                refuses(A, "6", "changed", has);
                assertThat(vendor.sent).isEmpty();
                assertThat(info(A)).containsEntry(CoreProtocol.KEY_HELD, has.equals("8"));
                takes(A, "6");
                assertWithMessage("chosen anew").that(vendor.sent).containsExactly("6");
                takes(A, "auto");
            }
        }
    }

    /** While it slept the user chose another step: a choice, which is sent. */
    @Test void anotherStepAfterTheSleepIsAChoice() {
        takes(A, "6");
        sleeps(A);
        vendor.awake = true;
        takes(A, "7");
        assertThat(vendor.sent).containsExactly("6", "7").inOrder();
    }

    /** It is gone since the sleep. The minute begins when the projector is seen awake. */
    @Test void aStepWhoseModuleDoesNotComeBackGoes() {
        takes(A, "6");
        sleeps(A);
        pass(FanCap.CLAIM_MS / 2 + 5 * FanCap.CLAIM_MS);
        vendor.awake = true;
        pass(FanCap.CLAIM_MS / 2);
        assertThat(vendor.has).isEqualTo("6");
        pass(FanCap.CLAIM_MS - 1);
        assertThat(vendor.has).isEqualTo("6");
        pass(1);
        assertThat(vendor.has).isEqualTo("auto");
        assertThat(disk.loan).isEmpty();
        pass(10 * Debt.MAX_MS);
        assertThat(vendor.sent).containsExactly("6", "auto").inOrder();
    }

    /** Core died, was updated, or the power was cut. The vendor has the step, and the disk says whose it is. */
    @Test void theNextCoreKnowsTheLoan() {
        takes(A, "6");
        coreStarts();
        takes(A, "6");
        assertThat(vendor.sent).containsExactly("6");
        coreStarts();
        pass(2 * FanCap.CLAIM_MS - 1);
        assertThat(vendor.has).isEqualTo("6");
        pass(1);
        assertThat(vendor.has).isEqualTo("auto");
        coreStarts();
        assertWithMessage("nothing is owed any more").that(later).isEmpty();
    }

    /** Removed after a restart, before it had come back. A way back that fails is tried again after the first pause, and not after a minute. */
    @Test void aModuleThatIsRemovedBeforeItCameBack() {
        takes(A, "6");
        coreStarts();
        core.clientGone(B);
        pass(0);
        assertThat(vendor.has).isEqualTo("6");
        vendor.stubborn = true;
        core.clientGone(CoreCalls.Caller.of(A.uid, A.pkg));
        pass(0);
        vendor.stubborn = false;
        pass(Debt.FIRST_MS);
        assertThat(vendor.has).isEqualTo("auto");
    }

    /** The step of one module waits, and another one takes the fans. */
    @Test void aStepThatWaitsIsNoHold() {
        takes(A, "6");
        sleeps(A);
        vendor.awake = true;
        takes(B, "6");
        refuses(A, "6", "busy", null);
        assertThat(disk.loan).isEqualTo(B.pkg + " 6");
        pass(10 * FanCap.CLAIM_MS);
        assertThat(vendor.has).isEqualTo("6");
    }
}
