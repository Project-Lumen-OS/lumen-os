// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

import static com.google.common.truth.Truth.assertWithMessage;

import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.Test;

/** {@link Outcome}: the result after a restart and the gate's verdict. */
public final class OutcomeTest {
    private static final String OLD = "lumen-1.0.0-101", NEW = "lumen-1.0.1-102", OTHER = "lumen-1.0.1-dev";
    private static final BooleanSupplier NO_REBOOT = () -> false, NEEDS_REBOOT = () -> true;
    private static final BooleanSupplier NOT_ASKED = () -> { throw new AssertionError("update_engine asked"); };

    private static BootVerdict boot(String target, String from, String now, String nowVersion,
            boolean ready, boolean installing, String ota, BooleanSupplier reboot) {
        return Outcome.afterBoot(target, from, "1.0.1", now, nowVersion, ready, installing, ota, reboot);
    }

    @Test
    void theBuildThatRunsAfterTheRestart() {
        // ---- update running
        assertWithMessage("ok").that(boot(NEW, OLD, NEW, "1.0.1", true, false, "pending", NOT_ASKED)).isEqualTo(BootVerdict.OK);
        assertWithMessage("ok, gate merging").that(boot(NEW, OLD, NEW, "1.0.1", true, false, "merging", NOT_ASKED)).isEqualTo(BootVerdict.OK);
        assertWithMessage("ok after an install cut short of onComplete")
                .that(boot(NEW, OLD, NEW, "1.0.1", false, true, "marked", NOT_ASKED)).isEqualTo(BootVerdict.OK);
        assertWithMessage("unhealthy already at boot")
                .that(boot(NEW, OLD, NEW, "1.0.1", true, false, "unhealthy", NOT_ASKED)).isEqualTo(BootVerdict.UNHEALTHY);
        // ---- 1.0.0's mistake: 'rolledback' published on the NEW slot is never "restored"
        assertWithMessage("rolledback on the new slot")
                .that(boot(NEW, OLD, NEW, "1.0.1", true, false, "rolledback", NOT_ASKED)).isEqualTo(BootVerdict.OK);
        assertWithMessage("manifest build id differs, version runs")
                .that(boot(NEW, OLD, OTHER, "1.0.1", true, false, "rolledback", NOT_ASKED)).isEqualTo(BootVerdict.OK);
        assertWithMessage("neither build runs")
                .that(boot(NEW, OLD, OTHER, "1.0.2", true, false, "rolledback", NO_REBOOT)).isEqualTo(BootVerdict.OTHER);
        assertWithMessage("neither build runs, READY")
                .that(boot(NEW, OLD, OTHER, "1.0.2", true, false, "none", NO_REBOOT)).isEqualTo(BootVerdict.OTHER);
        // ---- really rolled back: the starting build runs again
        assertWithMessage("gate rollback").that(boot(NEW, OLD, OLD, "1.0.0", true, false, "rolledback", NO_REBOOT)).isEqualTo(BootVerdict.ROLLED_BACK);
        assertWithMessage("switch undone, READY")
                .that(boot(NEW, OLD, OLD, "1.0.0", true, false, "none", NO_REBOOT)).isEqualTo(BootVerdict.ROLLED_BACK);
        assertWithMessage("from unknown (old prefs)")
                .that(boot(NEW, "", OLD, "1.0.0", true, false, "rolledback", NO_REBOOT)).isEqualTo(BootVerdict.ROLLED_BACK);
        assertWithMessage("still waiting for the restart")
                .that(boot(NEW, OLD, OLD, "1.0.0", true, false, "none", NEEDS_REBOOT)).isEqualTo(BootVerdict.NONE);
    }

    @Test
    void anInstallThatDidNotEnd() {
        // ---- install states
        assertWithMessage("stale pending").that(boot(NEW, OLD, OLD, "1.0.0", false, false, "none", NOT_ASKED)).isEqualTo(BootVerdict.STALE);
        assertWithMessage("install cut by a restart")
                .that(boot(NEW, OLD, OLD, "1.0.0", false, true, "none", NEEDS_REBOOT)).isEqualTo(BootVerdict.INTERRUPTED);
        assertWithMessage("install cut short, then the gate went back")
                .that(boot(NEW, OLD, OLD, "1.0.0", false, true, "rolledback", NO_REBOOT)).isEqualTo(BootVerdict.ROLLED_BACK);
        assertWithMessage("installing, nothing pending")
                .that(boot("", "", OLD, "1.0.0", false, true, "none", NOT_ASKED)).isEqualTo(BootVerdict.INTERRUPTED);
        assertWithMessage("nothing pending").that(boot("", "", NEW, "1.0.1", false, false, "rolledback", NOT_ASKED)).isEqualTo(BootVerdict.NONE);
        assertWithMessage("nothing pending, unhealthy")
                .that(boot("", "", NEW, "1.0.1", false, false, "unhealthy", NOT_ASKED)).isEqualTo(BootVerdict.NONE);
    }

