// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.projector.ui.KeyTools;
import org.lumen.menu.PictureSpot;
import org.lumen.projector.R;
import org.lumen.projector.geometry.CardVendor;
import org.lumen.projector.geometry.GeometryOwner;
import org.lumen.projector.geometry.LensSpot;
import org.lumen.projector.geometry.ShiftIo;
import org.lumen.projector.geometry.Way;
import org.lumen.projector.geometry.ZoomIo;
import org.lumen.projector.geometry.ZoomScale;
import org.lumen.projector.ui.OverlayHost;
import org.lumen.projector.ui.OverlayPanelHost;
import org.lumen.projector.ui.Panel;
import org.lumen.projector.ui.PanelHost;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

/** The keys of the zoom screen on each kind of projector, what it draws and says, and what it leaves behind. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = {NamedResources.class, NoVirtualDevices.class})
public final class ZoomPanelTest {
    private static final long HELD_MS = 900;

    /** The kinds of the projectors that have the screen. */
    private final ZoomKind lensAndPanel = kind(true, ShiftIo.Kind.DIGITAL, ZoomKind.Gear.RESETS, false), lensAlone = kind(true, ShiftIo.Kind.NONE, ZoomKind.Gear.RESETS, false),
            volumeKeys = kind(true, ShiftIo.Kind.DIGITAL, ZoomKind.Gear.ASKS, true), lensShift = kind(true, ShiftIo.Kind.LENS, ZoomKind.Gear.RESETS, false),
            shiftAlone = kind(false, ShiftIo.Kind.LENS, ZoomKind.Gear.RESETS, false),
            head = kind(false, ShiftIo.Kind.HEAD, ZoomKind.Gear.STOPS, false);

    private final Application app = RuntimeEnvironment.getApplication();
    private final List<String> did = new ArrayList<>(), notes = new ArrayList<>();
    private boolean ready = true, answers = true, closesIdle = true, sizes = true, waits;
    private int led, at = 2, rule;
    private Runnable menu;

    private ZoomKind kind(boolean size, ShiftIo.Kind shift, ZoomKind.Gear gear, boolean volume) {
        return new ZoomKind() {
            @Override public boolean sizes() { return size; }

            @Override public ShiftIo.Kind shift() { return shift; }

            @Override public Gear gear() { return gear; }

            @Override public boolean volumeSizes() { return volume; }

            @Override public void remote(boolean taken) { if (volume) did.add(taken ? "takes the volume keys" : "gives the volume keys back"); }

            @Override public int shiftLine(boolean fine) { return shift != ShiftIo.Kind.LENS ? 0 : fine ? R.string.lumen_fine_steps_gear_key_normal : R.string.lumen_gear_key_fine_steps; }

            @Override public int text(ShiftIo.Says says) { return says == ShiftIo.Says.RESET ? R.string.zoom_reset_done : 0; }

            @Override public boolean menuWaits() { return waits; }

            @Override public void back(Runnable r) {
                if (waits) menu = r;
                else r.run();
            }
        };
    }

    private final class Projector implements ZoomIo, ShiftIo {
        private final ZoomScale dial = new ZoomScale(new ZoomScale.Bounds(10, 4, 10), 3, 0, 0, 2);

        private Size size() { return new Size(dial, at, Math.min(at, 3), 130, 130); }

        @Override public int refusal() { return rule; }

        @Override public boolean open(String who) { return true; }

        @Override public Size size(Size last) { return sizes ? size() : null; }

        @Override public Press press(Size last, int dir) {
            did.add(dir > 0 ? "smaller" : "bigger");
            if (dial.move(at, dir) == null) return new Press(Answer.END, size());
            at += dir;
            return new Press(Answer.MOVED, size());
        }

        @Override public int lens() { return size().lens; }

        @Override public long reset() {
            did.add("reset");
            at = 0;
            return -1;
        }

        @Override public ShiftIo shift() { return this; }

        @Override public Place press(Way way, boolean repeat) {
            did.add((repeat ? "held " : "") + way);
            return Place.SAME;
        }

        @Override public Place fine(Way way) {
            did.add("fine " + way);
            return Place.SAME;
        }

        @Override public Place release(Way way) {
            if (way != null) did.add("up " + way);
            else did.add("stop");
            return Place.SAME;
        }

        @Override public Place look() { return Place.of(PictureSpot.of(new int[] {0, 0, 90, 0, 90, 45, 0, 45}, 100, 50, PictureSpot.RIGHT)); }

        @Override public boolean close(String who, boolean moved) {
            did.add("closed");
            return true;
        }

        @Override public boolean badReply(Throwable t) { return false; }
    }

    private final Projector io = new Projector();
    private final CardVendor<ZoomIo> vendor = new CardVendor<ZoomIo>() {
        @Override public boolean ready() { return ready; }

        @Override public boolean run(Job<ZoomIo> job) {
            try {
                if (answers) job.run(io);
            } catch (Exception e) {
                throw new AssertionError(e);
            }
            return true;
        }

        @Override public boolean closesIdle() { return closesIdle; }
    };

    /** The overlay windows, with the notes written down. */
    private final class Windows implements PanelHost {
        private final PanelHost real = OverlayPanelHost.get(app);

        @Override public boolean show(Panel p) { return real.show(p); }

        @Override public void dismiss(Panel p) { real.dismiss(p); }

        @Override public void dismissAll() { real.dismissAll(); }

        @Override public Panel current() { return real.current(); }

        @Override public boolean addStatic(View v, WindowManager.LayoutParams lp) { return false; }

        @Override public void removeStatic(View v) { }

        @Override public void note(CharSequence text) { notes.add(text.toString()); }

        @Override public void note(CharSequence title, CharSequence text) { notes.add(title + ": " + text); }

        @Override public void toast(int res) { }
    }

    @Before public void aProjector() {
        NamedResources.use(R.class);
        ReflectionHelpers.setStaticField(OverlayHost.class, "sInstance", null);
        ReflectionHelpers.setStaticField(OverlayPanelHost.class, "sInstance", null);
    }

    @After public void free() {
        GeometryOwner.keystone(() -> false);
        GeometryOwner.closed(this);
        OverlayHost.get(app).dismissAll(false);
        pass(20_000);
        assertThat(GeometryOwner.busy()).isFalse();
    }

    private static void pass(long ms) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms)); }

    private boolean open(ZoomKind kind) {
        boolean on = ZoomPanel.open(app, new Windows(), vendor, kind, () -> led++);
        pass(300);
        did.clear();
        return on;
    }

    private Panel card() { return OverlayHost.get(app).current(); }

    private ZoomStage stage() { return (ZoomStage) ((ViewGroup) card().rootView()).getChildAt(0); }

    private void key(int action, int code, int repeat, long heldMs) {
        card().rootView().dispatchKeyEvent(new KeyEvent(1_000, 1_000 + heldMs, action, code, repeat));
        pass(0);
    }

    private void press(int code) {
        key(KeyEvent.ACTION_DOWN, code, 0, 0);
        if (card() != null) key(KeyEvent.ACTION_UP, code, 0, 50);
        pass(300);
    }

    private void hold(int code) {
        key(KeyEvent.ACTION_DOWN, code, 0, 0);
        key(KeyEvent.ACTION_DOWN, code, 1, HELD_MS);
        key(KeyEvent.ACTION_UP, code, 0, HELD_MS);
        pass(300);
    }

    private void gear(boolean held) {
        assertThat(KeyTools.menuKey(held)).isTrue();
        pass(300);
    }

    private static final int[] ARROWS = {KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_DOWN};

    @Test public void rightAndUpAreBiggerOnEveryLens() {
        for (ZoomKind k : new ZoomKind[] {lensAndPanel, lensAlone, lensShift}) {
            open(k);
            for (int code : ARROWS) press(code);
            assertThat(did).containsExactly("bigger", "bigger", "smaller", "smaller").inOrder();
            OverlayHost.get(app).dismissAll(false);
            pass(1_000);
        }
    }

    /** As the stock does it (ZoomMoveView: a short OK is the next tab). */
    @Test public void okTurnsThePageAndTheArrowsMoveThePicture() {
        open(lensAndPanel);
        assertThat(stage().said()).endsWith(" / OK lumen_position | LEFT_RIGHT lumen_qpd_zoom | HOLD_OK lumen_test_chart | HOLD_MENU lumen_reset");
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        assertThat(stage().said()).endsWith(" / OK lumen_size | ARROWS lumen_move | HOLD_OK lumen_test_chart | HOLD_MENU lumen_reset");
        for (int code : ARROWS) press(code);
        assertThat(did).containsExactly("RIGHT", "UP", "LEFT", "DOWN").inOrder();
        assertThat(stage().positionPage()).isTrue();
        assertThat(stage().said()).startsWith("lumen_digital_shift / ");
        did.clear();
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        press(KeyEvent.KEYCODE_DPAD_LEFT);
        assertThat(did).containsExactly("smaller");
    }

    @Test public void aLensAloneHasOnePage() {
        open(lensAlone);
        hold(KeyEvent.KEYCODE_DPAD_CENTER);
        press(KeyEvent.KEYCODE_DPAD_LEFT);
        assertThat(did).containsExactly("smaller");
        assertThat(stage().said()).isEqualTo("lumen_optical_zoom / lumen_zoom_lossless / LEFT_RIGHT lumen_qpd_zoom | OK lumen_test_chart | HOLD_MENU lumen_reset");
    }

    /** Beside two pages a held OK is the chart, and with one page a short one. */
    @Test public void theOtherOkShowsTheChart() {
        open(lensAndPanel);
        hold(KeyEvent.KEYCODE_DPAD_CENTER);
        assertThat(stage().chartShown()).isTrue();
        assertThat(stage().positionPage()).isFalse();
        hold(KeyEvent.KEYCODE_DPAD_CENTER);
        assertThat(stage().chartShown()).isFalse();
        for (ZoomKind k : new ZoomKind[] {lensAlone, volumeKeys, shiftAlone, head}) {
            OverlayHost.get(app).dismissAll(false);
            pass(1_000);
            open(k);
            press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertThat(stage().chartShown()).isTrue();
            hold(KeyEvent.KEYCODE_DPAD_CENTER);
            assertThat(stage().chartShown()).isTrue();
        }
    }

    /** The row of the lens shift alone: the arrows move the lens at once. */
    @Test public void theLensShiftAloneNeedsNoPageToTurn() {
        open(shiftAlone);
        assertThat(GeometryOwner.isOpen(GeometryOwner.Tool.SHIFT)).isTrue();
        assertThat(stage().said()).isEqualTo("lumen_digital_shift / lumen_gear_key_fine_steps / ARROWS lumen_move | OK lumen_test_chart | HOLD_MENU lumen_reset");
        press(KeyEvent.KEYCODE_DPAD_LEFT);
        assertThat(did).containsExactly("LEFT", "up LEFT").inOrder();
    }

    @Test public void theLineSaysTheEndAndTheDigitalPartItsNumber() {
        open(lensAndPanel);
        at = 5;
        press(KeyEvent.KEYCODE_DPAD_LEFT);
        assertThat(stage().said()).startsWith("lumen_digital_zoom / lumen_this_is_the_smallest_picture / ");
        press(KeyEvent.KEYCODE_DPAD_RIGHT);
        assertThat(stage().said()).startsWith("lumen_digital_zoom / lumen_size_1_d_of_2 / ");
    }

    // ------------------------------------------------------------------ the gear

    /** On every page of every projector, as on the page of the corners. */
    @Test public void aShortGearResetsNothingAndTheKeysSayThatAHeldOneDoes() {
        for (ZoomKind k : new ZoomKind[] {lensAndPanel, lensAlone, volumeKeys, lensShift}) {
            open(k);
            for (int page = 0; page < 2; page++) {
                String keys = stage().said().substring(stage().said().lastIndexOf(" / "));
                assertThat(keys).endsWith(" | HOLD_MENU lumen_reset");
                gear(false);
                gear(false);
                assertThat(did).isEmpty();
                assertThat(stage().said()).endsWith(keys);
                press(KeyEvent.KEYCODE_DPAD_CENTER);
            }
            OverlayHost.get(app).dismissAll(false);
            pass(1_000);
        }
    }

    @Test public void aHeldGearResetsTheZoomAlone() {
        for (ZoomKind k : new ZoomKind[] {lensAndPanel, lensAlone}) {
            open(k);
            gear(true);
            assertThat(did).containsExactly("reset");
            assertThat(stage().said()).contains(" / zoom_reset_done / ");
            OverlayHost.get(app).dismissAll(false);
            pass(1_000);
        }
    }

    @Test public void whereTheResetTakesTheKeystoneAwayTheHeldGearAsks() {
        open(volumeKeys);
        gear(true);
        String asked = "lumen_reset / lumen_zoom_lossless / OK lumen_reset | MENU lumen_cancel";
        assertThat(stage().said()).isEqualTo(asked);
        gear(true);
        assertThat(stage().said()).isEqualTo(asked);
        press(KeyEvent.KEYCODE_DPAD_LEFT);
        press(KeyEvent.KEYCODE_BACK);
        assertThat(card()).isNotNull();
        gear(true);
        gear(false);
        assertThat(stage().said()).endsWith(" | HOLD_MENU lumen_reset");
        assertThat(did).isEmpty();
        gear(true);
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        assertThat(did).containsExactly("reset");
        assertThat(stage().chartShown()).isFalse();
    }

    @Test public void onAShiftedLensAShortGearMakesSmallStepsAndAHeldOneResets() {
        open(lensShift);
        gear(false);
        assertThat(did).isEmpty();                                        // no small steps of the size
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        assertThat(stage().said()).contains(" / lumen_gear_key_fine_steps / ");
        gear(false);
        assertThat(stage().said()).contains(" / lumen_fine_steps_gear_key_normal / ");
        press(KeyEvent.KEYCODE_DPAD_UP);
        assertThat(did).containsExactly("fine UP", "up UP").inOrder();
        did.clear();
        gear(true);
        assertThat(did).containsExactly("stop", "reset").inOrder();
        assertThat(stage().positionPage()).isTrue();                      // where the lens is seen on its way
    }

    @Test public void theGearOnlyStopsTheHead() {
        open(head);
        gear(false);
        gear(true);
        assertThat(did).containsExactly("stop", "stop");
        assertThat(stage().said()).isEqualTo("lumen_digital_shift /  / ARROWS lumen_move | OK lumen_test_chart");
    }

    // ------------------------------------------------------------------ the volume keys

    @Test public void withTheVolumeKeysTheArrowsAlwaysMove() {
        open(volumeKeys);
        press(KeyEvent.KEYCODE_VOLUME_UP);
        press(KeyEvent.KEYCODE_VOLUME_DOWN);
        press(KeyEvent.KEYCODE_DPAD_LEFT);
        hold(KeyEvent.KEYCODE_DPAD_CENTER);
        press(KeyEvent.KEYCODE_DPAD_UP);
        assertThat(did).containsExactly("bigger", "smaller", "LEFT", "UP").inOrder();
        assertThat(stage().said()).endsWith("ARROWS lumen_move | VOLUME lumen_qpd_zoom | OK lumen_test_chart | HOLD_MENU lumen_reset");
        did.clear();
        press(KeyEvent.KEYCODE_BACK);
        assertThat(did).containsExactly("gives the volume keys back", "closed").inOrder();
    }

    @Test public void theVolumeKeysOfTheOthersPass() {
        open(lensAndPanel);
        KeyEvent up = new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_UP);
        assertThat(card().rootView().dispatchKeyEvent(up)).isFalse();
        assertThat(did).isEmpty();
    }

    // ------------------------------------------------------------------ motors

    @Test public void aHeldArrowRunsUntilItIsUp() {
        for (ZoomKind k : new ZoomKind[] {lensShift, head}) {
            open(k);
            if (k == lensShift) press(KeyEvent.KEYCODE_DPAD_CENTER);
            key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, 0, 0);
            key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, 1, 500);
            key(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_LEFT, 0, 600);
            assertThat(did).containsExactly("LEFT", "held LEFT", "up LEFT").inOrder();
            OverlayHost.get(app).dismissAll(false);
            pass(1_000);
        }
    }

    /** No key up comes to a window that is gone. */
    @Test public void aScreenThatGoesStopsWhatAKeyHeld() {
        open(head);
        key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, 0, 0);
        did.clear();
        OverlayHost.get(app).dismissAll(false);
        pass(0);
        assertThat(did).containsExactly("stop", "closed").inOrder();
    }

    // ------------------------------------------------------------------ opening and leaving

    @Test public void backClosesAndLeads() {
        open(lensAndPanel);
        assertThat(GeometryOwner.isOpen(GeometryOwner.Tool.ZOOM)).isTrue();
        press(KeyEvent.KEYCODE_BACK);
        pass(1_000);
        assertThat(card()).isNull();
        assertThat(did).containsExactly("closed");
        assertThat(led).isEqualTo(1);
        assertThat(GeometryOwner.busy()).isFalse();
    }

    /** The autofocus after the zoom has a card of its own, which would close the menu for good. */
    @Test public void aMenuThatWaitsComesOnceAfterTheClosingCalls() {
        waits = true;
        open(lensAndPanel);
        press(KeyEvent.KEYCODE_BACK);
        pass(1_000);
        assertThat(led).isEqualTo(0);
        menu.run();
        menu = null;
        pass(20_000);
        assertThat(menu).isNull();
        assertThat(led).isEqualTo(1);
    }

    @Test public void aMinuteWithoutAKeyClosesItWhereTheStockDoes() {
        open(lensAndPanel);
        pass(61_000);
        assertThat(card()).isNull();
        assertThat(led).isEqualTo(0);
        closesIdle = false;
        open(lensShift);
        pass(600_000);
        assertThat(card()).isNotNull();
    }

    @Test public void whoCannotOpenSaysWhy() {
        ready = false;
        assertThat(open(lensAlone)).isFalse();
        ready = true;
        GeometryOwner.keystone(() -> true);
        assertThat(open(lensAlone)).isFalse();
        GeometryOwner.keystone(() -> false);
        GeometryOwner.take(GeometryOwner.Tool.STEPS, this);
        assertThat(open(lensAlone)).isFalse();
        assertThat(notes).containsExactly("lumen_zoom_and_shift_is_not", "lumen_auto_keystone_is_running_try", "lumen_the_lens_is_moving").inOrder();
        assertThat(card()).isNull();
        assertThat(led).isEqualTo(0);
    }

    @Test public void aRuleOfTheStockLeadsBackWithItsText() {
        rule = R.string.panel_kst_game_mode;
        ZoomPanel.open(app, new Windows(), vendor, lensAndPanel, () -> led++);
        pass(1_000);
        assertThat(card()).isNull();
        assertThat(notes).containsExactly("lumen_zoom_and_shift: panel_kst_game_mode");
        assertThat(did).isEmpty();
        assertThat(led).isEqualTo(1);
    }

    @Test public void aVendorThatNeverAnswersClosesTheScreen() {
        answers = false;
        open(lensAndPanel);
        pass(7_000);
        assertThat(card()).isNull();
        assertThat(notes).containsExactly("lumen_zoom_and_shift_is_not");
        pass(11_000);
        assertThat(GeometryOwner.busy()).isFalse();
    }

    // ------------------------------------------------------------------ the picture

    @Test public void withoutSizesOnlyThePlaceIsLeft() {
        sizes = false;
        open(lensAndPanel);
        assertThat(stage().said()).isEqualTo("lumen_digital_shift /  / ARROWS lumen_move | OK lumen_test_chart | HOLD_MENU lumen_reset");
        press(KeyEvent.KEYCODE_DPAD_LEFT);
        assertThat(did).containsExactly("LEFT");
        sizes = true;
        gear(true);
        assertThat(stage().said()).contains("/ OK lumen_size");         // the reset brought them back
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        assertThat(stage().said()).startsWith("lumen_optical_zoom / ");
    }

    /** An arrow at the edge of the screen is lit while its way is free. */
    @Test public void theArrowsShowTheWaysThatAreFree() {
        open(lensAndPanel);
        EdgeArrowsView arrows = ReflectionHelpers.getField(stage(), "arrows");
        at = 5;
        press(KeyEvent.KEYCODE_DPAD_LEFT);
        assertThat(arrows.shown()).isEqualTo(PictureSpot.LEFT | PictureSpot.RIGHT);
        assertThat(arrows.lit()).isEqualTo(PictureSpot.RIGHT);
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        assertThat(arrows.shown()).isEqualTo(PictureSpot.ALL);
        assertThat(arrows.lit()).isEqualTo(PictureSpot.RIGHT);            // what the vendor said of the picture
        stage().lens(LensSpot.of("1,0", "0,0.5", 0, LensSpot.Motion.RESTS));
        assertThat(arrows.lit()).isEqualTo(PictureSpot.ALL & ~PictureSpot.LEFT);
        stage().lens(LensSpot.UNKNOWN);
        assertThat(arrows.lit()).isEqualTo(PictureSpot.ALL);
    }

    /** Every page of every kind, in both directions of reading. */
    @Test public void eachKindDraws() {
        for (ZoomKind k : new ZoomKind[] {lensAndPanel, lensAlone, volumeKeys, lensShift, shiftAlone, head}) {
            open(k);
            for (int turn = 0; turn < 2; turn++) {
                for (int direction : new int[] {View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL}) {
                    View v = card().rootView();
                    v.setLayoutDirection(direction);
                    v.measure(View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY));
                    v.layout(0, 0, 1920, 1080);
                    if (k == lensShift) stage().lens(LensSpot.of("0,0.5", "0.5,0", 0, LensSpot.Motion.MOVES));
                    v.draw(new Canvas(Bitmap.createBitmap(1920, 1080, Bitmap.Config.ARGB_8888)));
                }
                press(KeyEvent.KEYCODE_DPAD_CENTER);
            }
            OverlayHost.get(app).dismissAll(false);
            pass(1_000);
        }
    }
}
