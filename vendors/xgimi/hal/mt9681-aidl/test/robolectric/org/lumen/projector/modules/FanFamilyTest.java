// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.modules;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.robolectric.Shadows.shadowOf;

import android.content.Intent;
import android.os.PowerManager;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.Test;
import org.lumen.core.CoreCalls;
import org.lumen.core.FanCap;
import org.lumen.hal.HashRule;
import org.lumen.moduleapi.CoreProtocol;
import org.lumen.projector.Mt9681Evening;
import org.lumen.projector.hal.FakeVendor;
import org.lumen.projector.hal.FakeVendor.Stock;
import org.lumen.projector.model.ModelMenu;
import org.lumen.projector.panel.MenuHost;
import org.lumen.system.FinalInstall;
import org.lumen.testkit.Disk;
import org.robolectric.shadows.ShadowSystemProperties;

/** What the vendor of an X50 or a TITAN Noir gets for the fans when a module of the Store asks Lumen Core: the calls of the stock settings app, in its order. */
public final class FanFamilyTest extends Mt9681Evening {
    private static final Set<String> WITH_FANS = Set.of("g0111", "g0100", "h0061", "h0062", "h0063");
    private static final CoreCalls.Caller MODULE = new CoreCalls.Caller(true, false, "fan", 10050, "org.lumen.module.fan");

    private FanCap cap;
    private FanFamily unit;

    /** Its fans follow the temperatures. All five have been read on this firmware. */
    private void fans(String model) {
        on(model, Stock.X50_V1338);
        FakeVendor.answers("getFanMode", 10);
        unit = new FanFamily(app);
        cap = new FanCap(unit, FanFamily.mark(new Disk(app)), (job, afterMs) -> { if (afterMs == 0) MenuHost.halThread().execute(job); });
    }

    private Map<String, Object> ask(String verb, Map<String, Object> args) {
        List<Map<String, Object>> out = new ArrayList<>();
        MenuHost.halThread().execute(() -> {
            try {
                out.add(cap.call(verb, args, MODULE));
            } catch (Exception e) {
                throw new AssertionError(e);
            }
        });
        settle();
        assertThat(out).hasSize(1);
        return out.get(0);
    }

    private Map<String, Object> set(String value) { return ask("set", Map.of(CoreProtocol.KEY_VALUE, value)); }

    /** From Auto to a step it asks for the light mode and the stand mode, from step to step for the light mode alone. */
    @Test public void theCallsAreThoseOfTheStock() {
        for (String model : WITH_FANS) {
            fans(model);
            assertThat(set("1")).containsEntry(CoreProtocol.KEY_VALUE, "1");
            assertWithMessage(model).that(FakeVendor.asked()).containsExactly("getFanMode", "getDlpLumensMode", "getFanStandMode", "setFanMode 0", "getFanMode").inOrder();
            for (int step = 2; step <= 10; step++) {
                assertThat(set("" + step)).containsEntry(CoreProtocol.KEY_VALUE, "" + step);
                assertWithMessage(model).that(FakeVendor.asked()).containsExactly("getFanMode", "getDlpLumensMode", "setFanMode " + (step - 1), "getFanMode").inOrder();
            }
            assertThat(set("auto")).containsEntry(CoreProtocol.KEY_VALUE, "auto");
            assertWithMessage(model).that(sentOf("setFanMode")).containsExactly("setFanMode 10");
        }
    }

    /** The page of the stock does not open in the picture mode Performance. The way back to Auto is open all the same, for there the vendor cools at its most. */
    @Test public void inPerformanceOnlyAuto() {
        fans("g0111");
        set("4");
        FakeVendor.answers("getDlpLumensMode", 15);
        FakeVendor.asked();
        assertThat(set("5")).containsAtLeast(CoreProtocol.KEY_REASON, "performance", CoreProtocol.KEY_VALUE, "4");
        assertThat(sent()).isEmpty();
        assertThat(set("auto")).containsEntry(CoreProtocol.KEY_VALUE, "auto");
        assertThat(sent()).containsExactly("setFanMode 10");
        assertThat(set("5")).containsAtLeast(CoreProtocol.KEY_REASON, "performance", CoreProtocol.KEY_VALUE, "auto");
        assertThat(sent()).isEmpty();
    }

    @Test public void inTheStandModeTheFansStayOnAuto() {
        fans("h0062");
        FakeVendor.answers("getFanStandMode", 1);
        assertThat(set("5")).containsAtLeast(CoreProtocol.KEY_REASON, "vendor", CoreProtocol.KEY_VALUE, "auto");
        assertThat(sent()).isEmpty();
    }

    /** Music and a dark screen have modes of their own, after which the vendor puts back what it had. */
    @Test public void aModeOfTheVendorIsNoStep() {
        fans("g0100");
        for (int mode : new int[] {11, 13, 14, 20, -1}) {
            FakeVendor.answers("getFanMode", mode);
            assertWithMessage("mode " + mode).that(ask("info", Map.of())).doesNotContainKey(CoreProtocol.KEY_VALUE);
            assertThat(set("3")).containsEntry(CoreProtocol.KEY_REASON, "not_now");
        }
        assertThat(sent()).isEmpty();
    }

