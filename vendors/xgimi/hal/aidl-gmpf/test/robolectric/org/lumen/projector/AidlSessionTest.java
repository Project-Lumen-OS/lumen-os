// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.os.UserManager;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.junit.Before;
import org.junit.Test;
import org.lumen.hal.AidlTransport;
import org.lumen.hal.GmpfHash;
import org.lumen.hal.HashRule;
import org.lumen.projector.hal.AidlFeatures;
import org.lumen.projector.panel.GmpfCorners;
import org.lumen.projector.power.HeatEvents;
import org.lumen.projector.ui.DialogPanel;
import org.lumen.projector.ui.OverlayHost;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

/**
 * The HAL session of the Z9X HB, recorded: what its gmpf services are asked, in which order and when, from the start of the
 * process (before the user unlocks) to a vendor that died. The order is proven on the firmware of these projectors. A line
 * that changes here changes what a projector does at power-on.
 */
@Config(shadows = FakeServices.class)
public final class AidlSessionTest extends GmpfSession {
    @Before public void process() {
        ReflectionHelpers.<Map<?, ?>>getStaticField(AidlTransport.class, "STATES").clear();
        FakeServices.hash = GmpfHash.HB;
        prop(HashRule.FIRMWARE_PROP, "v6.16.24");
        // another test may have been a model whose hardware is another one
        for (AidlFeatures.F f : AidlFeatures.F.values()) ReflectionHelpers.setField(f, "offByModel", false);
        unlocked(true);
    }

    private void unlocked(boolean yes) { shadowOf(app.getSystemService(UserManager.class)).setUserUnlocked(yes); }

    @Override protected void boot() {
        startProcess();
        prop("init.svc.bootanim", "stopped");
        run(1_000);
        assertThat(hal.isHandshakeDone()).isTrue();
        Vendor.calls();
    }

    @Override protected void report(int type, String value) { FakeServices.event(type, value); }

    @Test public void aBootWaitsForTheAnimationAndForTheUnlock() {
        unlocked(false);
        startProcess();
        run(3_000);
        prop("init.svc.bootanim", "stopped");
        run(2_000);
        assertThat(hal.isHandshakeDone()).isFalse();
        unlocked(true);
        run(1_000);
        assertThat(Vendor.calls()).containsExactly("0 ProjectorFocus 1(callback)", "0 System 33()", "0 System 32(1)", "0 System 36(1)",
                "0 Power 2(0)", "3200 System 32(2)", "5200 Power 2(1)", "5200 ProjectorFocus 8(17)", "5200 System 33()").inOrder();
        assertThat(hal.isHandshakeDone()).isTrue();
        run(60_000);
        assertThat(Vendor.CALLS).isEmpty();
    }

    @Test public void aBootThatIsPastItsAnimationSaysNothingOfIt() {
        prop("init.svc.bootanim", "stopped");
        startProcess();
        assertThat(order()).containsExactly("ProjectorFocus 1(callback)", "System 36(1)", "Power 2(0)", "System 32(2)", "Power 2(1)",
                "ProjectorFocus 8(17)", "System 33()").inOrder();
    }

    @Test public void aProcessThatStartsAgainWithinTheBootRepeatsNothing() {
        boot();
        startProcess();
        assertThat(Vendor.calls()).containsExactly("0 ProjectorFocus 1(callback)", "0 System 33()").inOrder();
        assertThat(hal.isHandshakeDone()).isTrue();
    }

    /** What a start asks of a vendor that says it is the interface {@code hash}, on the stock {@code firmware}. */
    private List<String> asked(String hash, String firmware) {
        ReflectionHelpers.<Map<?, ?>>getStaticField(AidlTransport.class, "STATES").clear();
        FakeServices.hash = hash;
        prop(HashRule.FIRMWARE_PROP, firmware);
        prop("init.svc.bootanim", "stopped");
        startProcess();
        run(5_000);
        return Vendor.calls();
    }

