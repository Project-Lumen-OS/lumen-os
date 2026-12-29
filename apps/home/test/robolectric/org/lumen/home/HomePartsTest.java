// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.media.tv.TvContract;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;

import java.util.ArrayList;
import java.util.Map;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.home.model.BootGate;
import org.lumen.testkit.FakePorts;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.lumen.ui.LumenTheme;
import org.lumen.ui.ThemeMode;
import org.lumen.ui.theme.Theme.Focus;
import org.lumen.ui.theme.Theme.Motion;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.util.ReflectionHelpers;

/** What the walks (HomeWalkTest) do not reach: keys that are held or taken away, a hero that turns by itself, a list that Android does not change. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = App.class, qualifiers = "w1920dp-h1080dp-mdpi", shadows = {NamedResources.class, NoVirtualDevices.class, HomeOnScreen.Clicks.class})
public final class HomePartsTest {
    private HomeOnScreen home;

    @Before public void aProjector() throws Exception { home = new HomeOnScreen(); }

    @After public void close() { home.close(); }

    private String focus() { return home.dump().get("lumen.home").replaceAll(".*focus=(\\S+).*", "$1"); }

    /** A held arrow goes at the pace of the animations, not at that of the remote. */
    @Test public void aHeldArrow() {
        home.apps(15).open();
        long down = SystemClock.uptimeMillis();
        home.send(KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.ACTION_DOWN, down, 0);
        int steps = 1;
        for (long last = down; SystemClock.uptimeMillis() < down + 600; ) {
            home.pass(20);
            boolean due = SystemClock.uptimeMillis() - last >= Motion.KEY_REPEAT;
            home.send(KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.ACTION_DOWN, down, 1);
            if (due) {
                steps++;
                last = SystemClock.uptimeMillis();
            }
            assertThat(focus()).isEqualTo("app:" + HomeOnScreen.APP + (steps < 9 ? "0" : "") + (steps + 1));
        }
        assertThat(steps).isGreaterThan(2);
    }

    /** A card of the sensors or of the signal is on screen: a held OK is the card's, and its release opens nothing either. */
    @Test public void aCardThatWantsTheHeldOk() {
        home.apps(3).open();
        Settings.Secure.putInt(home.app.getContentResolver(), "lumen_card_ok_hold", 1);
        home.key(KeyEvent.KEYCODE_DPAD_CENTER, 700);
        assertThat(home.dump().get("lumen.panel")).startsWith("open=false");
        assertThat(home.outside()).isEmpty();
        Settings.Secure.putInt(home.app.getContentResolver(), "lumen_card_ok_hold", 0);
        home.key(KeyEvent.KEYCODE_DPAD_CENTER, 700);
        assertThat(home.dump().get("lumen.panel")).startsWith("open=true");
    }

    /** A window over Home took the press away. */
    @Test public void aCancelledOk() {
        home.apps(3).open();
        long down = SystemClock.uptimeMillis();
        home.send(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.ACTION_DOWN, down, 0);
        home.screen().dispatchKeyEvent(new KeyEvent(down, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER, 0, 0, 0, 0, KeyEvent.FLAG_CANCELED));
        home.pass(1_000);
        assertThat(home.outside()).isEmpty();
        assertThat(home.dump().get("lumen.panel")).startsWith("open=false");
    }

    /** The hero turns by itself, but not under somebody's hands: on its buttons, under a panel, or just after a key. */
    @Test public void whenTheHeroTurns() throws Exception {
        home.apps(9).films(3).open();
        String first = home.dump().get("lumen.words");
        home.press("up").pass(20_000);
        assertWithMessage("its buttons have the focus").that(home.dump().get("lumen.words")).isEqualTo(first);
        home.press("down menu").pass(20_000);
        assertWithMessage("a panel").that(home.dump().get("lumen.words")).startsWith(first.substring(0, first.length() - 1));
        home.press("back").pass(5_000);
        assertWithMessage("just after a key").that(home.dump().get("lumen.words")).isEqualTo(first);
        home.pass(8_000);
        assertWithMessage("nobody does anything").that(home.dump().get("lumen.words")).isNotEqualTo(first);
    }

    /** After a start Home shows its last screen, and the user is unlocked behind it. An update that waits is on it from then on, not only when Home is opened again. */
    @Test public void anUpdateThatWaitsAtTheStart() {
        home.apps(3).open();
        home.leave();
        BootGate gate = new BootGate(false, (step, t) -> { throw new AssertionError(step, t); });
        ReflectionHelpers.setField(home.app, "mGate", gate);
        home.update("available", "9.9").open();
        assertThat(home.dump().get("lumen.status")).contains("update=-");
        gate.unlock();
        home.pass(1_000);
        assertThat(home.dump().get("lumen.status")).contains("update=update_chip 9.9");
    }

    /** An app is installed, and the screen is built anew: the tile in the focus is as large as before in every frame, it does not grow into the focus once more. */
    @Test public void aNewScreenLeavesTheTileInTheFocusAsItIs() {
        home.apps(3).open().press("right").pass(1_000);
        home.install(HomeOnScreen.APP + "04", "App 04", false).send(Intent.ACTION_PACKAGE_ADDED, "package:" + HomeOnScreen.APP + "04");
        View before = home.tile("App 02");
        for (int ms = 0; ms < 1_000; ms += 16) {
            View face = ((ViewGroup) home.tile("App 02")).getChildAt(0);
            assertWithMessage("after %s ms", ms).that(face.getScaleX()).isWithin(0.001f).of(Focus.LIFT);
            home.pass(16);
        }
        assertWithMessage("it was built anew").that(home.tile("App 02")).isNotSameInstanceAs(before);
        assertThat(home.tile("App 04").isShown()).isTrue();
    }

    /** A of a gamepad is OK everywhere, in the side panel too. */
    @Test public void aGamepad() {
        home.apps(3).open().press("menu");
        home.key(KeyEvent.KEYCODE_BUTTON_A, 0);
        home.pass(1_000);
        assertThat(home.dump().get("lumen.panel")).startsWith("open=false");
        assertThat(String.join(" ", home.outside())).contains("org.test.app01/.Main");
    }

    /** A name that the user gave a port, here on the Home of before 18 November, is the name of the port. What a console is says the HDMI app, not that name. */
    @Test public void aConsoleOnAPortWithANameOfTheUser() {
        Drawable pad = new ColorDrawable(), plug = new ColorDrawable();
        NamedResources.picture("lumen_ic_gamepad", () -> pad);
        NamedResources.picture("lumen_ic_hdmi", () -> plug);
        home.app.prefs().putMap("input_labels", Map.of(FakePorts.id(2), "Living room", FakePorts.id(1), "PlayStation shelf"));
        home.apps(1).open();
        assertThat(home.dump().get("lumen.chips")).contains("PlayStation shelf|LG WOWCAST|on;Living room|PlayStation 5|on");
        assertThat((Drawable) ReflectionHelpers.getField(home.tile("Living room"), "mIcon")).isSameInstanceAs(pad);
        assertThat((Drawable) ReflectionHelpers.getField(home.tile("PlayStation shelf"), "mIcon")).isSameInstanceAs(plug);
    }

    /** The face of a folder is a picture that Home draws itself: it changes with the theme, on the dock and on the page All apps. */
    @Test public void aFolderTakesTheColoursOfTheTheme() {
        home.apps(3).open().press("menu @app:folder @pick:new @name:0");
        for (String page : new String[] {"", "down right right right ok"}) {
            if (!page.isEmpty()) home.press(page);
            for (ThemeMode mode : new ThemeMode[] {ThemeMode.DARK, ThemeMode.LIGHT}) {
                LumenTheme.setMode(home.app, mode);
                home.pass(1_000);
                Bitmap face = ReflectionHelpers.getField(home.tile("folder_video"), "mBitmap");
                assertWithMessage("%s %s", page, mode).that(face.getPixel(1, 1)).isEqualTo((mode == ThemeMode.DARK ? LumenTheme.DARK : LumenTheme.LIGHT).surface);
            }
        }
    }

    /** Android has not taken a deleted card out of its list: it stays away from Home all the same, whatever is loaded anew. */
    @Test public void aDeletedCardStaysAway() {
        home.apps(3).watching(4);
        HomeOnScreen.Tv.keeps = true;
        home.open().press("up right hold @cont:remove");
        assertThat(home.dump().get("lumen.cont")).isEqualTo("ids=wn:1,wn:3,wn:4");
        home.app.getContentResolver().notifyChange(TvContract.WatchNextPrograms.CONTENT_URI, null);
        home.pass(1_000);
        assertThat(home.dump().get("lumen.cont")).isEqualTo("ids=wn:1,wn:3,wn:4");
        assertThat(focus()).isEqualTo("continue:1");
    }

    private String corner() { return home.dump().get("lumen.status"); }

    /** A projector with a battery of its own tells how full it is, and Home follows it. */
    @Test public void theBatteryOfTheProjector() {
        home.apps(1).battery(64, false).open();
        assertThat(corner()).contains(" battery=64% ");
        assertWithMessage("read aloud").that(said("64%")).isEqualTo("battery_level 64%");
        home.battery(65, true).pass(1_000);
        assertThat(corner()).contains(" battery=65% ");
        assertThat(said("65%")).isEqualTo("battery_charging 65%");
        home.battery(100, true).pass(1_000);
        assertThat(said("100%")).isEqualTo("battery_plugged 100%");
        home.battery(-1, false).pass(1_000);
        assertWithMessage("it cannot be read").that(corner()).doesNotContain("battery");
    }

    private String said(String figure) {
        ArrayList<View> found = new ArrayList<>();
        home.screen().getWindow().getDecorView().findViewsWithText(found, figure, View.FIND_VIEWS_WITH_TEXT);
        return String.valueOf(found.get(0).getContentDescription());
    }

    @Test public void aProjectorWithoutABatteryHasNoMark() {
        home.apps(1).open();
        assertThat(corner()).startsWith("net=");
        assertThat(corner()).doesNotContain("battery");
    }

    /** The next start shows the last screen before anything is loaded, also what was changed on it. */
    @Test public void theLastScreenComesBackAtOnce() {
        home.apps(3).watching(4).open().press("up hold @cont:remove").leave();
        HomeOnScreen.Tv.NEXT.clear();
        assertThat(home.saved().cont.stream().map(k -> k.id)).containsExactly("wn:2", "wn:3", "wn:4").inOrder();
        home.open();
        assertThat(home.dump().get("lumen.cont")).isEqualTo("ids=");
    }
}
