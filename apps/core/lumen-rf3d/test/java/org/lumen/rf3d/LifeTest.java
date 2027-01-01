// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.rf3d;

import static com.google.common.truth.Truth.assertThat;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.lumen.rf3d.Glasses.Fault;
import org.lumen.rf3d.Glasses.Look;
import org.lumen.rf3d.Glasses.State;
import org.lumen.rf3d.Glasses.Wish;

import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/** Whatever happens on the way, the remote of the projector gets its Bluetooth back, and a chip that we do not know is never written. */
class LifeTest {
    private static final Wish PLACE = new Wish(true, false, -5_500, false, 1_200), ON = new Wish(true, true, -5_500, false, 1_200);
    private static final String MARK = "mark " + World.SERVICE, UNMARK = "mark ", RESTART = "restart " + World.SERVICE;
    private World w = new World();

    private static Look failed(Fault f) { return new Look(State.FAILED, f); }

    private void broadcasts() {
        w.life.want(ON);
        assertThat(w.comes(State.ON, 60_000)).isTrue();
        assertThat(w.sends).isTrue();
        w.go(100);
        w.steps();
    }

    private void gaveItBack() {
        assertThat(w.vendorHasItsPlace()).isTrue();
        assertThat(w.remote()).isTrue();
        assertThat(w.mark).isEmpty();
        assertThat(w.sends).isFalse();
    }

    /** Whatever a test has done: nobody keeps the projector from its sleep for ever, and no restart of Bluetooth was left alone with one. */
    @AfterEach void theSleepIsFree() throws InterruptedException {
        w.sleep(2_000);
        assertThat(w.held()).isFalse();
        assertThat(w.risky).isFalse();
    }

    private static int u16(byte[] m, int at) { return (m[at] & 255) | (m[at + 1] & 255) << 8; }

    // ------------------------------------------------------------------ the way there and back

    @Test void thePlaceIsTakenInItsOrderAndGivenBack() {
        w.life.want(PLACE);
        assertThat(w.life.look().state()).isEqualTo(State.STARTING);
        assertThat(w.comes(State.READY, 60_000)).isTrue();
        assertThat(w.steps()).containsExactly("load", MARK, "stand", "bluetooth").inOrder();
        assertThat(w.remote()).isTrue();
        // nothing of ours goes to the chip while nobody broadcasts
        int before = w.heard.size();
        w.go(60_000);
        assertThat(w.heard).hasSize(before);
        w.life.want(Wish.NOTHING);
        w.go(20_000);
        assertThat(w.steps()).containsExactly("give", "bluetooth", UNMARK).inOrder();
        assertThat(w.looks).containsExactly(new Look(State.STARTING, null), new Look(State.READY, null), Look.OFF).inOrder();
        gaveItBack();
    }

    @Test void theBroadcastComesAndGoesWithoutARestartOfBluetooth() {
        broadcasts();
        assertThat(w.codes()).containsAtLeast(Display.KEEP_ADDRESS, Display.BROADCAST_DATA, Display.BROADCAST, Display.TRAIN_START).inOrder();
        for (int i = 0; i < 3; i++) {
            w.life.want(PLACE);
            assertThat(w.comes(State.READY, 2_000)).isTrue();
            w.go(1_000);
            assertThat(w.sends).isFalse();
            w.life.want(ON);
            assertThat(w.life.look().state()).isEqualTo(State.STARTING);
            assertThat(w.comes(State.ON, 10_000)).isTrue();
        }
        assertThat(w.steps()).isEmpty();
    }

    @Test void theSameWishChangesNothing() {
        broadcasts();
        int looks = w.looks.size();
        w.life.want(new Wish(true, true, -5_500, false, 1_200));
        w.go(30_000);
        assertThat(w.looks).hasSize(looks);
        assertThat(w.steps()).isEmpty();
    }

    /** The message names a moment, on the clock of the chip, at which a pair of pictures begins. */
    private double syncUs() {
        byte[] m = w.last(Display.BROADCAST_DATA);
        long slot = (m[6] & 255L) | (m[7] & 255L) << 8 | (m[8] & 255L) << 16 | (m[9] & 255L) << 24;
        return slot * 625.0 + u16(m, 10);
    }

