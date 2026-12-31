// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.provider.Settings;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuRequest;
import org.lumen.menu.MenuSpec;
import org.lumen.menu.quick.ItemKind;
import org.lumen.projector.R;
import org.lumen.projector.ui.NavRow;
import org.lumen.projector.ui.Page;
import org.lumen.projector.ui.Row;
import org.lumen.projector.ui.ScreenReturnActivity;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

/**
 * BACK on the screen of a Store module leads to the place in the menu that it was opened from: a tester came out of Lumen HDR and ClipGuard to the film, because
 * the menu closes under every screen. Their rows stand on a page behind a row of the Picture page, so that page has to be there again, and the pages under it.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w1920dp-h1080dp-mdpi", shadows = {NamedResources.class, NoVirtualDevices.class})
public final class AddOnScreenTest {
    private static final String ADD_ON = "a.module/screen", BEHIND = "picture.settings";
    private static final Intent SCREEN = new Intent().setClassName("a.module", "a.module.MainActivity");

    private Application app;
    private MenuOnScreen screen;
    private boolean gone;
    /** The menus of the next tests ask for the row too. */
    private boolean removed;
    /** The owner lets the menu go with its last window, as the one of the Play 6 does. */
    private final MenuController.Owner light = new MenuController.Owner() {
        @Override public void opens(MenuController m) { }
        @Override public void idle(MenuController m) { m.dispose(); }
    };

    @Before
    public void setUp() throws Exception {
        NamedResources.use(R.class);
        app = RuntimeEnvironment.getApplication();
        TestProjector.profile(app, "\"picture.mode\": {\"options\": [\"standard\", \"movie\"]}, \"picture.settings\": {}, \"picture.dynamic_contrast\": {}",
                "\"picture\": {\"stock\": \"t\", \"groups\": [{\"rows\": [\"picture.mode\", {\"page\": \"picture.settings\", \"groups\": [{\"rows\": [\"picture.dynamic_contrast\"]}]}]}]}");
        TestProjector device = new TestProjector(FeatureId.PICTURE_MODE, FeatureId.PICTURE_SETTINGS, FeatureId.PICTURE_DYNAMIC_CONTRAST);
        device.holds.put(FeatureId.PICTURE_MODE, "standard");
        device.holds.put(FeatureId.PICTURE_DYNAMIC_CONTRAST, "off");
        AddOnRows.install(new AddOnRows.Source() {
            @Override public List<AddOnRows.Item> items() { return List.of(new AddOnRows.Item(ADD_ON, ItemKind.ACTION, MenuSpec.PICTURE, true, true)); }
            @Override public CharSequence title(String key) { return "Add-on"; }
            @Override public AddOnRows.Value value(Context c, String key) { return new AddOnRows.Value(null, null); }
            @Override public boolean press(Context c, String key) {
                screen.menu.openScreen(SCREEN);
                return true;
            }
        });
        Settings.Secure.putString(app.getContentResolver(), "lumen_quick_menu", "{\"v\": 1, \"density\": \"tiles\", \"items\": [{\"id\": \"edit\", \"as\": \"round\"},"
                + " {\"id\": \"general\", \"as\": \"round\"}, {\"id\": \"picture\", \"as\": \"wide\"}, {\"id\": \"picture.settings\", \"as\": \"wide\"}, {\"id\": \"" + ADD_ON + "\", \"as\": \"wide\"}], \"seen\": []}");
        screen = new MenuOnScreen(app, MenuOnScreen.store(app, device));
        MenuController.addExtension(MenuSpec.PICTURE, List.of("picture.dynamic_contrast"), new MenuController.Extension() {
            @Override public void addRows(Context c, Page page) {
                if (!removed) page.add(new NavRow(c, "Add-on", () -> screen.menu.openScreen(SCREEN))).setKey(ADD_ON);
            }
            @Override public void onMenuGone() { gone = true; }
        }, screen.menu);
    }

    @After
    public void close() {
        removed = true;
        screen.close();
        AddOnRows.install(null);
    }

    // ------------------------------------------------------------------ the place, and the remote
    /** Where the user is: the pages above the card with the row of the one on top, or "closed". */
    private String where() {
        MenuView p = screen.panel();
        if (p == null || !p.isShowing()) return "closed";
        View f = p.rootView().findFocus();
        String on = f instanceof Row ? ((Row) f).key() : f instanceof CardTile ? "tile " + ((CardTile) f).key : String.valueOf(f);
        return (p.isAllMode() ? "all " + p.allCategory() + " " : "") + p.depth() + " " + on;
    }

    private void press(int key) {
        screen.press(key);
        MenuOnScreen.idle(1_000);
    }

    private ActivityController<ScreenReturnActivity> open() {
        press(MenuOnScreen.OK);
        assertWithMessage("the menu goes first").that(where()).isEqualTo("closed");
        return shown();
    }

    /** The screen of the module stands above the place that waits for BACK. */
    private ActivityController<ScreenReturnActivity> shown() {
        ActivityController<ScreenReturnActivity> under = Robolectric.buildActivity(ScreenReturnActivity.class, shadowOf(app).getNextStartedActivity()).create().start().resume();
        assertThat(shadowOf(under.get()).getNextStartedActivity().getComponent()).isEqualTo(SCREEN.getComponent());
        under.pause().stop();
        MenuOnScreen.idle(60_000);
        assertThat(where()).isEqualTo("closed");
        return under;
    }

    private static void back(ActivityController<ScreenReturnActivity> under) {
        under.start().resume();
        MenuOnScreen.idle(2_000);
    }

    // ------------------------------------------------------------------ from where it was opened
    @Test
    public void fromThePageBehindARowOfThePopup() {
        screen.show(MenuRequest.ROW_PAGE + BEHIND);
        assertThat(screen.row(ADD_ON).requestFocus()).isTrue();
        String at = where();
        back(open());
        assertThat(where()).isEqualTo(at);
        press(MenuOnScreen.BACK);
        assertWithMessage("the page under it, on the row that opened this one").that(where()).isEqualTo("3 " + BEHIND);
        press(MenuOnScreen.BACK);
        press(MenuOnScreen.BACK);
        assertThat(where()).isEqualTo("1 tile picture");
    }

    @Test
    public void fromAllSettings() {
        screen.settings(MenuSpec.PICTURE, BEHIND);
        press(MenuOnScreen.OK);
        assertThat(screen.row(ADD_ON).requestFocus()).isTrue();
        back(open());
        assertThat(where()).isEqualTo("all picture 3 " + ADD_ON);
        press(MenuOnScreen.BACK);
        assertThat(where()).isEqualTo("all picture 2 " + BEHIND);
    }

    /** The user can put a page of the profile on the card: nothing stands between the two. */
    @Test
    public void fromAPageThatItsOwnTileOpened() {
        screen.show(null);
        assertThat(screen.tile(BEHIND).requestFocus()).isTrue();
        press(MenuOnScreen.OK);
        assertThat(screen.row(ADD_ON).requestFocus()).isTrue();
        back(open());
        assertThat(where()).isEqualTo("2 " + ADD_ON);
        press(MenuOnScreen.BACK);
        assertThat(where()).isEqualTo("1 tile " + BEHIND);
    }

    @Test
    public void fromItsTile() {
        screen.show(null);
        assertThat(screen.tile(ADD_ON).requestFocus()).isTrue();
        back(open());
        assertThat(where()).isEqualTo("1 tile " + ADD_ON);
    }

    // ------------------------------------------------------------------ no way back
    /** A favourite key over a film: nobody was in the menu. */
    @Test
    public void aKeyOfTheRemoteLeadsBackToTheFilm() {
        AddOnRows.press(app, ADD_ON);
        back(shown());
        assertThat(where()).isEqualTo("closed");
    }

    @Test
    public void homeBringsNoMenu() {
        screen.show(MenuRequest.ROW_PAGE + BEHIND);
        assertThat(screen.row(ADD_ON).requestFocus()).isTrue();
        ActivityController<ScreenReturnActivity> under = open();
        MenuOnScreen.idle(600_000);
        assertThat(where()).isEqualTo("closed");
        under.destroy();
        MenuOnScreen.idle(2_000);
        assertThat(where()).isEqualTo("closed");
    }

    // ------------------------------------------------------------------ little memory
    /** The rows of the modules are let go with a menu. The one that the screen leads back to keeps them, and goes when the user has left it. */
    @Test
    public void theMenuOfALightProjectorIsWholeAfterwards() {
        screen.menu.setOwner(light);
        screen.show(MenuRequest.ROW_PAGE + BEHIND);
        assertThat(screen.row(ADD_ON).requestFocus()).isTrue();
        back(open());
        assertThat(where()).endsWith(ADD_ON);
        assertThat(gone).isFalse();
        screen.menu.dismiss();
        MenuOnScreen.idle(2_000);
        assertThat(gone).isTrue();
    }

    /** The gear, or a key that shows the bar of the light, over the screen of the module: that window goes, the menu behind it is still the one that BACK leads to. */
    @Test
    public void aMenuOverTheScreenOfAModuleLeavesTheWayBackWhole() {
        screen.menu.setOwner(light);
        screen.show(MenuRequest.ROW_PAGE + BEHIND);
        assertThat(screen.row(ADD_ON).requestFocus()).isTrue();
        ActivityController<ScreenReturnActivity> under = open();
        screen.show(null);
        assertThat(where()).startsWith("1 ");
        screen.menu.dismiss();
        MenuOnScreen.idle(2_000);
        assertThat(where()).isEqualTo("closed");
        assertWithMessage("the rows of the modules").that(gone).isFalse();
        back(under);
        assertThat(where()).endsWith(ADD_ON);
        assertThat(gone).isFalse();
        screen.menu.dismiss();
        MenuOnScreen.idle(2_000);
        assertWithMessage("nothing leads back any more").that(gone).isTrue();
    }

    /** HOME out of the module, and then another screen took its task: nobody comes back, so the next window that closes is the last. */
    @Test
    public void aWayBackThatIsGoneKeepsNoMenu() {
        screen.menu.setOwner(light);
        screen.show(MenuRequest.ROW_PAGE + BEHIND);
        assertThat(screen.row(ADD_ON).requestFocus()).isTrue();
        open().destroy();
        screen.show(null);
        screen.menu.dismiss();
        MenuOnScreen.idle(2_000);
        assertThat(gone).isTrue();
    }

    /** What the menu makes for the moment has buttons that belong to its old window: the page under it comes. */
    @Test
    public void aQuestionDoesNotComeAgain() {
        screen.show(MenuRequest.ROW_PAGE + BEHIND);
        assertThat(screen.row(ADD_ON).requestFocus()).isTrue();
        List<String> yes = new ArrayList<>();
        screen.menu.confirm("Sure?", null, "Yes", () -> yes.add("yes"));
        MenuOnScreen.idle(1_000);
        Runnable back = screen.menu.restorer();
        screen.menu.dismiss();
        MenuOnScreen.idle(2_000);
        back.run();
        MenuOnScreen.idle(2_000);
        assertThat(where()).endsWith(ADD_ON);
        assertThat(yes).isEmpty();
    }
}
