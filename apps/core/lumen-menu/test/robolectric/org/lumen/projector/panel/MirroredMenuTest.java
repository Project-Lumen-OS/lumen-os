// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.lumen.projector.panel.MenuOnScreen.LEFT;
import static org.lumen.projector.panel.MenuOnScreen.RIGHT;

import android.app.Application;
import android.content.pm.ApplicationInfo;
import android.graphics.Color;
import android.view.View;
import android.view.ViewGroup;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuSpec;
import org.lumen.menu.quick.QuickCatalog;
import org.lumen.projector.R;
import org.lumen.projector.ui.ChoiceRow;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.lumen.ui.Palette;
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
        TestProjector.profile(app, "\"picture.mode\": {\"options\": [\"standard\", \"movie\"]}, \"picture.dynamic_black\": {}, \"picture.memc\": {\"options\": [\"off\", \"low\", \"high\"], \"ordered\": true}, \"picture.pq\": {\"items\": [\"brightness\"], \"min\": 0, \"max\": 100}");
    }

    private TestProjector device;

    private void start() {
        device = new TestProjector(FeatureId.PICTURE_MODE, FeatureId.PICTURE_DYNAMIC_BLACK, FeatureId.PICTURE_MEMC, FeatureId.PICTURE_PQ);
        device.holds.put(FeatureId.PICTURE_MEMC, "off");
        device.holds.put(FeatureId.PICTURE_MODE, "movie");
        device.holds.put(FeatureId.PICTURE_DYNAMIC_BLACK, "off");
        device.holds.put(FeatureId.pq("brightness"), "10");
        screen = new MenuOnScreen(app, AppStore.of(app, device, new OneThread()));
    }

    @After
    public void close() { screen.close(); }

    private void arabic() { RuntimeEnvironment.setQualifiers("+ar-ldrtl"); }

    private AllSettingsView all() { return MenuOnScreen.all(screen.root(), AllSettingsView.class).get(0); }

    private View rail() { return all().getChildAt(0); }

    private View list() { return all().getChildAt(1); }

    /** How far the letters of {@code v} are from its left and from its right edge, in the light colours of the day and in the dark ones. */
    private static int[] margins(View v) {
        Drawn d = Drawn.onScreen(v, MenuStyle.PANEL);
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
            Drawn d = Drawn.onScreen(row, MenuStyle.PANEL);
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

    /** The film darkens towards the menu's side. The scrim is a layer of its own: a window that draws the gradient with every step of the focus stutters. */
    @Test
    public void theScrimLiesInALayerOnTheSideOfTheMenu() {
        for (String side : new String[] {"left", "right"}) {
            if (screen != null) screen.close();
            assertThat(MenuLookPrefs.set(app, FeatureId.SETTINGS_MENU_SIDE, side)).isTrue();
            start();
            screen.show(null);
            ViewGroup root = (ViewGroup) ((ViewGroup) screen.root()).getChildAt(0);
            View scrim = root.getChildAt(0);
            assertWithMessage(side).that(root.getBackground()).isNull();
            assertWithMessage(side).that(scrim.getLayerType()).isEqualTo(View.LAYER_TYPE_HARDWARE);
            assertWithMessage(side).that(scrim.getAlpha()).isEqualTo(1f);
            assertWithMessage(side).that(scrim.getWidth()).isEqualTo(MenuLayout.SCRIM_W);
            assertWithMessage(side).that(scrim.getHeight()).isEqualTo(root.getHeight());
            boolean mirrored = side.equals("right");
            assertWithMessage(side).that(mirrored ? root.getWidth() - scrim.getRight() : scrim.getLeft()).isEqualTo(0);
            Drawn d = Drawn.onScreen(scrim, 0);
            int last = scrim.getWidth() - 1;
            assertWithMessage(side + ": at the menu").that((double) Color.alpha(d.at(mirrored ? last : 0, 500))).isWithin(1).of(255 * MenuLayout.SCRIM_EDGE);
            assertWithMessage(side + ": in the middle").that((double) Color.alpha(d.at(last / 2, 500))).isWithin(2).of(255 * MenuLayout.scrimAlpha(0.5f));
            assertWithMessage(side + ": where it ends").that(Color.alpha(d.at(mirrored ? 0 : last, 500))).isEqualTo(0);
        }
    }

    /** Where each of {@code views} starts and ends, in English and in Arabic: what is at the start of the one is at the end of the other. */
    private static void mirrored(String what, List<int[]> english, List<int[]> arabic) {
        assertWithMessage(what).that(arabic).hasSize(english.size());
        int turned = 0;
        for (int i = 0; i < english.size(); i++) {
            int[] e = english.get(i), a = arabic.get(i);
            assertWithMessage(what + " " + i + ": the start, " + Arrays.toString(e) + " and " + Arrays.toString(a)).that((double) a[1]).isWithin(5).of(e[0]);
            if (Math.abs(e[0] - e[1]) > 9) turned++;
        }
        assertWithMessage(what + ": one that is not the same at both ends").that(turned).isAtLeast(1);
    }

    private <T extends View> List<int[]> marginsOf(Class<T> type) {
        List<int[]> out = new ArrayList<>();
        for (T v : MenuOnScreen.all(screen.root(), type)) if (v.isShown() && v.getWidth() > 0 && v.getHeight() > 0) out.add(margins(v));
        return out;
    }

    /** The head of a popup with its icon and its name, and the lines of the list under it. */
    @Test
    public void theHeadOfAPopupIsMirrored() {
        List<List<int[]>> heads = new ArrayList<>();
        for (boolean arabic : new boolean[] {false, true}) {
            if (arabic) {
                screen.close();
                arabic();
            }
            start();
            screen.show(MenuSpec.PICTURE);
            assertThat(screen.lines()).hasSize(2);
            heads.add(marginsOf(PopupParts.Header.class));
        }
        mirrored("head", heads.get(0), heads.get(1));
    }

    /** The pencil: its head, the lines of the settings and the words between them. */
    @Test
    public void theEditorOfTheCardIsMirrored() {
        List<List<int[]>> heads = new ArrayList<>(), lines = new ArrayList<>(), words = new ArrayList<>();
        for (boolean arabic : new boolean[] {false, true}) {
            if (arabic) {
                screen.close();
                arabic();
            }
            start();
            screen.show(null);
            assertThat(screen.tile(QuickCatalog.EDIT).requestFocus()).isTrue();
            screen.press(MenuOnScreen.OK);
            MenuOnScreen.idle(1_000);
            heads.add(marginsOf(PopupParts.Header.class));
            lines.add(marginsOf(QuickEditSheet.Pick.class));
            words.add(marginsOf(QuickEditSheet.Label.class));
        }
        mirrored("head", heads.get(0), heads.get(1));
        mirrored("line", lines.get(0), lines.get(1));
        mirrored("word", words.get(0), words.get(1));
    }

    /** The page of the sound outputs: icon, name, radio. */
    @Test
    public void theSoundOutputsAreMirrored() {
        List<List<int[]>> rows = new ArrayList<>();
        for (boolean arabic : new boolean[] {false, true}) {
            if (arabic) arabic();
            OutputSheet sheet = new OutputSheet(app, Palette.of(true), "sound", "outputs");
            sheet.show(null, List.of(new OutputSheet.Item("speaker", R.drawable.lumen_ic_sound_format, "speaker of the projector", null, null, OutputSheet.End.CHOSEN, false, null),
                    new OutputSheet.Item("format", R.drawable.lumen_ic_sound_format, "format", null, "auto", OutputSheet.End.CHEVRON, false, null)), -1, "speaker");
            int w = OutputSheet.width(app);
            sheet.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            sheet.layout(0, 0, w, sheet.getMeasuredHeight());
            List<int[]> at = new ArrayList<>();
            for (String key : new String[] {"speaker", "format"}) {
                ViewGroup row = sheet.findViewWithTag(key);
                View icon = row.getChildAt(0), end = row.getChildAt(row.getChildCount() - 1);
                at.add(new int[] {icon.getLeft(), row.getWidth() - end.getRight()});
                assertWithMessage(key).that(icon.getLeft() < end.getLeft()).isEqualTo(!arabic);
                at.set(at.size() - 1, arabic ? new int[] {end.getLeft(), row.getWidth() - icon.getRight()} : at.get(at.size() - 1));
            }
            rows.add(at);
        }
        for (int i = 0; i < 2; i++) assertThat(rows.get(1).get(i)).isEqualTo(new int[] {rows.get(0).get(i)[1], rows.get(0).get(i)[0]});
        start();                                               // for close()
    }

    /** How far the bright marks of the row in focus are from the end where its value stands. */
    private int brightFromTheEnd(boolean arabic) {
        View row = frame(screen.row("picture.memc"));
        Drawn d = Drawn.onScreen(row, MenuStyle.PANEL);
        for (int i = 0; i < row.getWidth(); i++) {
            int x = arabic ? i : row.getWidth() - 1 - i;
            for (int y = row.getHeight() / 4; y < row.getHeight() * 3 / 4; y++) if (d.bright(x, y)) return i;
        }
        throw new AssertionError("nothing bright");
    }

    /** RIGHT is the next choice on every remote: its arrow stands on the right in Arabic too, and at the last choice it is the one that fades. */
    @Test
    public void theArrowsOfAChoiceKeepTheirSides() {
        for (boolean arabic : new boolean[] {false, true}) {
            if (arabic) {
                screen.close();
                arabic();
            }
            start();
            screen.settings(MenuSpec.PICTURE, "picture.memc");
            int first = brightFromTheEnd(arabic);
            screen.press(RIGHT);
            MenuOnScreen.idle(1_000);
            screen.press(RIGHT);
            MenuOnScreen.idle(1_000);
            assertWithMessage("arabic " + arabic).that(device.sent).containsExactly("picture.memc=low", "picture.memc=high").inOrder();
            int last = brightFromTheEnd(arabic);
            if (arabic) assertWithMessage("the left arrow wakes: " + first + ", " + last).that(first).isGreaterThan(last + 9);
            else assertWithMessage("the right arrow fades: " + first + ", " + last).that(last).isGreaterThan(first + 9);
        }
    }

    /** With the arrows after OK the way out of a value is the one of the panes: RIGHT, where the menu is on the right. */
    @Test
    public void afterOkTheWayOutIsOnTheSideOfTheRail() {
        assertThat(MenuLookPrefs.set(app, FeatureId.SETTINGS_MENU_ARROWS, "after_ok")).isTrue();
        for (String side : new String[] {"left", "right"}) {
            if (screen != null) screen.close();
            assertThat(MenuLookPrefs.set(app, FeatureId.SETTINGS_MENU_SIDE, side)).isTrue();
            start();
            int out = side.equals("right") ? RIGHT : LEFT, in = side.equals("right") ? LEFT : RIGHT;
            screen.settings(MenuSpec.PICTURE, "picture.memc");
            screen.press(in);
            MenuOnScreen.idle(1_000);
            assertWithMessage(side).that(screen.row("picture.memc").isFocused()).isTrue();
            screen.press(out);
            MenuOnScreen.idle(1_000);
            assertWithMessage(side + ": to the rail").that(all().inList(screen.root().findFocus())).isFalse();
            assertWithMessage(side).that(device.sent).isEmpty();
            screen.press(in);
            assertWithMessage(side + ": back into the list").that(all().inList(screen.root().findFocus())).isTrue();
            assertWithMessage(side).that(screen.row("picture.memc").requestFocus()).isTrue();
            screen.press(MenuOnScreen.OK);
            assertWithMessage(side + ": the strip").that(MenuOnScreen.all(screen.root(), AdjustStrip.class)).hasSize(1);
            screen.press(RIGHT);                                 // in the strip RIGHT is more on either side
            MenuOnScreen.idle(1_000);
            assertWithMessage(side).that(device.sent).containsExactly("picture.memc=low");
            screen.press(MenuOnScreen.BACK);
        }
    }

    /** After OK the arrows of a choice wake when it is taken: until then they would promise what they do not do. */
    @Test
    public void afterOkTheArrowsOfAChoiceWakeWhenItIsTaken() {
        assertThat(MenuLookPrefs.set(app, FeatureId.SETTINGS_MENU_ARROWS, "after_ok")).isTrue();
        start();
        screen.settings(MenuSpec.PICTURE, "picture.memc");
        int asleep = brightFromTheEnd(false);
        screen.row("picture.memc").setActivated(true);
        MenuOnScreen.idle(100);
        assertThat(asleep).isGreaterThan(brightFromTheEnd(false) + 9);
    }

    /** A choice of a kind of its own (the ambient speaker of the Play 6, the sleep timer) is drawn as every other one and shows that it is taken. */
    @Test
    public void afterOkTheArrowsOfAChoiceOfAnotherKindWakeToo() {
        assertThat(MenuLookPrefs.set(app, FeatureId.SETTINGS_MENU_ARROWS, "after_ok")).isTrue();
        start();
        ChoiceRow plain = new ChoiceRow(app, "Level", new CharSequence[] {"1", "2", "3"}, null);
        ChoiceRow other = new ChoiceRow(app, "Level", new CharSequence[] {"1", "2", "3"}, null) { };
        MenuRowFrame shared = new MenuRowFrame(app, plain.setSelected(1), MenuRowFrame.LIST), own = new MenuRowFrame(app, other.setSelected(1), MenuRowFrame.LIST);
        Drawn asleep = Drawn.of(own, 800, 0, MenuStyle.PANEL);
        assertThat(asleep.bitmap.sameAs(Drawn.of(shared, 800, 0, MenuStyle.PANEL).bitmap)).isTrue();
        other.setActivated(true);
        plain.setActivated(true);
        Drawn taken = Drawn.of(own, 800, 0, MenuStyle.PANEL);
        assertThat(taken.bitmap.sameAs(asleep.bitmap)).isFalse();
        assertThat(taken.bitmap.sameAs(Drawn.of(shared, 800, 0, MenuStyle.PANEL).bitmap)).isTrue();
    }
}
