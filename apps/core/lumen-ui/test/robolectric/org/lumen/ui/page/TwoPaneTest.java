// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ui.page;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.test.platform.app.InstrumentationRegistry;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.testkit.NoVirtualDevices;
import org.lumen.ui.LumenTheme;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

/**
 * The page of two panes with the remote. Lumen HDR got ten rows, eight had room, and the others had no height: the level of 400 nits took no focus, and the line
 * with the reason why it did not start was not on the screen.
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 34, qualifiers = "w1920dp-h1080dp-mdpi", shadows = NoVirtualDevices.class)
public final class TwoPaneTest {
    /** What the row with the focus grows at the top and at the bottom, and a pixel. */
    private static final int GROWTH = 3;
    private Activity screen;
    private TwoPane page;
    private final List<PaneRow> rows = new ArrayList<>();

    @Before
    public void aScreenOfARemote() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false);
        ActivityController<Activity> c = Robolectric.buildActivity(Activity.class).create();
        screen = c.get();
        screen.setTheme(android.R.style.Theme_DeviceDefault_NoActionBar);
        c.start().resume().visible();
        page = new TwoPane(screen, LumenTheme.LIGHT);
        page.guide("Picture", "A page", "What it does");
    }

    /** A second of the screen: a list scrolls while it is drawn. */
    private void idle() {
        for (int i = 0; i < 10; i++) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100));
            page.draw(new Canvas(Bitmap.createBitmap(page.getWidth(), page.getHeight(), Bitmap.Config.ARGB_8888)));
        }
    }

    private void show(int n, String last) {
        for (int i = 0; i < n; i++) rows.add(page.row(null, "Row " + i, null));
        if (last != null) page.item(null, last, false);
        screen.setContentView(page);
        rows.get(0).requestFocus();
        idle();
    }

    private void press(int key) {
        View window = screen.getWindow().getDecorView();
        if (!window.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, key))) {
            View from = window.findFocus(), next = from.focusSearch(key == KeyEvent.KEYCODE_DPAD_DOWN ? View.FOCUS_DOWN : View.FOCUS_UP);
            if (next != null) next.requestFocus();
        }
        window.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, key));
        idle();
    }

    /** Where it stands on the page. */
    private Rect on(View v) {
        int[] at = new int[2], of = new int[2];
        v.getLocationInWindow(at);
        page.getLocationInWindow(of);
        return new Rect(at[0], at[1] - of[1], at[0] + v.getWidth(), at[1] - of[1] + v.getHeight());
    }

    private static TextView text(View v, String words) {
        if (v instanceof TextView && words.contentEquals(((TextView) v).getText())) return (TextView) v;
        for (int i = 0; v instanceof ViewGroup && i < ((ViewGroup) v).getChildCount(); i++) {
            TextView t = text(((ViewGroup) v).getChildAt(i), words);
            if (t != null) return t;
        }
        return null;
    }

    /** All of it is on the screen, also what the focus adds to it. */
    private void whole(PaneRow r) {
        Rect seen = new Rect(), is = on(r);
        assertThat(r.getGlobalVisibleRect(seen)).isTrue();
        assertWithMessage(r.title() + " at " + is).that(seen.height()).isAtLeast(PaneStyle.ROW_H);
        assertWithMessage(r.title() + " at " + is).that(is.top).isAtLeast(10);
        assertWithMessage(r.title() + " at " + is).that(is.bottom).isAtMost(page.getHeight() - 10);
    }

    @Test
    public void everyRowOfALongPageIsReachedAndSeen() {
        show(11, "The end");
        for (PaneRow r : rows) assertThat(r.getHeight()).isAtLeast(PaneStyle.ROW_H);
        for (int key : new int[] {KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_UP}) {
            boolean down = key == KeyEvent.KEYCODE_DPAD_DOWN;
            for (int i = 0; i < rows.size(); i++) {
                PaneRow r = rows.get(down ? i : rows.size() - 1 - i);
                assertWithMessage("%s, down: %s", r.title(), down).that(r.isFocused()).isTrue();
                whole(r);
                if (i < rows.size() - 1) press(key);
            }
            if (down) {
                press(key);
                Rect end = on(text(page, "The end"));
                assertWithMessage("what stands under the last row, at " + end).that(end.height() > 0 && end.bottom <= page.getHeight()).isTrue();
            }
        }
    }

    /** A page that has room for its rows is where it always was: in the middle of what is over the line at the bottom. */
    @Test
    public void aShortPageStandsInTheMiddle() {
        show(4, null);
        int over = on(rows.get(0)).top, under = page.getHeight() - PaneStyle.PAD_BOTTOM - on(rows.get(3)).bottom;
        assertThat(Math.abs(over - under)).isAtMost(GROWTH);
        for (PaneRow r : rows) whole(r);
    }

    /** As many rows as there is room for, eight on a projector: nothing scrolls, and they need no room over the first. */
    @Test
    public void rowsThatJustFitDoNotMove() {
        show(1, null);
        int room = page.getHeight() - PaneStyle.PAD_BOTTOM, row = rows.get(0).getHeight(), n = (room + PaneStyle.GAP) / (row + PaneStyle.GAP);
        for (int i = 1; i < n; i++) rows.add(page.row(null, "Row " + i, null));
        idle();
        int at = on(rows.get(0)).top;
        rows.get(n - 1).requestFocus();
        idle();
        String what = n + " rows of " + row + " in " + room;
        assertWithMessage(what).that(Math.abs(on(rows.get(0)).top - at)).isAtMost(GROWTH);
        assertWithMessage(what).that(on(rows.get(n - 1)).bottom).isAtMost(room + GROWTH);
    }

    /** The mark of a choice moves from row to row, and a row has one. */
    @Test
    public void anotherMarkTakesThePlaceOfTheFirst() {
        PaneRow r = page.row(null, "200", null);
        int none = r.getChildCount();
        r.withMark(screen.getDrawable(android.R.drawable.radiobutton_off_background));
        r.withMark(screen.getDrawable(android.R.drawable.radiobutton_on_background));
        assertThat(r.getChildCount()).isEqualTo(none + 1);
    }
}
