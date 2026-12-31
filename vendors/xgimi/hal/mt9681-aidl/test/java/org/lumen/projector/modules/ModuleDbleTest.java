// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.modules;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.lumen.aipq.PictureHold;
import org.lumen.aipq.ThreeDBlack;
import org.lumen.core.CoreCalls;
import org.lumen.projector.picture.PictureHolds;

/** DBLE of the vendor while a Store module drives the light: off as long as one holds it, back as the user had it, and never against the user. */
public final class ModuleDbleTest {
    private static final Map<String, Object> OWNER = Map.of("owner", 1);

    private long time = 10_000;
    private final List<String> sent = new ArrayList<>();
    private final List<Runnable> vendorThread = new ArrayList<>();
    private final List<String> lines = new ArrayList<>();
    /** The vendor has switched it on by itself. */
    private boolean onAgain;
    private final DbleLease lease = new DbleLease(new DbleLease.Dble() {
        @Override public void off() {
            sent.add("off");
            time += 7;
        }

        @Override public void back() { sent.add("back"); }

        @Override public boolean retake() {
            if (!onAgain) return false;
            sent.add("off again");
            time += 9;
            onAgain = false;
            return true;
        }
    }, vendorThread::add, () -> time, log());

    private StateLog log() { return new StateLog(() -> time, lines::add); }
    private final ModuleCaps caps = new ModuleCaps(null, lease, () -> time, c -> { }, () -> false, () -> "high", () -> "");

    private boolean busy(String module, Map<String, Object> args) { return (boolean) caps.dble("off", args, module).get("busy"); }

    private List<String> sent() {
        for (Runnable r : new ArrayList<>(vendorThread)) r.run();
        vendorThread.clear();
        List<String> out = new ArrayList<>(sent);
        sent.clear();
        return out;
    }

    // ------------------------------------------------------------------ who holds it
    @Test
    void itComesBackWithTheLastModuleThatHeldIt() {
        assertThat(busy("clipguard", null)).isFalse();
        assertThat(sent()).containsExactly("off");
        assertThat(caps.dble("off", null, "clipguard")).containsAtLeast("dble_ms", 7, "dble_level", "high");
        busy("other", null);
        caps.dble("back", null, "clipguard");
        caps.dble("back", null, "nobody");
        assertThat(sent()).isEmpty();
        assertThat(caps.held()).isTrue();
        caps.dble("back", null, "other");
        assertThat(sent()).containsExactly("back");
        assertThat(caps.held()).isFalse();
        time += 1_000_000;
        lease.tick();
        assertWithMessage("a projector that keeps no mark owes nothing").that(sent()).isEmpty();
        assertThat(caps.dble("on", null, "x")).isNull();
    }

    /** Dynamic laser drives the whole light, so nobody else can hold DBLE beside it. */
    @Test
    void anOwnerMakesTheOthersWait() {
        busy("clipguard", null);
        assertThat(busy("laser", OWNER)).isFalse();
        assertThat(lease.holds("clipguard")).isFalse();
        assertThat(lease.holds("laser")).isTrue();
        assertThat(busy("clipguard", null)).isTrue();
        assertThat(lease.holds("clipguard")).isFalse();
        caps.dble("back", null, "clipguard");
        caps.dbleGone("clipguard");
        assertThat(sent()).containsExactly("off");
        caps.dbleGone("laser");
        assertThat(sent()).containsExactly("back");
        assertWithMessage("nobody drives the light any more").that(busy("clipguard", null)).isFalse();
    }

    /** One that hangs keeps the others waiting no longer than its lease, and has all of that. */
    @Test
    void anOwnerThatFallsSilentIsNoneAnyMore() {
        busy("laser", OWNER);
        time += DbleLease.LEASE_MS;
        lease.tick();
        assertThat(busy("clipguard", null)).isTrue();
        sent();
        time += 1;
        lease.tick();
        assertThat(sent()).containsExactly("back");
        assertThat(busy("clipguard", null)).isFalse();
    }

    @Test
    void aModuleThatFallsSilentHoldsNothing() {
        busy("clipguard", null);
        sent();
        time += 2_500;
        busy("other", null);
        time += 600;
        lease.tick();
        assertThat(lease.holds("clipguard")).isFalse();
        assertThat(caps.held()).isTrue();
        time += 2_500;
        lease.tick();
        assertThat(sent()).containsExactly("back");
    }