    @Test void swapMovesByHalfAPairAndTheNumbersComeWithTheNextMessage() {
        broadcasts();
        w.go(20_000);
        double pair = 2 * 8_333, before = syncUs();             // as the screen of the test has it
        w.life.want(new Wish(true, true, -5_500, true, 2_000));
        w.go(600);
        double moved = Math.IEEEremainder(syncUs() - before, pair * (1 - 8e-6));
        assertThat(Math.abs(moved)).isWithin(30).of(pair / 2);
        assertThat(u16(w.last(Display.BROADCAST_DATA), 12)).isEqualTo(2_000);
        w.life.want(new Wish(true, true, -4_500, false, 500));
        w.go(600);
        assertThat(Math.IEEEremainder(syncUs() - before, pair * (1 - 8e-6))).isWithin(40).of(1_000);
        assertThat(w.life.look().state()).isEqualTo(State.ON);
        assertThat(w.steps()).isEmpty();
    }

    /** The glasses count a pair in 15 bits of microseconds. */
    @Test void aFilmOf24HertzGetsNoMessage() {
        w.hertz = 24;
        w.life.want(ON);
        assertThat(w.comes(State.ON, 60_000)).isFalse();
        assertThat(w.codes()).doesNotContain(Display.BROADCAST_DATA);
        w.hertz = 60;
        assertThat(w.comes(State.ON, 20_000)).isTrue();
    }

    @Test void whoChangesHisMindOnTheWayGetsItBack() {
        w.life.want(ON);
        w.go(60_000, () -> w.did.contains("bluetooth"));
        w.life.want(Wish.NOTHING);
        w.go(30_000);
        assertThat(w.life.look()).isEqualTo(Look.OFF);
        gaveItBack();
    }

    // ------------------------------------------------------------------ what does not work

    @Test void anotherFirmwareCostsNothing() {
        w.program = Chip.Program.OTHER_FIRMWARE;
        w.life.want(ON);
        w.go(120_000);
        assertThat(w.life.look()).isEqualTo(new Look(State.OTHER_FIRMWARE, null));
        assertThat(w.did).containsExactly("look");
        gaveItBack();
    }

    @Test void anOlderProgramWaitsForARestartOfTheProjector() {
        w.program = Chip.Program.OLDER;
        w.life.want(ON);
        w.go(120_000);
        assertThat(w.life.look()).isEqualTo(failed(Fault.RESTART));
        assertThat(w.did).containsExactly("look");
    }

    @Test void aChipThatIsNotThereIsAskedAgain() {
        w.program = Chip.Program.NO_CHIP;
        w.life.want(ON);
        w.go(31_000);
        assertThat(w.life.look()).isEqualTo(failed(Fault.NO_CHIP));
        assertThat(w.did).containsExactly("look", "look", "look", "look", "look", "look", "look");
        w.program = Chip.Program.STOCK;
        assertThat(w.comes(State.ON, 60_000)).isTrue();
    }

    @Test void aProgramThatDoesNotReadBackIsTriedTwice() {
        w.keeps = false;
        w.life.want(ON);
        w.go(120_000);
        assertThat(w.life.look()).isEqualTo(failed(Fault.CHIP));
        assertThat(w.steps()).containsExactly("load", "load");
    }

    @Test void withoutACertainNameOfTheServiceNothingIsTaken() {
        w.service = null;
        w.life.want(ON);
        w.go(60_000);
        assertThat(w.life.look()).isEqualTo(failed(Fault.SERVICE));
        assertThat(w.steps()).isEmpty();
    }

    @Test void aMarkThatIsNotKeptEndsIt() {
        w.markKept = false;
        w.life.want(ON);
        w.go(60_000);
        assertThat(w.life.look()).isEqualTo(failed(Fault.SERVICE));
        assertThat(w.steps()).containsExactly("load", MARK, UNMARK).inOrder();
        gaveItBack();
    }