    @Test public void nothingIsSentToAnInterfaceThatIsNotTheOneOfItsFirmware() {
        assertThat(asked(GmpfHash.HB, "v6.18.3")).isNotEmpty();
        for (String firmware : new String[] {"v6.17.12", "v6.17.18", "v1.1.1"}) assertThat(asked(GmpfHash.HB_V61712, firmware)).isNotEmpty();
        for (String firmware : new String[] {"v6.16.24", "v6.17.17", "v6.17.19", "v6.18.3", "V6.17.12", "v1.1.2", "v1.1.10", "v3.2.1", ""}) assertThat(asked(GmpfHash.HB_V61712, firmware)).isEmpty();
        for (String other : new String[] {"", "notfrozen", GmpfHash.RS30, GmpfHash.HB.substring(1)}) {
            for (String firmware : new String[] {"v6.17.12", "v6.17.18"}) {
                assertThat(asked(other, firmware)).isEmpty();
                assertThat(hal.isHandshakeDone()).isFalse();
            }
        }
    }

    /** Waiting does not help there. So the user reads why, once when the boot is over and again at a press, and a vendor that comes back as a known one starts as usual. */
    @Test public void aVendorThatNobodyKnowsIsToldToTheUser() {
        FakeServices.hash = GmpfHash.HB_V61712;
        prop(HashRule.FIRMWARE_PROP, "v6.18.3");
        prop("init.svc.bootanim", "stopped");
        startProcess();
        run(5_000);
        assertThat(OverlayHost.get(app).current()).isNull();                       // nobody could read it yet
        assertThat(diagnostics()).contains("refused");
        assertThat(told(hal::onBootCompleted)).isTrue();
        assertThat(told(hal::onBootCompleted)).isFalse();
        assertThat(told(() -> assertThat(hal.focus().requestAutofocus()).isEqualTo(HalController.REQ_NOT_READY))).isTrue();
        run(200_000);
        assertThat(Vendor.CALLS).isEmpty();
        FakeServices.hash = GmpfHash.HB;
        FakeServices.die(true);
        run(1_000);
        assertThat(hal.isHandshakeDone()).isTrue();
    }

    /** Whether {@code what} puts the card on the screen; it is read and closed. */
    private boolean told(Runnable what) {
        what.run();
        settle();
        boolean card = OverlayHost.get(app).current() instanceof DialogPanel;
        OverlayHost.get(app).dismissAll(false);
        settle();
        return card;
    }

    @Test public void aLateVendorIsLookedForTwiceASecond() {
        Vendor.up = false;
        startProcess();
        run(4_100);
        Vendor.up = true;
        run(300);
        assertThat(Vendor.CALLS).isEmpty();
        run(100);
        assertThat(Vendor.calls().get(0)).isEqualTo("4500 ProjectorFocus 1(callback)");
    }

    @Test public void aVendorThatStaysAwayIsAskedForLessOften() {
        Vendor.up = false;
        startProcess();
        run(122_000);
        Vendor.up = true;
        run(1_900);
        assertThat(Vendor.CALLS).isEmpty();
        run(100);
        assertThat(Vendor.calls().get(0)).isEqualTo("124000 ProjectorFocus 1(callback)");
    }

    @Test public void aMoveThatADeadProcessLeftRunningIsStoppedFirst() {
        app.createDeviceProtectedStorageContext().getSharedPreferences("hal_state", Context.MODE_PRIVATE).edit()
                .putBoolean("manual_moving", true).commit();
        startProcess();
        assertThat(order()).containsExactly("ProjectorFocus 2(2)", "ProjectorFocus 1(callback)", "System 33()", "System 32(1)",
                "System 36(1)", "Power 2(0)").inOrder();
    }

    @Test public void aCallThatGotLostIsSentAgainAfterHalfASecond() {
        prop("init.svc.bootanim", "stopped");
        Vendor.lose("System 36(1)", 1);
        Vendor.lose("Power 2(0)", 5);
        startProcess();
        run(5_000);
        assertThat(Vendor.calls()).containsExactly("0 ProjectorFocus 1(callback)", "0 System 36(1) lost", "500 System 36(1)",
                "500 Power 2(0) lost", "1000 Power 2(0) lost", "1500 Power 2(0) lost", "2000 Power 2(0) lost", "2500 Power 2(0) lost",
                "2500 System 32(2)", "2500 Power 2(1)", "2500 ProjectorFocus 8(17)", "2500 System 33()").inOrder();
    }

