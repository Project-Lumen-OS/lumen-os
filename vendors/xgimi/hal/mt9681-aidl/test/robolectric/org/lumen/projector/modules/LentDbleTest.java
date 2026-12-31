// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.modules;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import android.content.Context;
import android.os.SystemClock;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.After;
import org.junit.Test;
import org.lumen.menu.FeatureId;
import org.lumen.menu.ResultKind;
import org.lumen.projector.App;
import org.lumen.projector.Family;
import org.lumen.projector.Mt9681Evening;
import org.lumen.projector.hal.FakeVendor;
import org.lumen.projector.hal.PictureGmpf;
import org.lumen.projector.hal.StereoGmpf;
import org.lumen.projector.host.ModuleStep;
import org.lumen.projector.model.ModelMenu;
import org.lumen.projector.panel.MenuHost;
import org.lumen.projector.picture.AiScenes;
import org.lumen.projector.picture.PictureHoldTable;
import org.lumen.projector.picture.PictureHolds;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

/**
 * An evening with an add-on that holds the vendor's dynamic black off. The vendor stores each off for the picture on screen, as if the user had chosen
 * it, so an off that is not given back in its own picture is a DBLE that the user has lost.
 */
public final class LentDbleTest extends Mt9681Evening {
    private static final String OFF = "setDynamicBlackType 0", BACK = "setDynamicBlackType 1", ADD_ON = "clipguard";

    /** What the vendor has stored: DBLE is on where nobody has switched it. */
    private final Map<String, Integer> stored = new HashMap<>();
    private DbleLease lease;

    private static int now() { return FakeVendor.answer("getDynamicBlackType"); }

    private static String picture() {
        return FakeVendor.answer("getCurrentInputSource") + "-" + FakeVendor.answer("getPictureMode") + "-" + FakeVendor.answer("getHdrType");
    }

    private void evening(String model) {
        on(model);
        stored.clear();
        content(SDR);
        FakeVendor.answers("getDynamicBlackType", 1);
        also("setDynamicBlackType", () -> stored.put(picture(), now()));
        starts();
    }

    /** The app starts, with what is on the disk. */
    private void starts() {
        PictureHolds.use(store);
        PictureGmpf picture = new PictureGmpf();
        StereoGmpf stereo = new StereoGmpf();
        RuntimeLight.install(() -> PictureHoldTable.lentDble(picture, stereo), MenuHost.halThread());
        lease = new DbleLease(DbleSwitch.SHARED, MenuHost.halThread(), SystemClock::uptimeMillis, new StateLog(SystemClock::uptimeMillis, line -> { }));
        settle();
        sent();
    }

    /** The vendor loads another picture, with the DBLE that it has stored for it, and says so. */
    private void shows(int input, int mode, int hdr) {
        input(input);
        pictureMode(mode);
        content(hdr);
        FakeVendor.answers("getDynamicBlackType", stored.getOrDefault(picture(), 1));
        AiScenes.checkHolds(5, "picturemode:" + mode);
    }

    /** So many seconds, in which the add-on says that it is there and Core looks at its lease. */
    private void seconds(int n, boolean holds) {
        for (int i = 0; i < n; i++) {
            if (holds) lease.off(ADD_ON, false);
            lease.tick();
            pass(1_000);
        }
    }

    private void goes(FeatureId row, String value) { assertWithMessage(row + " " + value).that(yes(row, value).kind).isEqualTo(ResultKind.DONE); }

    private FeatureId row() { return menu.implemented().contains(FeatureId.PICTURE_DB_SWITCH) ? FeatureId.PICTURE_DB_SWITCH : FeatureId.PICTURE_DYNAMIC_BLACK; }

    @After public void nobodyHoldsIt() { DbleSwitch.SHARED.install(() -> null); }

    @Test public void everyPictureHasTheDbleOfTheUserAgain() {
        for (FeatureId f : new FeatureId[] {FeatureId.PICTURE_DYNAMIC_BLACK, FeatureId.PICTURE_DB_SWITCH}) {
            everyModelWith(f, m -> {
                evening(m);
                seconds(2, true);
                assertWithMessage(m).that(now()).isEqualTo(0);
                shows(HDMI_2, SPORT, SDR);
                assertWithMessage(m).that(now()).isEqualTo(1);
                seconds(2, true);
                assertWithMessage(m + ", the vendor has loaded its own").that(now()).isEqualTo(0);
                shows(HDMI_2, SPORT, DOLBY);
                seconds(2, true);
                assertWithMessage(m + ", also where the stock has no row").that(now()).isEqualTo(0);
                lease.back(ADD_ON);
                pass(100);
                assertWithMessage(m).that(now()).isEqualTo(1);
                shows(HDMI_2, SPORT, SDR);
                assertWithMessage(m + ", as it was left").that(now()).isEqualTo(0);
                pass(2_000);
                assertWithMessage(m).that(now()).isEqualTo(1);
                shows(APPS, SPORT, SDR);
                pass(2_000);
                assertWithMessage(m).that(now()).isEqualTo(1);
                sent();
                shows(HDMI_2, SPORT, SDR);
                seconds(10, false);
                assertWithMessage(m + ", nothing is owed").that(sentOf("setDynamicBlackType")).isEmpty();
            });
        }
    }

