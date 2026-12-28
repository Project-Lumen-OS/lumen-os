// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home;

import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.media.tv.TvContract;
import android.net.NetworkCapabilities;
import android.provider.Settings;
import android.view.KeyEvent;
import android.widget.EditText;

import androidx.test.platform.app.InstrumentationRegistry;

import java.util.List;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.hdmiports.HdmiPorts;
import org.lumen.home.model.BootGate;
import org.lumen.home.model.HomeLayout;
import org.lumen.home.model.Looks;
import org.lumen.home.proj.ProjectorBridge;
import org.lumen.home.ui.ShelfView;
import org.lumen.home.ui.UpdateChip;
import org.lumen.testkit.FakePorts;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.lumen.testkit.Recorded;
import org.lumen.ui.LumenTheme;
import org.lumen.ui.ThemeMode;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.util.ReflectionHelpers;

/**
 * Walks with the remote through every page of Lumen Home. What a key moves, opens, starts, says and sounds like stands in test/recorded, one
 * file for each walk: under the key the lines of {@link HomeActivity#dump} that it changed.
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = App.class, qualifiers = "w1920dp-h1080dp-mdpi", shadows = {NamedResources.class, NoVirtualDevices.class, HomeOnScreen.Clicks.class})
public final class HomeWalkTest {
    private final Recorded recorded = new Recorded("apps/home/test/recorded");
    private HomeOnScreen home;

    @Before public void aProjector() throws Exception {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false);
        home = new HomeOnScreen();
    }

    @After public void close() { home.close(); }

    /** Two series that were begun and three films in the hero, the apps under it, the chips and the round buttons. */
    @Test public void theHeroTheDockAndTheBottomLine() throws Exception {
        home.apps(9).watching(2).films(3).open();
        home.press("up up right ok right left back right right left left left down");
        home.press("right right right right right right right right right right left left up down down left left left left left right");
        home.press("ok ok back left back up ok down down down right right ok home away wait wait");
        recorded.same("hero.txt", home.walk());
    }

    /** The apps in a grid, a folder from its first app to its end, and an app that is hidden and shown again. */
    @Test public void theAppsPageAndTheFolders() throws Exception {
        home.apps(15).open();
        home.press("down right right right ok");
        home.press("right down down down right right up left ok home down right right right ok back");
        home.press("ok hold @app:move right down back hold @app:folder @pick:new @name:2");
        home.press("left hold @app:folder @pick:f1 hold @folder:open right ok hold @app:move left ok back");
        home.press("home right right right right right right hold @folder:rename @name:own");
        home.part(EditText.class).setText("Mine");
        home.press("down ok hold @folder:move left ok ok hold @app:out back hold @folder:delete hold @app:hide menu back");
        home.press("home down right right right right ok @hidden @show:org.test.app02 menu");
        recorded.same("apps.txt", home.walk());
    }

    /** Four series: a row of its own over the dock, from which cards are deleted until the hero has them again. */
    @Test public void theRowOfWhatWasBegun() throws Exception {
        home.apps(4).watching(4).open();
        home.press("up right right ok hold @cont:remove right menu @cont:remove hold back left hold @cont:open home wait");
        recorded.same("continue.txt", home.walk());
    }

    /** Customize Home: every look, every switch, the rows of apps, the theme and the backup. */
    @Test public void customizeHome() throws Exception {
        home.apps(15).watching(3).films(2).open();
        home.press("down right right right right ok @look:compact @look:minimal @clock @clock @look:classic @cont @cont @showcase @showcase @weather @weather");
        home.press("@rows @rows back up up up up right down hold @app:move down up ok menu home menu menu down down right right right right ok @rows");
        home.press("@theme:dark @theme:light @memory @backup @bk:save:local");
        home.press("back @rows @backup @bk:restore @confirm:cancel @bk:restore @confirm:go wait");
        home.press("ok @backup @bk:reset @confirm:go wait");
        recorded.same("customize.txt", home.walk());
    }

    /** Whose recommendations the hero shows: at first the popular films, then two apps that nobody has told Home about, then one of them alone, then none. */
    @Test public void whoRecommends() throws Exception {
        home.apps(4).films(2).recommends("02", 3).recommends("03", 1).open();
        home.press("down right right right right ok @recommend @from:org.test.app02 @from:org.test.app03 back back wait up up ok home wait");
        home.press("home down right right right right ok @recommend @from:popular @from:org.test.app03 back back wait up up right ok back");
        home.press("home down right right right right ok @recommend @from:org.test.app02 back @showcase back wait");
        recorded.same("recommend.txt", home.walk());
    }

    /** The update in the corner: reached with UP, opened with OK, and hidden until the next version. */
    @Test public void theUpdateInTheCorner() throws Exception {
        home.apps(3).films(1).update("available", "9.9").open();
        home.press("up up up left ok down up back up hold @update:open up hold @update:hide home up up up");
        recorded.same("update.txt", home.walk());
    }

    /** The list of sources, and nothing to watch: the big clock. */
    @Test public void theSourcesAndTheCalmScreen() throws Exception {
        home.apps(1).open();
        home.press("up back source down down up ok source left source back down ok hold back right right ok");
        recorded.same("sources.txt", home.walk());
    }

    /** A key that went down in another window, or while something else was on top, does nothing when it comes up. */
    @Test public void aReleaseOfAnotherWindowsKey() throws Exception {
        home.apps(3).films(1).open();
        long before = 50;
        for (int key : new int[] {KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_TV_INPUT}) {
            home.send(key, KeyEvent.ACTION_DOWN, before, 3);
            home.send(key, KeyEvent.ACTION_UP, before, 0);
        }
        home.press("wait menu");
        home.key(KeyEvent.KEYCODE_BUTTON_A, 0);
        home.press("wait");
        recorded.same("releases.txt", home.walk());
    }

    /** What changes while Home is on screen: an app, an update, the order that a restored backup brings, the dark theme, the network, an input. */
    @Test public void whatHappensMeanwhile() throws Exception {
        home.apps(3).films(1).open().press("right");
        home.install(HomeOnScreen.APP + "04", "App 04", false).send(Intent.ACTION_PACKAGE_ADDED, "package:" + HomeOnScreen.APP + "04").happens("an app is installed");
        home.update("downloading", "9.9").send(ProjectorBridge.ACTION_UPDATE_STATE, null).happens("an update is on its way");
        home.press("up up").update("idle", "").send(ProjectorBridge.ACTION_UPDATE_STATE, null).happens("the update is gone");
        HomeLayout other = new HomeLayout();
        other.order.addAll(List.of(HomeOnScreen.APP + "04", HomeOnScreen.APP + "02"));
        other.orderSet = other.clock = true;
        other.hero = Looks.NONE;
        other.rows = 3;
        Settings.Secure.putString(home.app.getContentResolver(), HomeLayout.KEY, other.write());
        home.happens("another app writes the layout");
        LumenTheme.setMode(home.app, ThemeMode.DARK);
        home.happens("another app picks the dark theme");
        home.network(NetworkCapabilities.TRANSPORT_WIFI).happens("the projector is in a Wi-Fi network");
        home.network(NetworkCapabilities.TRANSPORT_ETHERNET, NetworkCapabilities.TRANSPORT_VPN).happens("a cable, and a VPN over it");
        FakePorts.shown = new int[0];
        home.app.getContentResolver().notifyChange(HdmiPorts.PORTS_URI, null);
        home.press("source back").watching(3);
        home.app.getContentResolver().notifyChange(TvContract.WatchNextPrograms.CONTENT_URI, null);
        home.happens("series are begun in another app").press("up up ok");
        recorded.same("meanwhile.txt", home.walk());
    }

    /** A mouse: a click takes the focus along, a long one opens the menu of a tile. */
    @Test public void aMouse() throws Exception {
        home.apps(9).films(2).update("ready", "9.9").open();
        home.tile("App 03").performClick();
        home.happens("a click on an app");
        home.tile("App 04").performLongClick();
        home.happens("a long click on an app").press("back");
        home.tile("tab_apps").performClick();
        home.happens("a click on All apps");
        home.tile("App 08").performClick();
        home.happens("a click in the grid").press("back");
        home.part(ShelfView.class).findViewWithTag(ShelfView.BUTTON_TAG + 1).performClick();
        home.happens("a click on the second button of the hero").press("back");
        home.part(UpdateChip.class).performClick();
        home.happens("a click on the update");
        recorded.same("mouse.txt", home.walk());
    }

    /** From right to left the arrows change sides, and the order of what they reach stays. */
    @Test public void inARightToLeftLanguage() throws Exception {
        home.app.getApplicationInfo().flags |= ApplicationInfo.FLAG_SUPPORTS_RTL;
        RuntimeEnvironment.setQualifiers("+ar-ldrtl");
        home.apps(9).watching(1).films(2).open();
        home.press("up left left left ok left right back down left left right down left left left left ok left down right hold back back");
        recorded.same("rtl.txt", home.walk());
    }

    /** Before the user is unlocked Home shows the screen that it has saved, and opens nothing. */
    @Test public void beforeTheUnlock() throws Exception {
        home.apps(3).films(1).open();
        home.leave();
        BootGate gate = new BootGate(false, (step, t) -> { throw new AssertionError(step, t); });
        ReflectionHelpers.setField(home.app, "mGate", gate);
        home.open().press("ok menu source right down ok");
        gate.unlock();
        home.press("wait ok");
        recorded.same("boot.txt", home.walk());
    }
}