    @Test
    void theVerdictOfTheGate() {
        // ---- the gate's verdict
        assertWithMessage("gate unhealthy").that(Outcome.afterGate("unhealthy", "zygote not running", false, false)).isEqualTo(GateVerdict.PROBLEM);
        assertWithMessage("gate merging").that(Outcome.afterGate("merging", "", false, false)).isEqualTo(GateVerdict.FINE);
        assertWithMessage("gate marked").that(Outcome.afterGate("marked", "", false, true)).isEqualTo(GateVerdict.FINE);
        assertWithMessage("gate off").that(Outcome.afterGate("none", "", false, false)).isEqualTo(GateVerdict.FINE);
        assertWithMessage("gate marked, health still running").that(Outcome.afterGate("marked", "", true, false)).isEqualTo(GateVerdict.WAIT);
        assertWithMessage("gate pending").that(Outcome.afterGate("pending", "", false, false)).isEqualTo(GateVerdict.WAIT);
        assertWithMessage("gate rolling back").that(Outcome.afterGate("rollback", "", false, false)).isEqualTo(GateVerdict.WAIT);
        assertWithMessage("gate pending at the end").that(Outcome.afterGate("pending", "", false, true)).isEqualTo(GateVerdict.FINE);
        assertWithMessage("refused rollback at the end")
                .that(Outcome.afterGate("pending", "no rollback: the snapshot merge has started", false, true)).isEqualTo(GateVerdict.PROBLEM);
    }

    @Test
    void rolledBackAfterItStarted() {
        // ---- the gate rolled the update back after it had started (no pending record any more)
        assertWithMessage("rolled back after the start").that(Outcome.rolledBackLater("1.0.1", "rolledback", "1.0.0")).isTrue();
        assertWithMessage("no first boot watched").that(Outcome.rolledBackLater("", "rolledback", "1.0.0")).isFalse();
        assertWithMessage("'rolledback' on the update's own version (1.0.0's mistake)")
                .that(Outcome.rolledBackLater("1.0.1", "rolledback", "1.0.1")).isFalse();
        assertWithMessage("watched, no rollback").that(Outcome.rolledBackLater("1.0.1", "none", "1.0.0")).isFalse();
        assertWithMessage("watched, marked").that(Outcome.rolledBackLater("1.0.1", "marked", "1.0.1")).isFalse();
    }

    @Test
    void whatBelongsToAnotherBuild() {
        // ---- a recorded result belongs to the build it was recorded on
        // a saved offer not newer than the running build is a downgrade: 1.0.11-beta15 kept after 1.1.0-beta1 came by adb
        assertWithMessage("offer older than running").that(Outcome.offerStale(1001115, 1010001)).isTrue();
        assertWithMessage("offer equal to running").that(Outcome.offerStale(1010001, 1010001)).isTrue();
        assertWithMessage("offer newer than running").that(Outcome.offerStale(1010002, 1010001)).isFalse();
        assertWithMessage("no offer").that(Outcome.offerStale(-1, 1010001)).isFalse();
        assertWithMessage("an offer with the version code 0").that(Outcome.offerStale(0, 1010001)).isTrue();
        assertWithMessage("no result").that(Outcome.resultStale("", "", NEW)).isFalse();
        assertWithMessage("ok on its build").that(Outcome.resultStale("ok:1.0.1", NEW, NEW)).isFalse();
        assertWithMessage("unhealthy on its build").that(Outcome.resultStale("unhealthy:1.0.1", NEW, NEW)).isFalse();
        assertWithMessage("restored on the restored build").that(Outcome.resultStale("rollback:1.0.0", OLD, OLD)).isFalse();
        assertWithMessage("1.0.0 updater's 'restored' (no build) on the new slot").that(Outcome.resultStale("rollback:1.0.0", "", NEW)).isTrue();
        assertWithMessage("restored, then the update runs").that(Outcome.resultStale("rollback:1.0.0", OLD, NEW)).isTrue();
        assertWithMessage("ok, then rolled back after the result").that(Outcome.resultStale("ok:1.0.1", NEW, OLD)).isTrue();
    }