    /** The plug is pulled while an add-on holds it. Nobody opens a menu after the start, and the add-on is gone. */
    @Test public void afterAPowerCutTooItIsTheUsers() {
        evening("h0063");
        seconds(1, true);
        shows(APPS, PERFORMANCE, SDR);
        seconds(1, true);
        assertThat(stored.values()).containsExactly(0, 0);
        starts();
        assertWithMessage("on screen at the start").that(now()).isEqualTo(1);
        shows(APPS, SPORT, SDR);
        pass(2_000);
        assertThat(stored.values()).containsExactly(1, 1);
    }

    @Test public void theChoiceOfTheUserWins() {
        evening("h0063");
        seconds(1, true);
        goes(row(), "on");
        seconds(5, true);
        assertWithMessage("against the add-on").that(now()).isEqualTo(1);
        goes(row(), "off");
        lease.back(ADD_ON);
        seconds(12, false);
        assertWithMessage("his own off").that(now()).isEqualTo(0);
    }

    /** Nobody has opened the menu since the start, and the menu is who knows the rows of the unit. */
    @Test public void theRowsOfTheModelAreThereFromTheStart() {
        App process = new App();
        ReflectionHelpers.callInstanceMethod(process, "attachBaseContext", ClassParameter.from(Context.class, app));
        everyModelWith(FeatureId.PICTURE_DYNAMIC_CONTRAST, m -> {
            Set<FeatureId> unit = PictureHolds.rows();
            assertWithMessage(m).that(unit).isNotEmpty();
            PictureHolds.offer(Set.of(), false);
            for (ModuleStep s : Family.modules().steps(process)) if (s.name.equals("PictureHolds")) s.run();
            for (FeatureId f : new FeatureId[] {FeatureId.PICTURE_DYNAMIC_BLACK, FeatureId.PICTURE_DB_SWITCH, FeatureId.PICTURE_DB_LEVEL, FeatureId.PICTURE_DYNAMIC_BLACK_LEVEL,
                    FeatureId.PICTURE_3D}) {
                assertWithMessage(m + " " + f).that(PictureHolds.rows().contains(f)).isEqualTo(unit.contains(f));
            }
            goes(FeatureId.PICTURE_KEEP_CONTRAST, "on");
            sent();
            content(DOLBY);
            FakeVendor.answers("getDynamicBlackType", 1 - now());
            AiScenes.checkHolds(5, "picturemode:" + SPORT);
            pass(2_000);
            assertWithMessage(m + ", DBLE is held in Dolby Vision").that(!sentOf("setDynamicBlackType").isEmpty()).isEqualTo(ModelMenu.dbleInEveryFormat(code(m)));
        });
    }

    /** The level stands beside the switch in the menu, also while the switch is lent. With Same contrast and DBLE everywhere it is the level of every picture from then on. */
    @Test public void aNewLevelComesBackWithTheSwitch() {
        for (boolean everywhere : new boolean[] {false, true}) {
            evening("h0063");
            FakeVendor.answers("getDynamicBlackLevel", 3);
            if (everywhere) goes(FeatureId.PICTURE_KEEP_CONTRAST, "on");
            seconds(1, true);
            goes(FeatureId.PICTURE_DB_LEVEL, "low");
            lease.back(ADD_ON);
            seconds(1, false);
            assertWithMessage("everywhere " + everywhere).that(now()).isEqualTo(1);
            assertWithMessage("everywhere " + everywhere).that(FakeVendor.answer("getDynamicBlackLevel")).isEqualTo(1);
            stored.put(HDMI_2 + "-" + SPORT + "-" + SDR, 0);
            FakeVendor.answers("getDynamicBlackLevel", 3);
            shows(HDMI_2, SPORT, SDR);
            pass(2_000);
            assertWithMessage("everywhere " + everywhere).that(now()).isEqualTo(everywhere ? 1 : 0);
            assertWithMessage("everywhere " + everywhere).that(FakeVendor.answer("getDynamicBlackLevel")).isEqualTo(everywhere ? 1 : 3);
        }
    }