    /** ClipGuard never asks whether it is still off, so the lease looks once in a second, and does not pile its looks up while the vendor is busy. */
    @Test
    void whatTheVendorSwitchesOnUnderAHoldGoesOffWithinASecond() {
        lease.tick();
        assertWithMessage("nobody holds it").that(vendorThread).isEmpty();
        busy("clipguard", null);
        sent();
        lease.tick();
        assertThat(sent()).isEmpty();
        assertThat(caps.dble("off", null, "clipguard")).containsEntry("dble_ms", 7);
        onAgain = true;
        lease.tick();
        lease.tick();
        assertThat(vendorThread).hasSize(1);
        assertThat(sent()).containsExactly("off again");
        assertThat(caps.dble("off", null, "clipguard")).containsEntry("dble_ms", 9);
        lease.tick();
        assertThat(vendorThread).hasSize(1);
        sent();
        caps.dble("back", null, "clipguard");
        sent();
        onAgain = true;
        lease.tick();
        assertWithMessage("it is the user's again").that(sent()).isEmpty();
    }

    /** A problem report has the lines of Core and none of a module. */
    @Test
    void theLogSaysWhoHadItOffAndWhy() {
        CoreCalls.Caller guard = new CoreCalls.Caller(true, false, "uid:10051 org.guard", 10051, "org.guard");
        lease.off(guard, false);
        lease.off(guard, false);
        lease.off("laser", true);
        lease.back("laser");
        lease.off("laser", false);
        lease.off(guard, false);
        lease.gone(guard);
        assertThat(lines).containsExactly("DBLE off for org.guard", "DBLE off for laser, which drives the light", "DBLE back from laser: it let go",
                "DBLE off for laser", "DBLE off for org.guard", "DBLE stays off after org.guard: it has ended").inOrder();
        lines.clear();
        time += DbleLease.LEASE_MS + 1;
        lease.tick();
        assertWithMessage("six lines in a minute are enough").that(lines).isEmpty();
        onAgain = true;
        lease.off("laser", false);
        lease.tick();
        sent();
        time += StateLog.SPAN_MS;
        lease.off("laser", false);
        lease.tick();
        assertThat(lines).containsExactly("DBLE off again: the vendor had switched it on [2 changes before it left out]");
    }

    /** Dynamic laser is back with a new process before Core came to the undo of the old one: DBLE stays off, and the light is its own at once. */
    @Test
    void theNewProcessOfAModuleKeepsWhatItTook() {
        List<Runnable> undo = new ArrayList<>();
        CoreCalls core = new CoreCalls(() -> null, () -> "", () -> 0L, Map.of("dble", new CoreCalls.Capability() {
            @Override public Map<String, Object> call(String verb, Map<String, Object> args, Object client) { return caps.dble(verb, args, client); }

            @Override public void clientGone(Object client) { caps.dbleGone(client); }
        }));
        core.goneThread(undo::add);
        CoreCalls.Caller laser = new CoreCalls.Caller(true, false, "laser", 10050, "laser"), guard = new CoreCalls.Caller(true, false, "guard", 10051, "guard");
        core.call(laser, "dble.off", OWNER);
        core.clientGone(laser);
        assertThat(core.call(laser, "dble.off", OWNER)).containsEntry("busy", false);
        undo.remove(0).run();
        assertThat(sent()).containsExactly("off");
        assertThat(core.call(guard, "dble.off", null)).containsEntry("busy", true);
        core.clientGone(laser);
        undo.remove(0).run();
        assertThat(sent()).containsExactly("back");
        assertThat(core.call(guard, "dble.off", null)).containsEntry("busy", false);
    }