    @Test
    void readyRightAfterTheRestart() {
        // ---- the provider's READY right after the restart (before BootReceiver.evaluate stored IDLE)
        assertWithMessage("ready stale on the new build").that(Outcome.readyStale(true, "b5", "b4", "1.0.8-beta5", "b5", "1.0.8-beta5")).isTrue();
        assertWithMessage("ready stale by version").that(Outcome.readyStale(true, "x", "b4", "1.0.8-beta5", "b5", "1.0.8-beta5")).isTrue();
        assertWithMessage("ready before the restart").that(Outcome.readyStale(true, "b5", "b4", "1.0.8-beta5", "b4", "1.0.8-beta4")).isFalse();
        assertWithMessage("ready, nothing pending").that(Outcome.readyStale(true, "", "", "", "b5", "1.0.8-beta5")).isFalse();
        assertWithMessage("not ready").that(Outcome.readyStale(false, "b5", "b4", "1.0.8-beta5", "b5", "1.0.8-beta5")).isFalse();
        assertWithMessage("rolled back to the old build").that(Outcome.readyStale(true, "b5", "b4", "1.0.8-beta5", "b4", "1.0.8-beta4")).isFalse();
    }

    @Test
    void reasons() {
        // ---- reasons (lumen_ota.sh health_ok / mark / rollback)
        assertWithMessage("why empty").that(Outcome.why("")).isEqualTo(GateReason.NONE);
        assertWithMessage("why null").that(Outcome.why(null)).isEqualTo(GateReason.NONE);
        assertWithMessage("why system_server").that(Outcome.why("system_server restarted (3)")).isEqualTo(GateReason.RESTARTED);
        assertWithMessage("why zygote").that(Outcome.why("zygote not running")).isEqualTo(GateReason.SERVICE);
        assertWithMessage("why surfaceflinger").that(Outcome.why("surfaceflinger not running")).isEqualTo(GateReason.SERVICE);
        assertWithMessage("why gmpf").that(Outcome.why("gmpf_main (lamp/fans) not running")).isEqualTo(GateReason.LAMP);
        assertWithMessage("why mark").that(Outcome.why("healthy, but markBootSuccessful failed (boot HAL)")).isEqualTo(GateReason.CONFIRM);
        assertWithMessage("why no rollback").that(Outcome.why("no rollback: slot _b is not bootable")).isEqualTo(GateReason.NO_ROLLBACK);
        assertWithMessage("why other").that(Outcome.why("something new")).isEqualTo(GateReason.OTHER);
    }

    @Test
    void theStateOfAnotherBoot() {
        // ---- 2026-11-04: state of another boot
        assertWithMessage("ready, same boot").that(Outcome.staleBootState("READY", "b1", "b1")).isFalse();
        assertWithMessage("ready, other boot").that(Outcome.staleBootState("READY", "b0", "b1")).isTrue();
        assertWithMessage("ready, saved by 1.0.7 (no boot)").that(Outcome.staleBootState("READY", "", "b1")).isTrue();
        assertWithMessage("installing, other boot").that(Outcome.staleBootState("INSTALLING", "b0", "b1")).isTrue();
        assertWithMessage("downloaded never stale").that(Outcome.staleBootState("DOWNLOADED", "", "b1")).isFalse();
        assertWithMessage("boot id unreadable").that(Outcome.staleBootState("READY", "b0", null)).isFalse();
        assertWithMessage("check error keeps downloaded").that(Outcome.keepOnCheckError("DOWNLOADED")).isTrue();
        assertWithMessage("check error keeps paused").that(Outcome.keepOnCheckError("PAUSED")).isTrue();
        assertWithMessage("check error after idle").that(Outcome.keepOnCheckError("IDLE")).isFalse();
        assertWithMessage("check error keeps a found offer").that(Outcome.keepOnCheckError("AVAILABLE")).isTrue();
        assertWithMessage("check error keeps a running download").that(Outcome.keepOnCheckError("DOWNLOADING")).isTrue();
        assertWithMessage("check error after an error").that(Outcome.keepOnCheckError("ERROR")).isFalse();
        assertWithMessage("check error while checking").that(Outcome.keepOnCheckError("CHECKING")).isFalse();
        assertWithMessage("error -1").that(Outcome.installError(-1)).isEqualTo(InstallError.UNKNOWN);
        assertWithMessage("error -2").that(Outcome.installError(-2)).isEqualTo(InstallError.UNKNOWN);
        assertWithMessage("error 0").that(Outcome.installError(0)).isEqualTo(InstallError.CODE);
        assertWithMessage("error 51").that(Outcome.installError(51)).isEqualTo(InstallError.DOWNGRADE);
        assertWithMessage("error 60").that(Outcome.installError(60)).isEqualTo(InstallError.SPACE);
        assertWithMessage("error 7").that(Outcome.installError(7)).isEqualTo(InstallError.CODE);
        // code 20 after the second try: a partition the install copies changed under it, said in plain words
        assertWithMessage("error 20").that(Outcome.installError(20)).isEqualTo(InstallError.CHANGED);
        assertWithMessage("error 15").that(Outcome.installError(15)).isEqualTo(InstallError.CODE);
    }
}