    @Test void anUnknownServiceOrAnExceptionEndsIt() {
        w.frozen = false;
        w.life.want(ON);
        w.go(60_000);
        assertThat(w.life.look()).isEqualTo(failed(Fault.SERVICE));
        assertThat(w.steps()).containsExactly("load", MARK, UNMARK).inOrder();
        w = new World();
        w.standThrows = new IllegalStateException("no");
        w.life.want(ON);
        w.go(60_000);
        assertThat(w.life.look()).isEqualTo(failed(Fault.SERVICE));
        assertThat(w.steps()).containsExactly("load", MARK, "stand", UNMARK).inOrder();
        gaveItBack();
    }

    @Test void whateverBreaksThePlaceGoesBack() {
        broadcasts();
        w.lookThrows = new IllegalStateException("nobody has thought of this");
        w.go(60_000);
        assertThat(w.life.look()).isEqualTo(failed(Fault.SERVICE));
        assertThat(w.steps()).containsExactly("give", "bluetooth", UNMARK).inOrder();
        gaveItBack();
        w = new World();
        w.bluetoothThrows = new IllegalStateException("nor of this");
        w.life.want(ON);
        w.go(20_000);
        assertThat(w.life.look()).isEqualTo(failed(Fault.SERVICE));
        assertThat(w.mark).isEqualTo(World.SERVICE);
        w.bluetoothThrows = null;
        w.go(60_000);
        gaveItBack();
    }

    /** The wrong name would mean that nobody could bring the service back. */
    @Test void aServiceThatCallsFromAnotherProcessIsGivenItsPlaceBack() {
        w.caller = World.INIT + 1;
        w.life.want(ON);
        w.go(60_000);
        assertThat(w.life.look()).isEqualTo(failed(Fault.SERVICE));
        assertThat(w.steps()).containsExactly("load", MARK, "stand", "bluetooth", "give", "bluetooth", UNMARK).inOrder();
        gaveItBack();
    }

    @Test void aChipThatRefusesTheAddressOrTheBroadcastEndsIt() {
        w.keepStatus = 0x0c;
        w.life.want(PLACE);
        w.go(60_000);
        assertThat(w.life.look()).isEqualTo(failed(Fault.CHIP));
        gaveItBack();
        w = new World();
        w.broadcastStatus = 0x12;
        w.life.want(PLACE);
        assertThat(w.comes(State.READY, 60_000)).isTrue();
        w.life.want(ON);
        w.go(60_000);
        assertThat(w.life.look()).isEqualTo(failed(Fault.CHIP));
        gaveItBack();
    }

    @Test void aChipThatSaysNothingEndsIt() {
        w.life.want(PLACE);
        w.answers = false;
        w.go(60_000);
        assertThat(w.life.look()).isEqualTo(failed(Fault.CHIP));
        w.answers = true;
        gaveItBack();
    }

    /** Each try costs the remote, so it is not tried for ever, and the vendor has its place in between. */
    @Test void aBluetoothThatDoesNotComeIsNotRestartedForEver() {
        w.bluetoothComes = false;
        w.life.want(ON);
        w.go(40_000);
        assertThat(w.life.look()).isEqualTo(failed(Fault.BLUETOOTH));
        assertThat(w.mark).isEqualTo(World.SERVICE);
        w.bluetoothComes = true;
        w.go(60_000);
        assertThat(w.remote()).isTrue();
        assertThat(w.comes(State.ON, 120_000)).isTrue();
    }

    @Test void aFailureStaysUntilSomebodyLetsGo() {
        w.keeps = false;
        w.life.want(ON);
        w.go(30_000);
        w.steps();
        w.keeps = true;
        w.life.want(ON);
        w.life.want(new Wish(true, true, 0, true, 500));
        w.go(30_000);
        assertThat(w.life.look()).isEqualTo(failed(Fault.CHIP));
        assertThat(w.steps()).isEmpty();
        // both before the engine has looked
        w.life.want(Wish.NOTHING);
        w.life.want(ON);
        assertThat(w.comes(State.ON, 60_000)).isTrue();
    }

