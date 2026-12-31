// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.lumen.hdmi.TvEvents;
import org.lumen.menu.FeatureId;
import org.lumen.menu.Model;
import org.lumen.projector.GmpfFamily.Get;
import org.lumen.projector.panel.CustomPictures;
import org.lumen.projector.panel.MenuCheck;
import org.lumen.projector.panel.MenuOnScreen;
import org.lumen.projector.video.VideoFormat;
import org.lumen.projector.video.VideoFormatRules;
import org.lumen.testkit.OwnWindows;
import org.robolectric.util.ReflectionHelpers;

/** {@link LiveMenu} of every model of a gmpf family. */
public abstract class LiveMenus extends MenuSession {
    private static final int HDR10 = 1, DOLBY = 2, HLG = 4, VIVID = 6, VIVID_MODE = 26, IMAX_MODE = 2;

    private final Model model;
    private LiveMenu menu;

    LiveMenus(GmpfFamily family, String code) {
        super(family);
        model = Model.of(code);
    }

    private final LiveMenu.World world = new LiveMenu.World() {
        @Override public void settled() { LiveMenus.this.settled(); }

        @Override public void pass(long ms) { run(ms); }

        @Override public void evening(Runnable more) {
            fresh(() -> {
                family.keepsAll();
                more.run();
            });
            nameUserMode();
            ReflectionHelpers.setStaticField(CustomPictures.class, "made", null);
        }

        @Override public void pictureMode(int id) { answer(Get.PICTURE_MODE, id); }

        @Override public void input(int port) { answer(Get.SOURCE, port); }

        @Override public void die() { family.die(); }
    };

    @Before public final void menu() throws Exception {
        MenuOnScreen.install(app, model.json);
        start(model.code);
        menu = new LiveMenu(app, model, world);
    }

    @After public final void gone() { menu.close(); }

    /** The rows of its menu that this unit does not have, only a sister in the same image. */
    FeatureId[] sisters() { return new FeatureId[0]; }

    @Test public final void everyRowIsAnsweredAndEveryOptionTaken() {
        MenuCheck check = menu.rows().hides(sisters()).leaves(FeatureId.SOUND_OUTPUT, FeatureId.SOUND_FORMAT)       // Android's sound: SoundOutputTest, OutputRowsTest
                .leaves(FeatureId.KEYSTONE_ANGLE_H, FeatureId.KEYSTONE_ANGLE_V)                   // read while their page is open: HidlAnglesTest
                .shows(FeatureId.PICTURE_STYLE_FILTER, "custom");                                 // set in the stock, here only taken away
        check.in(() -> world.evening(() -> { }));
        check.in(() -> world.evening(() -> world.input(HDMI_1)));
        check.in(() -> world.evening(() -> {
            world.input(HDMI_1);
            game(true, false, 1);
        }));
        check.in(() -> world.evening(() -> {
            world.input(HDMI_1);
            Vendor.STRUCTS.put(family.call(Get.HDMI), family.hdmi(12_000));
            game(true, false, 1);
        }));
        check.in(() -> world.evening(() -> {
            answer(Get.HDR, HDR10);
            answer(Get.GAMMA, 3);
        }));
        check.in(() -> world.evening(() -> {
            answer(Get.HDR, HDR10);
            world.pictureMode(IMAX_MODE);
        }));
        check.in(() -> world.evening(() -> answer(Get.HDR, HLG)));
        check.in(() -> world.evening(() -> {
            answer(Get.HDR, VIVID);
            world.pictureMode(VIVID_MODE);
        }));
        check.in(() -> world.evening(() -> answer(Get.HDR, DOLBY)));
        check.in(() -> world.evening(() -> answer(Get.DARK, 1)));
        check.in(() -> world.evening(() -> world.pictureMode(USER_MODE)));
        check.everythingIsAnswered();
    }

    /** No row of a menu, but it takes a vendor that answers what is on screen. Their stock has no tip, so the mark is all that names it. */
    @Test public final void aFilmInHdr10OrHlgHasItsMark() throws InterruptedException {
        ReflectionHelpers.setStaticField(VideoFormat.class, "sOn", null);
        GmpfModules.videoFormat(app);
        for (int type : new int[] {HDR10, HLG}) {
            world.evening(() -> answer(Get.HDR, type));
            TvEvents.dispatch(TvEvents.HDR, "Hdrtype:" + type);
            FormatMarkTest.heard();
            run(VideoFormatRules.SETTLE_MS);
            FormatMarkTest.heard();
            assertThat(OwnWindows.words(FormatMarkTest.MARKS)).containsExactly(type == HDR10 ? "lumen_m_fmt_hdr10" : "lumen_m_fmt_hlg");
            run(VideoFormatRules.BADGE_MS);
            assertThat(OwnWindows.of(FormatMarkTest.MARKS)).isNull();
        }
        ReflectionHelpers.setStaticField(VideoFormat.class, "sOn", null);
    }

    @Test public final void aWriteThatTheVendorDoesNotTakeIsNotDone() { menu.aWriteThatTheVendorDoesNotTakeIsNotDone(); }

    @Test public final void aChoiceForAnotherInputIsNotDoneOnThisOne() { menu.aChoiceForAnotherInputIsNotDoneOnThisOne(); }

    @Test public final void thePictureModeHasOneNameOnTheCardInItsListAndOnItsPage() { menu.thePictureModeHasOneName(); }

    @Test public final void anOpenMenuFollowsTheVendor() { menu.anOpenMenuFollowsTheVendor(); }

    @Test public final void afterARestartOfTheVendorTheNewValueStandsEverywhere() { menu.afterARestartOfTheVendorTheNewValueStandsEverywhere(); }
}