    /** The user resets his picture while an add-on has DBLE off in two of them. What he had there before is not to come back after it. */
    @Test public void aResetIsTheLastWordOfTheUser() {
        for (FeatureId reset : new FeatureId[] {FeatureId.PICTURE_RESET, FeatureId.PICTURE_RESET_ALL}) {
            boolean all = reset == FeatureId.PICTURE_RESET_ALL;
            evening("h0063");
            also("ResetPictureToDefault", () -> {
                if (all) stored.replaceAll((picture, on) -> 0);
                stored.put(picture(), 0);
                FakeVendor.answers("getDynamicBlackType", 0);
            });
            seconds(1, true);
            shows(HDMI_2, SPORT, SDR);
            seconds(2, true);
            assertWithMessage(reset + "").that(run(reset).kind).isEqualTo(ResultKind.DONE);
            lease.back(ADD_ON);
            seconds(12, false);
            assertWithMessage(reset + ", on screen").that(now()).isEqualTo(0);
            shows(APPS, SPORT, SDR);
            seconds(3, false);
            assertWithMessage(reset + ", the other picture").that(now()).isEqualTo(all ? 0 : 1);
        }
    }

    /** Same contrast and DBLE everywhere brings the value of the user into each new picture, and switched DBLE on against the add-on twice at each. */
    @Test public void theSameValueEverywhereDoesNotFightTheAddOn() {
        for (int film : new int[] {SDR, DOLBY, HLG}) {
            evening("h0063");
            goes(FeatureId.PICTURE_KEEP_CONTRAST, "on");
            seconds(1, true);
            sent();
            stored.put(HDMI_2 + "-" + SPORT + "-" + film, 0);
            shows(HDMI_2, SPORT, film);
            seconds(4, true);
            assertWithMessage("type " + film).that(sentOf("setDynamicBlackType")).isEmpty();
            lease.back(ADD_ON);
            seconds(1, false);
            assertWithMessage("type " + film + ", now it is the same everywhere").that(sentOf("setDynamicBlackType")).containsExactly(BACK);
            seconds(1, true);
            goes(row(), "off");
            lease.back(ADD_ON);
            shows(APPS, SPORT, SDR);
            seconds(3, false);
            assertWithMessage("type " + film + ", what he chose while the add-on held it").that(now()).isEqualTo(0);
        }
    }

    /** No add-on has anything to do with it, and the lease that looks for what is owed gives nothing back in the middle of the film. */
    @Test public void theOptionSwitchedOffInTheFilmPaysAtItsEnd() {
        evening("g0111");
        goes(FeatureId.PICTURE_DBLE_OFF_3D, "on");
        goes(FeatureId.PICTURE_3D, "sbs");
        assertThat(now()).isEqualTo(0);
        goes(FeatureId.PICTURE_DBLE_OFF_3D, "off");
        seconds(30, false);
        assertThat(now()).isEqualTo(0);
        goes(FeatureId.PICTURE_3D, "off");
        seconds(2, false);
        assertThat(now()).isEqualTo(1);
    }

    /** Glasses need DBLE off and so does the add-on: it comes back when both are done, whichever is the last. */
    @Test public void with3dForGlassesItComesBackOnce() {
        for (boolean addOnFirst : new boolean[] {true, false}) {
            for (boolean addOnLast : new boolean[] {true, false}) {
                evening("g0111");
                goes(FeatureId.PICTURE_DBLE_OFF_3D, "on");
                if (addOnFirst) seconds(1, true);
                goes(FeatureId.PICTURE_3D, "sbs");
                if (!addOnFirst) seconds(1, true);
                assertThat(now()).isEqualTo(0);
                if (addOnLast) goes(FeatureId.PICTURE_3D, "off");
                else lease.back(ADD_ON);
                sent();
                seconds(2, addOnLast);
                assertWithMessage(addOnFirst + " " + addOnLast).that(sentOf("setDynamicBlackType")).isEmpty();
                assertThat(now()).isEqualTo(0);
                if (addOnLast) lease.back(ADD_ON);
                else goes(FeatureId.PICTURE_3D, "off");
                seconds(2, false);
                List<String> calls = sentOf("setDynamicBlackType");
                assertWithMessage(addOnFirst + " " + addOnLast).that(calls).containsExactly(BACK);
                assertThat(calls).doesNotContain(OFF);
            }
        }
    }
}
