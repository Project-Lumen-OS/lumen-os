// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.modules;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.lumen.core.CoreCalls;

/** DBLE of the vendor while a Store module drives the light: off as long as one holds it, back as the user had it, and never against the user. */
public final class ModuleDbleTest {
    private static final Map<String, Object> OWNER = Map.of("owner", 1);

    private long time = 10_000;
    private final List<String> sent = new ArrayList<>();
    private final List<Runnable> vendorThread = new ArrayList<>();
    private final DbleLease lease = new DbleLease(new DbleLease.Dble() {
        @Override public void off() {
            sent.add("off");
            time += 7;
        }

        @Override public void back() { sent.add("back"); }
    }, vendorThread::add, () -> time);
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
        }, queue::add, () -> time);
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
        assertWithMessage("somebody holds it").that(queue).isEmpty();
        l.back("guard");
        while (!queue.isEmpty()) queue.remove(0).run();
        owed[0] = false;
        time += 1_000_000;
        l.tick();
        assertThat(queue).isEmpty();
        assertThat(calls).containsExactly("off", "back", "back", "back", "back").inOrder();
    }

    /** An app that died in a hold leaves the mark: the lease of the next one brings DBLE back although nobody has ever held it there. */
    @Test
    void theMarkOfADeadAppIsPaidToo() {
        mark = "1";
        on = false;
        refuses = true;
        DbleSwitch s = installed();
        s.back();
        assertThat(s.owed()).isTrue();
        DbleLease l = new DbleLease(new DbleLease.Dble() {
            @Override public void off() { s.off(); }

            @Override public void back() { s.back(); }

            @Override public boolean owed() { return s.owed(); }
        }, Runnable::run, () -> time);
        l.tick();
        assertThat(on).isFalse();
        assertThat(mark).isEqualTo("1");
        refuses = false;
        time += 2 * DbleLease.RETRY_MS;
        l.tick();
        assertThat(on).isTrue();
        assertThat(mark).isEmpty();
    }

    // ------------------------------------------------------------------ the switch under it
    private boolean on = true, refuses;
    private String mark = "";
    private int writes;
    private final DbleSwitch.Vendor vendor = new DbleSwitch.Vendor() {
        @Override public boolean on() { return on; }

        @Override public void set(boolean to) {
            if (refuses) throw new IllegalStateException("refused");
            on = to;
            writes++;
        }
    };

    private DbleSwitch installed() {
        DbleSwitch s = new DbleSwitch();
        s.install(vendor, new DbleSwitch.Mark() {
            @Override public String get() { return mark; }

            @Override public void set(String v) { mark = v; }
        });
        return s;
    }

    private DbleSwitch.Check check(DbleSwitch s) {
        try {
            return s.check(vendor);
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    /** What the user had is stored before the write, so that it comes back after a crash too. */
    @Test
    void theUsersOwnComesBack() {
        new DbleSwitch().off();
        assertWithMessage("a projector without the row").that(on).isTrue();
        for (boolean users : new boolean[] {true, false}) {
            DbleSwitch s = installed();
            on = users;
            s.off();
            s.off();
            assertThat(on).isFalse();
            assertThat(mark).isEqualTo(users ? "1" : "0");
            s.back();
            assertThat(on).isEqualTo(users);
            assertThat(mark).isEmpty();
        }
    }

    /** At each change of the signal the vendor sets DBLE as it is stored. Taken for the user's choice, that stopped Dynamic laser for good. */
    @Test
    void whatTheVendorTurnsOnByItselfGoesOffAgain() {
        DbleSwitch s = installed();
        assertThat(check(s)).isEqualTo(DbleSwitch.Check.FREE);
        s.off();
        for (int signal = 0; signal < 3; signal++) {
            on = true;
            assertThat(check(s)).isEqualTo(DbleSwitch.Check.RESTORED);
            s.retake();
            assertThat(on).isFalse();
            assertThat(check(s)).isEqualTo(DbleSwitch.Check.FREE);
        }
        s.back();
        assertThat(on).isTrue();
    }

    /** It is on in this picture and was off in the one before: what the vendor has stored for the picture on the screen comes back. */
    @Test
    void theOwnStateOfTheNewPictureComesBack() {
        on = false;
        DbleSwitch s = installed();
        s.off();
        on = true;
        s.retake();
        s.back();
        assertThat(on).isTrue();
    }

    @Test
    void whatTheUserTurnsOnStaysOnAndTheModuleWaits() {
        DbleSwitch s = installed();
        s.off();
        on = true;
        s.user(true);
        assertThat(check(s)).isEqualTo(DbleSwitch.Check.PAUSE);
        int before = writes;
        s.retake();
        assertThat(writes).isEqualTo(before);
        s.back();
        assertWithMessage("also when nobody holds it any more").that(check(s)).isEqualTo(DbleSwitch.Check.PAUSE);
        on = false;
        assertThat(check(s)).isEqualTo(DbleSwitch.Check.FREE);
        on = true;
        assertThat(check(s)).isEqualTo(DbleSwitch.Check.FREE);
    }

    @Test
    void whatTheUserTurnsOffStaysOff() {
        DbleSwitch s = installed();
        s.off();
        s.user(false);
        s.back();
        assertThat(on).isFalse();
        s.user(true);
        on = true;
        assertWithMessage("nobody held it").that(check(s)).isEqualTo(DbleSwitch.Check.FREE);
        s.retake();
        assertThat(on).isTrue();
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
