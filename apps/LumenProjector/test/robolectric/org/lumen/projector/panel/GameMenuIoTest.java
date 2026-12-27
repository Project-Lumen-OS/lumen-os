// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.robolectric.Shadows.shadowOf;

import android.os.Looper;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.menu.FeatureId;
import org.lumen.menu.FeatureStore;
import org.lumen.menu.MenuProfile;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.projector.game.GameHal;
import org.lumen.projector.game.GameItem;
import org.lumen.projector.game.GameLane;
import org.lumen.projector.game.GameSteps;
import org.lumen.projector.game.GameWrites;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/** The values of the game menu on their way to the vendor and back, and who hears of a change. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public final class GameMenuIoTest {
    private static final int[] COLOR_SPACES = {4, 1, 2, 3, 7};
    private final Projector projector = new Projector();
    private final List<String> told = new ArrayList<>();
    private boolean away;
    private int back;
    private GameMenu.Snap after;

    private static final class Projector implements GameHal {
        int sound = 190, colorSpace = 4, speed = 1, aspect = 2;
        boolean takes = true;

        @Override public int currentInputSource() { return 1; }
        @Override public int gameOption() { return speed; }
        @Override public boolean gameOptionSet(int option) { speed = option; return true; }
        @Override public int[] gameProp() { return new int[] {0, 1, speed}; }
        @Override public boolean gameStateSet(boolean on) { return true; }
        @Override public boolean gameTypeSet(boolean auto) { return true; }
        @Override public int gameSound() { return sound; }
        @Override public boolean gameSoundSet(int mode) { if (takes) sound = mode; return true; }
        @Override public int colorSpace(int port) { return colorSpace; }
        @Override public int gamutSet(int value) { colorSpace = value; return 0; }
        @Override public int aspect() { return aspect; }
        @Override public boolean aspectGameSet(int value) { aspect = value; return true; }
    }

    /** The projector menu of a model without the colour space: how often everything was read again. */
    private int reads;
    private final FeatureStore store = new FeatureStore(new ProjectorFeatures() {
        @Override public Set<FeatureId> implemented() { return Set.of(FeatureId.GAME_SPEED, FeatureId.PICTURE_ASPECT); }
        @Override public boolean ready() { return true; }
        @Override public void read(Consumer<MenuState> cb) {
            reads++;
            cb.accept(MenuState.builder().build());
        }
        @Override public void set(FeatureId f, String value, Consumer<Result> cb) { throw new AssertionError(); }
        @Override public void run(FeatureId f, Consumer<Result> cb) { throw new AssertionError(); }
        @Override public boolean open(FeatureId f, Runnable back) { throw new AssertionError(); }
    }, MenuProfile.parse("{\"schema\": 1, \"device\": \"t\", \"model\": \"T\", \"features\": {\"game.speed\": {\"options\": [\"basic\", \"top\"]},"
            + "\"picture.aspect\": {\"options\": [\"auto\"]}}, \"keys\": {\"gear_short\": \"quick_menu\", \"gear_long\": \"none\"}, \"game_menu\": {\"enabled\": false}}"),
            List.of(), new FeatureStore.Threads() {
        @Override public void main(Runnable r) { r.run(); }
        @Override public void later(Runnable r, long ms) {}
        @Override public void work(Runnable r) { r.run(); }
        @Override public long now() { return 0; }
        @Override public boolean setupDone() { return true; }
    }, (row, value) -> told.add(row + "=" + value));

    private final GameMenuIo io = new GameMenuIo(new GameWrites(new GameLane() {
        private long now;

        @Override public void post(String what, long ms, Job job, Runnable lost) {
            now += ms;
            if (away) { lost.run(); return; }
            try {
                job.run(projector);
            } catch (Exception e) {
                throw new AssertionError(e);
            }
        }

        @Override public long now() { return now; }
        @Override public void log(String line) {}
    }, new GameSteps(3).sounds(194).item(GameItem.COLOR_SPACE, COLOR_SPACES, COLOR_SPACES)
            .item(GameItem.ASPECT, new int[] {0, 1, 2, 4, 5, 6}, new int[] {1, 2, 5, 6}), (style, port) -> null), new GameMenuIo.Unit() {
        @Override public boolean console(int port) { return port == 2; }
        @Override public Boolean vrrTopSpeed() { return true; }
        @Override public String option(GameItem i, int value) { return i == GameItem.SPEED ? value == 2 ? "top" : "basic" : value == 99 ? null : "wire " + value; }
    }, () -> store);

    private void set(String key, int value) {
        back = 12_345;
        io.apply(key, value, 1, (raw, s) -> { back = raw; after = s; });
        assertWithMessage("the answer comes on the main thread").that(back).isEqualTo(12_345);
        shadowOf(Looper.getMainLooper()).idle();
    }

    private void open() {
        io.read(1, s -> after = s);
        shadowOf(Looper.getMainLooper()).idle();
    }

    @After public void models() {
        GmModel.setSounds(3);
        GmModel.setWideWire(null);
    }

    @Test public void theMenusOwnNumbersBecomeTheVendorsAndComeBack() {
        GmModel.setSounds(5);
        GmModel.setWideWire(Arrays.asList(5, 6));
        open();
        int[] colorSpaces = {4, 1, 7, 2, 3};
        for (int menu = 4; menu >= 0; menu--) {
            set(GmItem.CS.token, menu);
            assertThat(projector.colorSpace).isEqualTo(colorSpaces[menu]);
            assertThat(back).isEqualTo(menu);
            assertThat(after.cs).isEqualTo(menu);
        }
        set(GmItem.SND.token, 3);
        assertThat(projector.sound).isEqualTo(193);
        assertThat(GmModel.plain(GmItem.SND, back)).isEqualTo(3);
        set(GmItem.AR.token, 2);
        assertThat(projector.aspect).isEqualTo(5);
        assertThat(GmModel.arOf(back)).isEqualTo(2);
        set(GmModel.SPEED, 2);
        assertThat(back).isEqualTo(2);
        assertThat(after.opt).isEqualTo(2);
        assertWithMessage("the rows that this model has").that(told).containsExactly("picture.aspect=wire 5", "game.speed=top").inOrder();
    }

    /** A style or the HDR item moves rows that it is not itself: an open menu reads them all again. */
    @Test public void whatIsNoRowIsReadAgainByAnOpenMenu() {
        open();
        set(GmItem.SND.token, 3);
        assertWithMessage("nobody shows the values").that(reads).isEqualTo(0);
        store.listen(st -> { });
        set(GmItem.SND.token, 1);
        assertThat(reads).isEqualTo(1);
        set(GmModel.SPEED, 2);
        assertThat(reads).isEqualTo(2);
        projector.takes = false;
        set(GmItem.SND.token, 2);
        assertWithMessage("not taken").that(reads).isEqualTo(2);
    }

    @Test public void whatIsNotTakenIsNotTold() {
        open();
        projector.takes = false;
        set(GmItem.SND.token, 1);
        assertThat(back).isEqualTo(190);
        set(GmItem.CS.token, 9);
        assertThat(back).isEqualTo(GmModel.BAD);
        set(GmItem.VRR.token, 1);
        assertWithMessage("no item of this projector").that(back).isEqualTo(GmModel.BAD);
        assertThat(told).isEmpty();
    }

    @Test public void theMenuIsAnsweredWithoutTheHal() {
        open();
        away = true;
        set(GmModel.SPEED, 2);
        assertThat(back).isEqualTo(GmModel.BAD);
        assertThat(after.opt).isEqualTo(GmModel.BAD);
        int[] fps = {0};
        Boolean[] full = {true};
        io.fps(f -> fps[0] = f);
        io.fullFrame(f -> full[0] = f);
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(fps[0]).isEqualTo(-1);
        assertThat(full[0]).isNull();
    }

    @Test public void theUnitAnswersForItself() {
        assertThat(io.hdmiPorts()).isEqualTo(3);
        assertThat(io.isConsolePort(2)).isTrue();
        assertThat(io.isConsolePort(1)).isFalse();
        assertThat(io.vrrTopSpeed()).isTrue();
        assertWithMessage("no input on the window").that(io.activePort()).isEqualTo(0);
    }
}