    @Test void lettingGoAndTakingAtOnceKeepsWhatIsThere() {
        broadcasts();
        w.life.want(Wish.NOTHING);
        w.life.want(ON);
        w.go(20_000);
        assertThat(w.life.look().state()).isEqualTo(State.ON);
        assertThat(w.steps()).isEmpty();
    }

    // ------------------------------------------------------------------ what starts anew under it

    @Test void aChipThatStartsAnewGetsItsProgramAndTheCommandsAgain() {
        broadcasts();
        int before = w.heard.size();
        w.chipRestarts();
        w.go(6_000);
        assertThat(w.life.look().state()).isEqualTo(State.STARTING);
        assertThat(w.comes(State.ON, 20_000)).isTrue();
        assertThat(w.sends).isTrue();
        assertThat(w.codes().subList(before, w.heard.size())).containsAtLeast(Display.KEEP_ADDRESS, Display.BROADCAST_DATA, Display.BROADCAST, Display.TRAIN_START).inOrder();
        assertThat(w.steps()).containsExactly("load");
        assertThat(w.remote()).isTrue();
    }

    @Test void aChipThatStartsAnewAgainAndAgainIsLeftAlone() {
        broadcasts();
        for (int i = 0; i < 3; i++) {
            w.chipRestarts();
            w.go(7_000);
            assertThat(w.comes(State.ON, 20_000)).isTrue();
        }
        w.steps();
        w.chipRestarts();
        w.go(60_000);
        assertThat(w.life.look()).isEqualTo(failed(Fault.CHIP));
        gaveItBack();
        // what may have made it fall is not written once more
        assertThat(w.steps()).containsExactly("give", "bluetooth", UNMARK).inOrder();
        assertThat(w.program).isEqualTo(Chip.Program.STOCK);
    }

    @Test void aChipThatIsAwayForLongIsNamedAndHeals() {
        broadcasts();
        w.program = Chip.Program.NO_CHIP;
        w.sends = false;
        w.go(10_000);
        assertThat(w.life.look().state()).isEqualTo(State.STARTING);
        w.go(40_000);
        assertThat(w.life.look()).isEqualTo(failed(Fault.NO_CHIP));
        w.program = Chip.Program.STOCK;
        assertThat(w.comes(State.ON, 30_000)).isTrue();
        assertThat(w.steps()).containsExactly("load");
    }

    @Test void aBroadcastThatHasEndedByItselfIsStartedAgain() {
        broadcasts();
        w.go(15_000);
        w.sends = false;
        w.go(15_000);
        assertThat(w.sends).isTrue();
        assertThat(w.steps()).isEmpty();
    }

    @Test void afterARestartOfAndroidsBluetoothItGoesOn() {
        broadcasts();
        w.bluetoothFalls();
        w.go(500);
        assertThat(w.life.look().state()).isEqualTo(State.STARTING);
        assertThat(w.comes(State.ON, 20_000)).isTrue();
        assertThat(w.sends).isTrue();
        assertThat(w.steps()).isEmpty();
        assertThat(w.screens).isEqualTo(1);
    }

    /** Android gives up after some tries of its own. The setting is on, so the user waits for his remote and nobody else would bring it back. */
    @Test void aBluetoothThatStaysAwayIsBroughtBack() {
        broadcasts();
        w.returns = false;
        w.bluetoothFalls();
        w.go(25_000);
        assertThat(w.life.look().state()).isEqualTo(State.STARTING);
        w.go(15_000);
        assertThat(w.life.look()).isEqualTo(failed(Fault.BLUETOOTH));
        assertThat(w.steps()).containsExactly("give", "bluetooth", UNMARK).inOrder();
        gaveItBack();
        assertThat(w.comes(State.ON, 90_000)).isTrue();
        // and while the chip is away it is tried until it works
        w.steps();
        w.program = Chip.Program.NO_CHIP;
        w.bluetoothComes = false;
        w.bluetoothFalls();
        w.go(300_000);
        assertThat(w.remote()).isFalse();
        assertThat(w.mark).isEqualTo(World.SERVICE);
        w.program = Chip.Program.STOCK;
        w.bluetoothComes = true;
        w.go(310_000);
        assertThat(w.remote()).isTrue();
        assertThat(w.comes(State.ON, 90_000)).isTrue();
    }

