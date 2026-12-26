// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import android.media.tv.TvContract;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.KeyEvent;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.lumen.ui.theme.Theme.Motion;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/** What the walks (HomeWalkTest) do not reach: keys that are held or taken away, a hero that turns by itself, a list that Android does not change. */
@RunWith(RobolectricTestRunner.class)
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

    /** The hero turns by itself, but not under somebody's hands: on its buttons, or just after a key. */
    @Test public void whenTheHeroTurns() throws Exception {
        home.apps(9).films(3).open();
        String first = home.dump().get("lumen.words");
        home.press("up").pass(20_000);
        assertWithMessage("its buttons have the focus").that(home.dump().get("lumen.words")).isEqualTo(first);
        home.press("down").pass(5_000);
        assertWithMessage("just after a key").that(home.dump().get("lumen.words")).isEqualTo(first);
        home.pass(8_000);
        assertWithMessage("nobody does anything").that(home.dump().get("lumen.words")).isNotEqualTo(first);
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

    /** The next start shows the last screen before anything is loaded, also what was changed on it. */
    @Test public void theLastScreenComesBackAtOnce() {
        home.apps(3).watching(4).open().press("up hold @cont:remove").leave();
        HomeOnScreen.Tv.NEXT.clear();
        assertThat(home.saved().cont.stream().map(k -> k.id)).containsExactly("wn:2", "wn:3", "wn:4").inOrder();
        home.open();
        assertThat(home.dump().get("lumen.cont")).isEqualTo("ids=");
    }
}
