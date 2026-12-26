// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import android.app.Application;

import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import org.lumen.hdmi.TvEvents;
import org.lumen.menu.FeatureId;
import org.lumen.menu.FeatureStore;
import org.lumen.menu.MenuRequest;
import org.lumen.menu.MenuSpec;
import org.lumen.menu.Model;
import org.lumen.projector.host.ModuleStep;
import org.lumen.projector.panel.CustomPictures;
import org.lumen.projector.panel.MenuCheck;
import org.lumen.projector.panel.MenuOnScreen;
import org.lumen.projector.panel.ProjectorMenu;
import org.lumen.projector.picture.PictureModes;
import org.robolectric.util.ReflectionHelpers;

/**
 * The finished menu of a model on the real adapter of its family, over a vendor that the test plays: no row and no option of its profile is
 * dead, and the picture mode has one name on the card, in its list and in All settings, whoever changed it.
 */
final class LiveMenu {
    /** The app of a family without its menu, and its vendor. */
    interface World {
        /** Everything that is due on any thread of the app happens, also what follows from it. */
        void settled();

        void pass(long ms);

        /** An app is on screen, SDR in the mode that comes first. The vendor answers everything, keeps all that it is sent, and {@code more} is so. */
        void evening(Runnable more);

        void pictureMode(int id);

        /** 0: the apps; else an HDMI port. */
        void input(int port);

        /** The vendor process dies. */
        void die();
    }

    static final int APPS = 0, HDMI_1 = 1;
    /** The vendor's game picture, a scene of AI, and ids that no tree of these projectors has. */
    static final int GAME_PICTURE = 4, SCENE = 16, UNKNOWN = 8, MADE_ELSEWHERE = 60;
    /** The picture mode that the user has made, and its name. */
    static final int USER_MODE = 51;
    static final String USER_NAME = "Kino";

    final Model model;
    final FeatureStore store;
    private final Application app;
    private final World world;
    private final PictureModes modes;
    private MenuOnScreen screen;
    private List<String> names;

    /** The app of {@code world} runs already, with the menu.json of the model ({@link MenuOnScreen#install}). */
    LiveMenu(Application app, Model model, World world) throws IOException {
        this.app = app;
        this.model = model;
        this.world = world;
        modes = PictureModes.parse(Files.readString(model.asset(PictureModes.ASSET)));
        world.evening(() -> { });
        store = MenuOnScreen.store(app, Family.menu().features(app));
    }

    /** Nothing of it is left for the next test. */
    void close() {
        if (screen != null) screen.close();
        for (String kept : new String[] {"sMenu", "sStore", "sShown", "sInputsApp"}) ReflectionHelpers.setStaticField(ProjectorMenu.class, kept, null);
        ReflectionHelpers.<List<?>>getStaticField(TvEvents.class, "SINKS").clear();
        ReflectionHelpers.setStaticField(CustomPictures.class, "made", null);
    }

    MenuCheck rows() {
        return new MenuCheck(model.menu, store, new MenuCheck.Projector() {
            @Override public void settle() { world.settled(); }

            @Override public void second() {
                world.pass(1_000);
                world.settled();
            }
        });
    }

    /** The binder of the vendor fails with every write, or the vendor answers no. */
    void aWriteThatTheVendorDoesNotTakeIsNotDone() {
        dropped(Vendor.Fate.LOST, APPS);
        dropped(Vendor.Fate.REFUSED, HDMI_1);
    }

    private void dropped(Vendor.Fate fate, int input) {
        int failed = rows().onlyWhatIsDoneIsSaidToBe(() -> {
            Vendor.writes = Vendor.Fate.ANSWERED;
            world.evening(() -> world.input(input));
        }, () -> Vendor.writes = fate);
        assertWithMessage("%s, %s", model, fate).that(failed).isGreaterThan(0);
    }

    /** A row or a question is open, and before the user presses OK a console takes the screen, or the input goes. */
    void aChoiceForAnotherInputIsNotDoneOnThisOne() {
        rows().onlyWhatIsDoneIsSaidToBe(() -> world.evening(() -> world.input(HDMI_1)), () -> world.input(APPS));
        rows().onlyWhatIsDoneIsSaidToBe(() -> world.evening(() -> world.input(APPS)), () -> world.input(HDMI_1));
    }

    // ------------------------------------------------------------------ one value everywhere

    private void open() {
        screen = new MenuOnScreen(app, store, Family.menu().pages(app, store.device()));
        ReflectionHelpers.setStaticField(ProjectorMenu.class, "sStore", store);
        ReflectionHelpers.setStaticField(ProjectorMenu.class, "sShown", store);
        ReflectionHelpers.setStaticField(ProjectorMenu.class, "sMenu", screen.menu);
        ProjectorMenu.installInputs(app);
        TvEvents.add(ProjectorMenu::onTvEvent);
        for (ModuleStep s : Family.modules().steps(null)) if (s.name.equals("menu values")) s.run();
    }

