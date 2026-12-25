// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.lumen.projector.panel.MenuOnScreen.LEFT;
import static org.lumen.projector.panel.MenuOnScreen.RIGHT;

import android.app.Application;
import android.content.pm.ApplicationInfo;
import android.view.View;
import android.view.ViewGroup;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuSpec;
import org.lumen.projector.R;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

/**
 * The menu in Arabic and the menu on the right side of the screen, in real pixels. A language mirrors what stands in a tile and in a row, but
 * not the track of a slider. The side mirrors the panes and the arrows between them.
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 34, qualifiers = "w1920dp-h1080dp-mdpi", shadows = {NamedResources.class, NoVirtualDevices.class})
public final class MirroredMenuTest {
    private Application app;
    private MenuOnScreen screen;

    @Before
    public void setUp() throws Exception {
        NamedResources.use(R.class);
        app = RuntimeEnvironment.getApplication();
        app.getApplicationInfo().flags |= ApplicationInfo.FLAG_SUPPORTS_RTL;
        TestProjector.profile(app, "\"picture.mode\": {\"options\": [\"standard\", \"movie\"]}, \"picture.dynamic_black\": {}, \"picture.pq\": {\"items\": [\"brightness\"], \"min\": 0, \"max\": 100}");
    }

    private void start() {
        TestProjector device = new TestProjector(FeatureId.PICTURE_MODE, FeatureId.PICTURE_DYNAMIC_BLACK, FeatureId.PICTURE_PQ);
        device.holds.put(FeatureId.PICTURE_MODE, "movie");
        device.holds.put(FeatureId.PICTURE_DYNAMIC_BLACK, "off");
        device.holds.put(FeatureId.pq("brightness"), "10");
        screen = new MenuOnScreen(app, AppStore.of(app, device, new OneThread()));
    }

    @After
    public void close() { screen.close(); }

    private void arabic() { RuntimeEnvironment.setQualifiers("+ar-ldrtl"); }

    private QpdAll all() { return MenuOnScreen.all(screen.root(), QpdAll.class).get(0); }

    private View rail() { return all().getChildAt(0); }

    private View list() { return all().getChildAt(1); }

    /** How far the letters of {@code v} are from its left and from its right edge, in the light colours of the day and in the dark ones. */
    private static int[] margins(View v) {
        Drawn d = Drawn.onScreen(v, QpdStyle.PANEL);
        int behind = d.light(v.getWidth() / 2.0, 3);
        int left = -1, right = -1;
        for (int x = 0; x < v.getWidth(); x++) {
            for (int y = v.getHeight() / 4; y < v.getHeight() * 3 / 4; y++) {       // without the round corners
                if (Math.abs(d.light(x, y) - behind) < 60) continue;
                if (left < 0) left = x;
                right = x;
                break;
            }
        }
        assertWithMessage("something is written on " + v).that(left).isAtLeast(0);
        return new int[] {left, v.getWidth() - 1 - right};
    }

    private static View frame(View row) { return (View) row.getParent(); }

    /** {start of the tile, start of the rail item, start and end of the switch row}, each as {left, right}. */
    private int[][] places() {
        start();
        screen.show(null);
        int[] tile = margins(screen.tile(MenuSpec.PICTURE));
        screen.settings(MenuSpec.PICTURE, "picture.mode");
        int[] item = margins(((ViewGroup) rail()).getChildAt(0)), row = margins(frame(screen.row("picture.dynamic_black")));
        return new int[][] {tile, item, row};
    }

    @Test
    public void aRightToLeftLanguageMirrorsTilesRowsAndTheRail() {
        int[][] english = places();
        screen.close();
        arabic();
        int[][] arabic = places();
        for (int i = 0; i < english.length; i++) {
            assertWithMessage("not the same at both ends in " + i).that(Math.abs(english[i][0] - english[i][1])).isAtLeast(9);
            assertWithMessage("the start of " + i).that((double) arabic[i][1]).isWithin(4).of(english[i][0]);
        }
        assertThat(screen.panel().isRight()).isTrue();
        assertThat(rail().getLeft()).isGreaterThan(list().getLeft());
    }

    /** RIGHT is more on every remote, so the track fills from the left in every language. */
    @Test
    public void theTrackOfASliderIsNotMirrored() {
        for (boolean arabic : new boolean[] {false, true}) {
            if (arabic) {
                screen.close();
                arabic();
            }
            start();
            screen.settings(MenuSpec.PICTURE, "picture.pq.brightness");
            View row = frame(screen.row("picture.pq.brightness"));
            Drawn d = Drawn.onScreen(row, QpdStyle.PANEL);
            int left = 0, right = 0;
            for (int x = 0; x < row.getWidth(); x++) for (int y = 0; y < row.getHeight(); y++) if (d.accent(x, y)) { if (x < row.getWidth() / 2) left++; else right++; }
            assertWithMessage("arabic " + arabic + ": " + left + " blue on the left, " + right + " on the right").that(left).isGreaterThan(right);
        }
    }

    @Test
    public void onTheRightSideThePanesAndTheirArrowsAreMirrored() {
        int left = 0;
        for (String side : new String[] {"left", "right"}) {
            if (screen != null) screen.close();
            assertThat(MenuLookPrefs.set(app, FeatureId.SETTINGS_MENU_SIDE, side)).isTrue();
            start();
            boolean mirrored = side.equals("right");
            screen.show(null);
            int[] at = new int[2];
            screen.tile(MenuSpec.PICTURE).getLocationOnScreen(at);
            if (mirrored) assertThat(at[0]).isGreaterThan(left + 480);
            else left = at[0];
            screen.settings(MenuSpec.PICTURE, "picture.dynamic_black");
            assertWithMessage(side).that(rail().getLeft() > list().getLeft()).isEqualTo(mirrored);
            assertWithMessage(side).that(screen.row("picture.dynamic_black").isFocused()).isTrue();
            screen.press(mirrored ? RIGHT : LEFT);
            MenuOnScreen.idle(500);
            assertWithMessage(side + ": to the rail").that(all().inList(screen.root().findFocus())).isFalse();
            screen.press(mirrored ? LEFT : RIGHT);
            MenuOnScreen.idle(500);
            assertWithMessage(side + ": back into the list").that(all().inList(screen.root().findFocus())).isTrue();
        }
    }
}