    /** The vendor does not take the back: it is sent again, less and less often, until the mark is gone, and never against a new holder. */
    @Test
    void aBackThatTheVendorDidNotTakeIsSentAgain() {
        boolean[] owed = {false};
        List<String> calls = new ArrayList<>();
        List<Runnable> queue = new ArrayList<>();
        DbleLease l = new DbleLease(new DbleLease.Dble() {
            @Override public void off() {
                calls.add("off");
                owed[0] = true;
            }

            @Override public void back() { calls.add("back"); }

            @Override public boolean owed() { return owed[0]; }
        }, queue::add, () -> time, log());
        l.off("laser", true);
        queue.remove(0).run();
        l.back("laser");
        time += 60_000;
        l.tick();
        assertWithMessage("the first one is still on its way").that(queue).hasSize(1);
        while (!queue.isEmpty()) queue.remove(0).run();
        l.tick();
        assertThat(queue).hasSize(1);
        while (!queue.isEmpty()) queue.remove(0).run();
        time += DbleLease.RETRY_MS;
        l.tick();
        assertWithMessage("the pause has grown").that(queue).isEmpty();
        time += DbleLease.RETRY_MS;
        l.tick();
        assertThat(queue).hasSize(1);
        while (!queue.isEmpty()) queue.remove(0).run();
        l.off("guard", false);
        queue.clear();
        time += 2_000;
        l.tick();
        assertWithMessage("somebody holds it, so it is only looked at").that(queue).hasSize(1);
        l.back("guard");
        while (!queue.isEmpty()) queue.remove(0).run();
        owed[0] = false;
        time += 1_000_000;
        l.tick();
        assertThat(queue).isEmpty();
        assertThat(calls).containsExactly("off", "back", "back", "back", "back").inOrder();
        assertWithMessage("a projector that cannot be looked at").that(lines).doesNotContain("DBLE off again: the vendor had switched it on");
    }

    /** An app that died in a hold leaves its debt on the disk: the lease of the next one brings DBLE back although nobody has ever held it there. */
    @Test
    void whatADeadAppOwesIsPaidToo() {
        installed().off();
        assertThat(on()).isFalse();
        refuses = true;
        DbleSwitch s = installed();
        s.back();
        assertThat(s.owed()).isTrue();
        DbleLease l = new DbleLease(s, Runnable::run, () -> time, log());
        l.tick();
        assertThat(on()).isFalse();
        assertThat(s.owed()).isTrue();
        refuses = false;
        time += 2 * DbleLease.RETRY_MS;
        l.tick();
        assertThat(on()).isTrue();
        assertThat(s.owed()).isFalse();
    }

    // ------------------------------------------------------------------ the switch under it
    /** The vendor keeps DBLE for each picture, an off of a module too. */
    private final Map<Integer, Boolean> pictures = new HashMap<>();
    private int picture;
    private boolean refuses;
    private int writes;
    private final Map<String, Integer> disk = new HashMap<>();
    private final ThreeDBlack.Setting vendor = new ThreeDBlack.Setting(new PictureHold.Field("dble", () -> true, new PictureHold.Part(() -> on() ? 1 : 0, v -> {
        if (refuses) throw new IllegalStateException("refused");
        on(v == 1);
        writes++;
    }, 0, 1)), () -> false, () -> picture);

    private boolean on() { return pictures.getOrDefault(picture, true); }

    private void on(boolean on) { pictures.put(picture, on); }

    /** The app starts, with what it has on the disk. */
    private DbleSwitch installed() {
        PictureHolds.use(new PictureHold.Store() {
            @Override public int get(String key, int none) { return disk.getOrDefault(key, none); }

            @Override public boolean put(String key, int value) {
                disk.put(key, value);
                return true;
            }
        });
        DbleSwitch s = new DbleSwitch();
        s.install(() -> vendor);
        return s;
    }

    @AfterEach
    void nobodyHoldsIt() { PictureHolds.use(null); }