    @Test public void atASleepTheVendorKeepsTheStep() {
        fans("h0063");
        set("2");
        FakeVendor.asked();
        shadowOf(app.getSystemService(PowerManager.class)).turnScreenOn(false);
        cap.clientGone(MODULE);
        settle();
        assertThat(FakeVendor.asked()).isEmpty();
        shadowOf(app.getSystemService(PowerManager.class)).turnScreenOn(true);
        assertThat(set("2")).containsEntry(CoreProtocol.KEY_HELD, true);
        assertThat(sent()).isEmpty();
        cap.clientGone(MODULE);
        settle();
        assertThat(sent()).containsExactly("setFanMode 10");
    }

    /** Only where somebody has read the settings app and the protection against heat: v1.2.66 has the hash of v1.2.64, and the TITANs have older and newer firmwares than the one that was read. */
    @Test public void onlyWhereTheStockWasRead() {
        Map<String, Set<String>> read = Map.of("g0111", Set.of("v1.2.54", "v1.2.64", "v1.3.38"), "g0100", Set.of("v1.2.54", "v1.2.64", "v1.3.38"),
                "h0061", Set.of("v1.3.38"), "h0062", Set.of("v1.3.38"), "h0063", Set.of("v1.3.38"));
        assertThat(read.keySet()).isEqualTo(WITH_FANS);
        for (String model : MODELS) {
            on(model);
            for (String fw : new String[] {"v1.2.54", "v1.2.64", "v1.2.66", "v1.2.99", "v1.3.38", "v1.3.44", "v1.4.0", ""}) {
                assertWithMessage(model + " on " + fw).that(ModelMenu.fanSteps(code(model), fw)).isEqualTo(read.getOrDefault(model, Set.of()).contains(fw));
            }
        }
        fans("g0111");
        ShadowSystemProperties.override(HashRule.FIRMWARE_PROP, "v1.2.66");
        assertThat(set("3")).containsEntry(CoreProtocol.KEY_REASON, "not_now");
        assertThat(FakeVendor.asked()).isEmpty();
    }

    /** Android tells every app that the projector goes down, and waits. {@code live}: of Lumen OS Live. {@code why}: 1 for a restart or 0, and the reason. */
    private void goesDown(boolean live, String why) {
        ShadowSystemProperties.override("ro.gsid.image_running", live ? "1" : "");
        ShadowSystemProperties.override("sys.shutdown.requested", why);
        MenuHost.halThread().execute(() -> unit.end(cap).onReceive(app, new Intent(Intent.ACTION_SHUTDOWN)));
        settle();
    }

    /** The system of XGIMI comes after Live, and a factory reset takes the mark away. An installed Lumen comes back with both, as the stock does. */
    @Test public void autoGoesBackOnlyBeforeAnotherSystem() {
        for (String why : new String[] {"1userrequested", "0userrequested", "1", "1recovery"}) {
            fans("g0111");
            set("3");
            FakeVendor.asked();
            goesDown(true, why);
            assertWithMessage("Live " + why).that(sent()).containsExactly("setFanMode 10");
            assertThat(ask("info", Map.of())).doesNotContainKey(CoreProtocol.KEY_VALUE);
            assertThat(set("4")).containsEntry(CoreProtocol.KEY_REASON, "not_now");
            assertThat(sent()).isEmpty();
            fans("g0111");
            set("3");
            FakeVendor.asked();
            goesDown(false, why);
            assertWithMessage("installed " + why).that(sent()).containsExactlyElementsIn(why.equals("1recovery") ? List.of("setFanMode 10") : List.of());
            set("auto");
        }
        fans("g0111");
        set("3");
        FakeVendor.asked();
        ShadowSystemProperties.override("ro.gsid.image_running", "1");
        MenuHost.halThread().execute(() -> unit.end(cap).onReceive(app, new Intent(Intent.ACTION_SCREEN_OFF)));
        settle();
        assertThat(sent()).isEmpty();
        set("auto");
    }

    /** The restart after the final install tells no app anything, so Auto goes back while it writes. */
    @Test public void theFinalInstallGetsAuto() {
        fans("h0061");
        ShadowSystemProperties.override("ro.gsid.image_running", "1");
        set("3");
        assertThat(ask("info", Map.of())).containsEntry(CoreProtocol.KEY_VALUE, "3");
        FakeVendor.asked();
        ShadowSystemProperties.override(FinalInstall.STATE, FinalInstall.WRITING);
        assertThat(ask("info", Map.of())).doesNotContainKey(CoreProtocol.KEY_VALUE);
        assertThat(sent()).containsExactly("setFanMode 10");
    }

    @Test public void theLoanIsOnTheDiskOrThereIsNone() {
        Disk disk = new Disk(app);
        FanCap.Mark mark = FanFamily.mark(disk);
        assertThat(mark.get()).isEmpty();
        assertThat(mark.set("org.lumen.module.fan 3")).isTrue();
        disk.full(true);
        assertThat(mark.set("org.lumen.module.fan 4")).isFalse();
        disk.full(false);
        disk.powerCut();
        assertThat(FanFamily.mark(disk).get()).isEqualTo("org.lumen.module.fan 3");
        assertThat(mark.set("")).isTrue();
        assertThat(mark.get()).isEmpty();
    }
}