    /** It may be the broadcast that makes it fall, and the remote is gone each time. */
    @Test void afterTheFourthFallBluetoothIsLeftAlone() {
        broadcasts();
        for (int i = 0; i < 3; i++) {
            w.bluetoothFalls();
            w.go(500);
            assertThat(w.comes(State.ON, 20_000)).isTrue();
        }
        assertThat(w.steps()).isEmpty();
        w.bluetoothFalls();
        w.go(60_000);
        assertThat(w.life.look()).isEqualTo(failed(Fault.SERVICE));
        assertThat(w.steps()).containsExactly("give", "bluetooth", UNMARK).inOrder();
        gaveItBack();
    }

    /** A user who switches it off and on makes it no failure, however often. */
    @Test void whatTheUserSwitchesIsNoFall() {
        broadcasts();
        for (int i = 0; i < 6; i++) {
            w.userSwitches(false);
            w.go(40_000);
            w.userSwitches(true);
            assertThat(w.comes(State.ON, 20_000)).isTrue();
        }
        assertThat(w.steps()).isEmpty();
    }

    /** The chip sends, and only its word for it came too late. */
    @Test void aLateAnswerIsNotWaitedForForEver() {
        w.slowUs = 600_000;
        w.life.want(ON);
        w.go(60_000, () -> w.sends);
        w.go(1_000);
        assertThat(w.life.look().state()).isEqualTo(State.STARTING);
        assertThat(w.comes(State.ON, 16_000)).isTrue();
        assertThat(w.codes().stream().filter(c -> c == Display.BROADCAST).count()).isEqualTo(1);
    }

    /** Bluetooth that the user has switched off is his. */
    @Test void weNeverSwitchBluetoothOn() {
        broadcasts();
        w.userSwitches(false);
        w.go(1_000);
        assertThat(w.life.look()).isEqualTo(failed(Fault.BLUETOOTH));
        w.go(60_000);
        assertThat(w.bluetoothOn()).isFalse();
        assertThat(w.steps()).isEmpty();
        w.userSwitches(true);
        assertThat(w.comes(State.ON, 20_000)).isTrue();
        w.userSwitches(false);
        w.life.want(Wish.NOTHING);
        w.go(60_000);
        assertThat(w.bluetoothOn()).isFalse();
        assertThat(w.steps()).containsExactly("give", UNMARK).inOrder();
        w.life.want(ON);
        w.go(20_000);
        assertThat(w.life.look()).isEqualTo(failed(Fault.BLUETOOTH));
        assertThat(w.steps()).isEmpty();
        w.userSwitches(true);
        assertThat(w.comes(State.ON, 60_000)).isTrue();
    }

    @Test void theVendorsServiceMayDie() {
        broadcasts();
        w.vendorDies(true);
        w.go(3_000);
        assertThat(w.comes(State.ON, 60_000)).isTrue();
        assertThat(w.steps()).containsExactly(MARK, "stand", "bluetooth").inOrder();
        assertThat(w.remote()).isTrue();
        // the eyes stay the same, for the beat was counted on
        assertThat(w.screens).isEqualTo(1);
        // one that init leaves dead is started by us
        w.vendorDies(false);
        w.go(3_000);
        assertThat(w.comes(State.ON, 90_000)).isTrue();
        assertThat(w.steps()).containsExactly(RESTART, MARK, "stand", "bluetooth").inOrder();
    }

    @Test void afterTheFourthDeathTheVendorKeepsItsPlace() {
        broadcasts();
        for (int i = 0; i < 3; i++) {
            w.vendorDies(true);
            w.go(3_000);
            assertThat(w.comes(State.ON, 60_000)).isTrue();
        }
        w.steps();
        w.vendorDies(true);
        w.go(60_000);
        assertThat(w.life.look()).isEqualTo(failed(Fault.SERVICE));
        assertThat(w.steps()).containsExactly("bluetooth", UNMARK).inOrder();
        gaveItBack();
    }