    private static DbleSwitch.Check check(DbleSwitch s) {
        try {
            return s.check();
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    @Test
    void theUsersOwnComesBack() {
        new DbleSwitch().off();
        assertWithMessage("a projector without the row").that(check(new DbleSwitch())).isEqualTo(DbleSwitch.Check.FREE);
        for (boolean users : new boolean[] {true, false}) {
            DbleSwitch s = installed();
            on(users);
            s.off();
            s.off();
            assertThat(on()).isFalse();
            assertThat(s.owed()).isEqualTo(users);
            s.back();
            assertThat(on()).isEqualTo(users);
            assertThat(s.owed()).isFalse();
        }
    }

    /** At each change of the signal the vendor sets DBLE as it is stored. Taken for the user's choice, that stopped Dynamic laser for good. */
    @Test
    void whatTheVendorTurnsOnByItselfGoesOffAgain() {
        DbleSwitch s = installed();
        assertThat(check(s)).isEqualTo(DbleSwitch.Check.FREE);
        assertThat(s.retake()).isFalse();
        assertThat(on()).isTrue();
        s.off();
        for (int signal = 0; signal < 3; signal++) {
            on(true);
            assertThat(check(s)).isEqualTo(DbleSwitch.Check.RESTORED);
            assertThat(s.retake()).isTrue();
            assertThat(on()).isFalse();
            assertThat(s.retake()).isFalse();
            assertThat(check(s)).isEqualTo(DbleSwitch.Check.FREE);
        }
        s.back();
        assertThat(on()).isTrue();
    }

    /** A module that runs from one picture to the next: each had a DBLE of its own, and one mark for all of them gave the last one what the first one had. */
    @Test
    void everyPictureKeepsItsOwn() {
        pictures.put(2, false);
        DbleSwitch s = installed();
        for (picture = 0; picture < 4; picture++) {
            if (check(s) == DbleSwitch.Check.RESTORED) s.retake();
            else s.off();
            assertThat(on()).isFalse();
        }
        for (picture = 3; picture >= 0; picture--) {
            s.back();
            assertWithMessage("" + picture).that(on()).isEqualTo(picture != 2);
        }
        assertThat(s.owed()).isFalse();
    }

    @Test
    void whatTheUserTurnsOnStaysOnAndTheModuleWaits() {
        DbleSwitch s = installed();
        s.off();
        on(true);
        s.user(true);
        assertThat(check(s)).isEqualTo(DbleSwitch.Check.PAUSE);
        int before = writes;
        assertThat(s.retake()).isFalse();
        assertThat(writes).isEqualTo(before);
        s.back();
        assertWithMessage("also when nobody holds it any more").that(check(s)).isEqualTo(DbleSwitch.Check.PAUSE);
        on(false);
        assertThat(check(s)).isEqualTo(DbleSwitch.Check.FREE);
        on(true);
        assertThat(check(s)).isEqualTo(DbleSwitch.Check.FREE);
    }

    @Test
    void whatTheUserTurnsOffStaysOff() {
        DbleSwitch s = installed();
        s.off();
        s.user(false);
        assertThat(check(s)).isEqualTo(DbleSwitch.Check.FREE);
        on(true);
        assertWithMessage("it is the vendor's").that(check(s)).isEqualTo(DbleSwitch.Check.RESTORED);
        on(false);
        s.back();
        assertThat(on()).isFalse();
        s.user(true);
        on(true);
        assertWithMessage("nobody held it").that(check(s)).isEqualTo(DbleSwitch.Check.FREE);
        assertThat(s.retake()).isFalse();
        assertThat(on()).isTrue();
    }

    /** The app starts anew: the pause of the user was about the hold of before. */
    @Test
    void aStartForgetsThePause() {
        DbleSwitch s = installed();
        s.off();
        on(true);
        s.user(true);
        s.install(() -> vendor);
        assertThat(check(s)).isEqualTo(DbleSwitch.Check.RESTORED);
    }

    // ------------------------------------------------------------------ how strong it is
    @Test
    void theStrengthIsTheRowOfTheFirmwareOrTheFileOfTheVendor() {
        int[] level = {3};
        boolean[] row = {true};
        String[] file = {"[COMMON]\ntype = 2;\nforce_level = 3;\n"};
        time = 0;
        DbleStrength s = new DbleStrength(() -> {
            if (!row[0]) throw new IllegalStateException("not on this firmware");
            return level[0];
        }, () -> file[0], () -> time);
        assertThat(s.get()).isEqualTo("high");
        level[0] = 1;
        time = 500;
        assertWithMessage("asked once in a second").that(s.get()).isEqualTo("high");
        time = 1_000;
        assertThat(s.get()).isEqualTo("low");
        level[0] = 2;
        time = 2_000;
        assertThat(s.get()).isEqualTo("low");
        row[0] = false;
        time = 3_000;
        assertThat(s.get()).isEqualTo("high");
    }

    @Test
    void onlyAForcedLevelOfTheOldKindIsKnown() {
        assertThat(DbleStrength.forced("[COMMON]\ntype = 2;\noff_mode = 0;\nforce_level = 1;\n")).isEqualTo("low");
        for (String none : new String[] {"[COMMON]\ntype = 2;\nresponse_time = 7;\n", "[COMMON]\ntype = 3;\nforce_level = 3;\n",
                "# force_level = 3;\ntype = 2;\nforce_level_x = 3;\n"}) {
            assertWithMessage(none).that(DbleStrength.forced(none)).isEmpty();
        }
        String[] path = {null};
        assertThat(DbleStrength.vendorIni("G0111", p -> { path[0] = p; return "ini"; })).isEqualTo("ini");
        assertThat(path[0]).endsWith("/G0111/dlp/dynamicBlack.ini");
        for (String none : new String[] {"", null}) assertThat(DbleStrength.vendorIni(none, p -> "ini")).isNull();
    }
}