    @Test public void aCallWithABadAnswerIsNotSentAgain() {
        prop("init.svc.bootanim", "stopped");
        for (String c : new String[] {"ProjectorFocus 1(callback)", "System 36(1)", "Power 2(0)", "System 32(2)", "Power 2(1)", "ProjectorFocus 8(17)"}) {
            Vendor.refuse(c);
        }
        startProcess();
        run(5_000);
        assertThat(Vendor.calls()).containsExactly("0 ProjectorFocus 1(callback) refused", "0 System 36(1) refused", "0 Power 2(0) refused",
                "0 System 32(2) refused", "0 Power 2(1) refused", "0 ProjectorFocus 8(17) refused", "0 System 33()").inOrder();
        startProcess();
        assertThat(order()).containsExactly("ProjectorFocus 1(callback)", "System 33()").inOrder();
    }

    @Test public void aVendorThatLostItsStateGetsItAgainButNotTheLastCall() {
        boot();
        Vendor.began();
        FakeServices.die(true);
        settle();
        assertThat(hal.isConnected()).isFalse();
        run(1_000);
        assertThat(Vendor.calls()).containsExactly("500 ProjectorFocus 1(callback)", "500 System 33()", "500 System 37()", "500 System 36(1)",
                "500 System 32(2)", "500 Power 2(0)", "500 Power 2(1)").inOrder();
        assertThat(hal.isConnected()).isTrue();
        assertThat(hal.isHandshakeDone()).isTrue();
    }

    @Test public void aVendorThatKeptItsStateGetsNothingAgain() {
        boot();
        FakeServices.die(false);
        settle();
        run(1_000);
        assertThat(order()).containsExactly("ProjectorFocus 1(callback)", "System 33()", "System 37()").inOrder();
    }

    @Test public void aVendorThatKeepsLosingItsStateGetsItThreeTimes() {
        boot();
        for (int i = 0; i < 4; i++) {
            Vendor.calls();
            FakeServices.die(true);
            settle();
            run(1_000);
        }
        assertThat(order()).containsExactly("ProjectorFocus 1(callback)", "System 33()", "System 37()").inOrder();
    }

    @Test public void aVendorThatDiesDuringTheAnimationGetsTheRestAfterwards() {
        startProcess();
        run(1_000);
        Vendor.calls();
        FakeServices.die(true);
        settle();
        run(1_000);
        prop("init.svc.bootanim", "stopped");
        run(1_000);
        assertThat(Vendor.calls()).containsExactly("1500 ProjectorFocus 1(callback)", "1500 System 33()", "1500 System 37()", "1500 System 36(1)",
                "2100 System 32(2)", "2100 Power 2(1)", "2100 ProjectorFocus 8(17)", "2100 System 33()").inOrder();
    }

    private List<String> keystone(boolean fit) {
        assertThat(hal.focus().requestKeystone(fit)).isEqualTo(HalController.REQ_OK);
        settle();
        return order();
    }

    /** The list of the stock: not in a game at top speed on HDMI, then not in 3D, whoever asks for the keystone. */
    @Test public void theKeystoneOfTheUserAsksTheStatesAndTheStockRulesFirst() {
        boot();
        TestWindow.open();
        String[] asks = {"System 37()", "System 33()", "Display 77()", "Display 24()"};
        Vendor.ANSWERS.put("Display 24", 2);
        assertThat(keystone(false)).containsExactlyElementsIn(asks).inOrder();
        Vendor.ANSWERS.put("Display 24", 1);
        assertThat(keystone(false)).containsExactlyElementsIn(with(asks, "ProjectorFocus 27()")).inOrder();
        Vendor.ANSWERS.put("Display 77", 3);
        Vendor.ANSWERS.put("GmTv 4", 1);
        String[] inAGame = {"System 37()", "System 33()", "Display 77()", "GmTv 4()", "Display 148()"}, chosen = with(inAGame, "GmTv 34(0)", "Display 24()", "ProjectorFocus 27()");
        Vendor.ANSWERS.put("Display 148", 1);
        Vendor.STRUCTS.put("Display 148", new int[] {0, 1, 3});
        assertThat(keystone(false)).containsExactlyElementsIn(inAGame).inOrder();
        Vendor.STRUCTS.put("Display 148", new int[] {1, 1, 3});                    // the speed stays chosen when the game is over
        assertThat(keystone(false)).containsExactlyElementsIn(chosen).inOrder();
        TestWindow.close();
    }