    @Test void aVendorThatIsDeadWhenItsPlaceGoesBackIsStartedAnew() {
        broadcasts();
        w.vendorDies(false);
        w.life.want(Wish.NOTHING);
        w.go(60_000);
        assertThat(w.steps()).containsExactly("give", RESTART, "bluetooth", UNMARK).inOrder();
        gaveItBack();
    }

    /** What could not be brought back is tried again, and nobody forgets it. */
    @Test void aVendorThatDoesNotComeBackIsNotForgotten() {
        broadcasts();
        w.comesBack = false;
        w.vendorDies(false);
        w.go(90_000);
        assertThat(w.life.look()).isEqualTo(failed(Fault.SERVICE));
        assertThat(w.mark).isEqualTo(World.SERVICE);
        w.comesBack = true;
        w.life.want(Wish.NOTHING);
        w.go(600_000);
        gaveItBack();
    }

    // ------------------------------------------------------------------ the sleep

    /** Bluetooth would be off for the whole sleep, and the remote could not end it. */
    @Test void whoeverFallsAsleepOnTheWayThereKeepsHisRemote() {
        w.loaded = () -> w.awake = false;
        w.life.want(ON);
        w.life.want(PLACE);
        w.go(600_000);
        assertThat(w.steps()).containsExactly("load");
        assertThat(w.remote()).isTrue();
        assertThat(w.held()).isFalse();
        w.loaded = () -> {};
        w.awake = true;
        assertThat(w.comes(State.READY, 30_000)).isTrue();
        assertThat(w.steps()).containsExactly("load", MARK, "stand", "bluetooth").inOrder();
    }

    @Test void nothingGoesBackWhileTheRemoteHasToWakeTheProjector() {
        broadcasts();
        w.awake = false;
        w.life.want(Wish.NOTHING);
        w.go(600_000);
        assertThat(w.steps()).isEmpty();
        assertThat(w.sends).isFalse();
        assertThat(w.remote()).isTrue();
        assertThat(w.held()).isFalse();
        w.awake = true;
        w.go(20_000);
        assertThat(w.steps()).containsExactly("give", "bluetooth", UNMARK).inOrder();
        gaveItBack();
        // without a Bluetooth that works there is nothing to wait for
        broadcasts();
        w.awake = false;
        w.returns = false;
        w.bluetoothFalls();
        w.life.want(Wish.NOTHING);
        w.go(20_000);
        gaveItBack();
    }

    @Test void theChipFallsSilentBeforeTheProjectorSleeps() {
        broadcasts();
        w.awake = false;
        w.life.want(PLACE);
        assertThat(w.held()).isTrue();                           // before anybody has done anything
        w.go(1_900, () -> !w.held());
        assertThat(w.sends).isFalse();
        assertThat(w.held()).isTrue();
        w.go(200);
        assertThat(w.held()).isFalse();
    }

    /** A Core that died in the dark is repaired at once. The glasses come after the wake. */
    @Test void aRepairDoesNotWaitForTheWake() {
        broadcasts();
        w = World.after(w);
        w.awake = false;
        w.life.repair();
        w.life.want(PLACE);
        w.go(30_000);
        assertThat(w.steps()).containsExactly(RESTART, UNMARK).inOrder();
        gaveItBack();
        w.awake = true;
        assertThat(w.comes(State.READY, 30_000)).isTrue();
    }

    // ------------------------------------------------------------------ an earlier process that died with the place

    @Test void withoutAMarkTheRepairTouchesNothing() {
        w.life.repair();
        w.go(60_000);
        assertThat(w.did).isEmpty();
        assertThat(w.looks).isEmpty();
    }

    @Test void theNextCoreBringsTheRemoteBack() {
        broadcasts();
        w = World.after(w);
        assertThat(w.remote()).isFalse();
        w.life.repair();
        w.go(30_000);
        assertThat(w.steps()).containsExactly(RESTART, UNMARK).inOrder();
        gaveItBack();
        assertThat(w.looks).isEmpty();
    }

