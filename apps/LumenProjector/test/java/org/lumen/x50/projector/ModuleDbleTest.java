// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.lumen.projector.dble.DbleLease;
import org.lumen.projector.dble.DbleStrength;
import org.lumen.projector.dble.DbleSwitch;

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
    private final X50ModuleCaps caps = new X50ModuleCaps(null, lease, () -> time, c -> { }, () -> false, () -> "high", () -> "");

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
        assertThat(caps.dble("on", null, "x")).isNull();
    }

    /** Dynamic laser drives the whole light, so nobody else can hold DBLE beside it. */
    @Test
    void anOwnerMakesTheOthersWait() {
        busy("clipguard", null);
        assertThat(busy("laser", OWNER)).isFalse();
        assertThat(busy("clipguard", null)).isTrue();
        assertThat(lease.holds("clipguard")).isFalse();
        caps.dble("back", null, "clipguard");
        caps.dbleGone("clipguard");
        assertThat(sent()).containsExactly("off");
        caps.dbleGone("laser");
        assertThat(sent()).containsExactly("back");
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

    // ------------------------------------------------------------------ the switch under it
    private boolean on = true;
    private String mark = "";
    private int writes;
    private final DbleSwitch.Vendor vendor = new DbleSwitch.Vendor() {
        @Override public boolean on() { return on; }

        @Override public void set(boolean to) {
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