    private void show(String place) {
        screen.show(place);
        settle();
    }

    private void settle() {
        world.settled();
        MenuOnScreen.idle(100);
    }

    /** The picture mode on its tile, on the marked line of its list ("" without one) and on its page. */
    private List<String> pictureMode() {
        List<String> out = new ArrayList<>();
        show(null);
        out.add(screen.tileSays(MenuSpec.PICTURE).replace("_tileval_", "_"));         // a tile has a shorter word for three of them
        show(MenuSpec.PICTURE);
        out.add(String.join(",", screen.marked()));
        show(MenuRequest.PAGE + MenuSpec.PICTURE);
        out.add(screen.choiceSays(FeatureId.PICTURE_MODE.id));
        return out;
    }

    /** The name of the vendor's {@code mode} for a user of this model: that of its option, else one of the three words for the others. */
    private String name(int mode) {
        String token = modes.mode(mode >= 10 && mode <= 17 ? 10 : mode);
        if (mode == GAME_PICTURE) return "lumen_m_pm_game";
        if (token == null) return mode == USER_MODE && store.offers(FeatureId.PICTURE_CUSTOM_NEW, FeatureStore.Origin.MENU) ? USER_NAME : "lumen_other";
        return names().get(model.menu.options(FeatureId.PICTURE_MODE).indexOf(token));
    }

    /** The lines of the list, in the order of the profile. */
    private List<String> names() {
        if (names == null) {
            show(MenuSpec.PICTURE);
            names = screen.lines();
        }
        return names;
    }

    private void everywhere(String when, int mode) {
        String name = name(mode);
        assertWithMessage("%s, the vendor's mode %s", when, mode).that(pictureMode()).containsExactly(name, names().contains(name) ? name : "", name).inOrder();
    }

    /** Every mode of the model, a scene of AI, the game picture, a mode of the user and two that nobody knows. */
    void thePictureModeHasOneName() {
        open();
        List<Integer> all = new ArrayList<>();
        for (int m : modes.wires(FeatureId.PICTURE_MODE)) all.add(m);
        assertThat(all).isNotEmpty();
        if (all.contains(10)) all.add(SCENE);
        all.addAll(List.of(GAME_PICTURE, USER_MODE, UNKNOWN, MADE_ELSEWHERE));
        for (int m : all) {
            world.evening(() -> world.pictureMode(m));
            everywhere("opened anew", m);
        }
        assertThat(names()).containsNoDuplicates();
    }

    /** The menu stays open while a remote of the stock, the network or the vendor itself changes the mode, and while the input changes. */
    void anOpenMenuFollowsTheVendor() {
        open();
        int[] all = modes.wires(FeatureId.PICTURE_MODE);
        int one = all[1], other = all[2];
        world.evening(() -> world.pictureMode(one));
        for (String place : new String[] {null, MenuRequest.PAGE + MenuSpec.PICTURE}) {
            world.input(APPS);
            world.pictureMode(one);
            show(place);
            assertThat(shown(place)).isEqualTo(name(one));
            show(place);
            world.pictureMode(other);
            event(TvEvents.PICTURE_MODE, "picturemode:" + other);
            assertWithMessage("another mode, %s", place).that(shown(place)).isEqualTo(name(other));
            show(place);
            world.input(HDMI_1);
            world.pictureMode(GAME_PICTURE);
            event(TvEvents.SIGNAL, "status:3");
            assertWithMessage("another input, %s", place).that(shown(place)).isEqualTo("lumen_m_pm_game");
        }
    }

    private String shown(String place) {
        return place == null ? screen.tileSays(MenuSpec.PICTURE).replace("_tileval_", "_") : screen.choiceSays(FeatureId.PICTURE_MODE.id);
    }

    /** The vendor's callback, on a thread of its own: the app only posts. */
    private void event(int type, String text) {
        TvEvents.dispatch(type, text);
        MenuOnScreen.idle(500);
        settle();
    }

    /** The vendor process dies with the menu open, and the next one has forgotten the mode. */
    void afterARestartOfTheVendorTheNewValueStandsEverywhere() {
        open();
        int[] all = modes.wires(FeatureId.PICTURE_MODE);
        world.evening(() -> world.pictureMode(all[1]));
        everywhere("before", all[1]);
        String page = MenuRequest.PAGE + MenuSpec.PICTURE;
        show(page);
        world.die();
        world.pass(3_000);
        Vendor.up = true;
        world.pictureMode(all[2]);
        world.pass(30_000);
        settle();
        assertThat(store.device().ready()).isTrue();
        assertWithMessage("on the page that was open all the time").that(shown(page)).isEqualTo(name(all[2]));
        everywhere("after the restart", all[2]);
    }
}