    /** Right after the death it still says that it is on. Whoever believes that takes the mark away, and nobody helps when it does not come back from its fall. */
    @Test void aBluetoothThatIsAboutToFallIsNotTakenForOneThatWorks() {
        broadcasts();
        w = World.after(w);
        w.returns = false;
        assertThat(w.bluetoothOn()).isTrue();
        w.life.repair();
        w.go(30_000);
        assertThat(w.steps()).containsExactly(RESTART, "bluetooth", UNMARK).inOrder();
        gaveItBack();
    }

    @Test void withAModuleThatIsBackItCostsOneRestartOfBluetooth() {
        broadcasts();
        w = World.after(w);
        w.life.repair();
        w.life.want(ON);
        assertThat(w.comes(State.ON, 60_000)).isTrue();
        assertThat(w.steps()).containsExactly(RESTART, "load", MARK, "stand", "bluetooth").inOrder();
        assertThat(w.mark).isEqualTo(World.SERVICE);
        w.life.want(Wish.NOTHING);
        w.go(60_000);
        gaveItBack();
    }

    /** The module is back and cannot have them: the remote has to come all the same. */
    @Test void theRepairDoesNotHangOnTheChip() {
        broadcasts();
        w = World.after(w);
        w.program = Chip.Program.OTHER_FIRMWARE;
        w.life.repair();
        w.life.want(ON);
        w.go(60_000);
        assertThat(w.life.look()).isEqualTo(new Look(State.OTHER_FIRMWARE, null));
        assertThat(w.steps()).containsExactly(RESTART, UNMARK).inOrder();
        gaveItBack();
    }

    @Test void aRepairThatFailsIsTriedAgain() {
        broadcasts();
        w = World.after(w);
        w.comesBack = false;
        w.life.repair();
        w.go(50_000);
        assertThat(w.steps()).containsExactly(RESTART, RESTART, RESTART);
        assertThat(w.mark).isEqualTo(World.SERVICE);
        w.comesBack = true;
        w.go(60_000);
        gaveItBack();
    }

    // ------------------------------------------------------------------ the projector goes down

    @Test void theWayDownEndsTheBroadcastAndKeepsThePlace() {
        broadcasts();
        w.life.quiet(1_500);
        assertThat(w.sends).isFalse();
        w.life.want(ON);
        w.life.want(Wish.NOTHING);
        w.go(60_000);
        assertThat(w.steps()).isEmpty();
        assertThat(w.mark).isEqualTo(World.SERVICE);
        assertThat(w.sends).isFalse();
    }

    @Test void theWayDownDoesNotWaitForADeadChip() {
        broadcasts();
        w.answers = false;
        long from = w.now();
        w.life.quiet(1_500);
        assertThat((w.now() - from) / 1_000_000).isAtMost(1_600);
    }

    // ------------------------------------------------------------------ with the real thread

    @Test void theThreadWakesWhenSomebodyWantsSomething() throws InterruptedException {
        World still = new World();
        still.program = Chip.Program.OTHER_FIRMWARE;
        Host real = (Host) java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] {Host.class}, (p, m, args) -> {
            if (!m.getName().equals("run")) return m.invoke(still, args);
            Thread t = new Thread((Runnable) args[1], (String) args[0]);
            t.setDaemon(true);
            t.start();
            return null;
        });
        BlockingQueue<Look> heard = new LinkedBlockingQueue<>();
        Life life = new Life(real, still, s -> {}, heard::add);
        for (int i = 0; i < 20; i++) {
            life.want(ON);
            assertThat(heard.poll(1, TimeUnit.MINUTES)).isEqualTo(new Look(State.STARTING, null));
            assertThat(heard.poll(1, TimeUnit.MINUTES)).isEqualTo(new Look(State.OTHER_FIRMWARE, null));
            life.want(Wish.NOTHING);
            assertThat(heard.poll(1, TimeUnit.MINUTES)).isEqualTo(Look.OFF);
        }
        assertThat(List.copyOf(heard)).isEmpty();
    }
}