    private static String[] with(String[] calls, String... more) {
        String[] out = Arrays.copyOf(calls, calls.length + more.length);
        System.arraycopy(more, 0, out, calls.length, more.length);
        return out;
    }

    @Test public void fitToTheScreenHasNoSuchRule() {
        boot();
        Vendor.ANSWERS.put("ProjectorFocus 36", 1);
        Vendor.ANSWERS.put("Display 24", 2);
        assertThat(keystone(true)).containsExactly("System 37()", "System 33()", "ProjectorFocus 36()", "ProjectorFocus 53(11)").inOrder();
    }

    /** The four corners have the same list. */
    @Test public void aPictureIn3dKeepsTheCornersShut() {
        boot();
        Vendor.ANSWERS.put("Display 24", 2);
        GmpfCorners.open(app, null);
        settle();
        assertThat(order()).containsExactly("Display 77()", "Display 24()").inOrder();
        assertThat(OverlayHost.get(app).current()).isNull();
    }

    /** The speed keeps its value when the game is over, and the corners can be moved then. */
    @Test public void topSpeedWithoutAGameLeavesTheCornersOpen() {
        boot();
        TestWindow.open();
        Vendor.ANSWERS.put("Display 24", 1);
        Vendor.ANSWERS.put("Display 77", 3);
        Vendor.ANSWERS.put("GmTv 4", 1);
        Vendor.ANSWERS.put("Display 148", 1);
        Vendor.STRUCTS.put("Display 148", new int[] {1, 1, 3});
        GmpfCorners.open(app, null);
        settle();
        assertWithMessage("after the rule its session begins").that(order().subList(0, 6))
                .containsExactly("Display 77()", "GmTv 4()", "Display 148()", "GmTv 34(0)", "Display 24()", "MotionDetection 7()").inOrder();
        OverlayHost.get(app).dismissAll(false);
        settle();
        TestWindow.close();
    }

    @Test public void fitToTheScreenNeedsItsSwitch() {
        boot();
        hal.focus().requestKeystone(true);
        settle();
        assertThat(order()).containsExactly("System 37()", "System 33()", "ProjectorFocus 36()").inOrder();
        Vendor.ANSWERS.put("ProjectorFocus 36", 1);
        hal.focus().requestKeystone(true);
        settle();
        assertThat(order()).containsExactly("System 37()", "System 33()", "ProjectorFocus 36()", "ProjectorFocus 53(11)").inOrder();
        hal.focus().requestCurtainAlign();
        settle();
        assertThat(order()).containsExactly("ProjectorFocus 53(12)");
    }

    @Test public void aSwitchIsSetAndThenAllAreRead() {
        boot();
        Vendor.ANSWERS.put("MotionDetection 7", 1);
        assertThat(toggles()).isEqualTo("{POWER_ON_AF=false, POWER_ON_AK=false, MOVE_AF=false, MOVE_AK=true, CURTAIN_FIT=false, OBSTACLE=false,"
                + " POWER_ON_MUSIC=false}");
        String[] reads = order().toArray(new String[0]);
        assertThat(reads).hasLength(HalToggle.values().length);
        hal.setToggle(HalToggle.CURTAIN_FIT, true, m -> { });
        settle();
        assertThat(order().subList(0, 2)).containsExactly("ProjectorFocus 35(1)", "ProjectorFocus 33(1)").inOrder();
        hal.setToggle(HalToggle.MOVE_AK, false, m -> { });
        settle();
        assertThat(order().get(0)).isEqualTo("MotionDetection 6(0)");
    }

    @Test public void theDiagnosticsNameTheVendorsServices() {
        boot();
        prop("ro.lumen.version", "1.0");
        prop("vendor.xgimi.ledOn", "true");
        assertThat(diagnostics()).isEqualTo("ro.lumen.version: 1.0\nvendor.xgimi.ledOn: true\nHAL: connected (System, Power, Focus)\n"
                + "Handshake: done\nsystemUIState / bootAnimState: 1 / 2\nHeat callback: " + HeatEvents.describe() + "\nFocus motor: idle\nRecent focus events: none");
    }
}
