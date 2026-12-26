// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.xgimi.serial;

import static com.google.common.truth.Truth.assertThat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.menu.Answer;
import org.lumen.menu.FeatureId;
import org.lumen.menu.FeatureStore;
import org.lumen.menu.MenuProfile;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/**
 * What a command of the serial port (stock SerialPortControlFactory) writes through the store: the whole command, without
 * the question of the menu, which nobody at the port could answer, and told to the modules as every other write.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public final class SerialConsoleTest {
    /** A projector that asks before every value: at the port each write has to come as a confirmed one. */
    private static final class Device implements ProjectorFeatures {
        final List<String> sent = new ArrayList<>();
        final List<Consumer<Result>> open = new ArrayList<>();

        @Override public Set<FeatureId> implemented() {
            return EnumSet.of(FeatureId.LAMP, FeatureId.PICTURE_MODE, FeatureId.PICTURE_RESET_ALL, FeatureId.SOUND_MODE, FeatureId.GAME_MODE, FeatureId.GAME_SPEED);
        }
        @Override public boolean ready() { return true; }
        @Override public void read(Consumer<MenuState> cb) { cb.accept(MenuState.builder().build()); }
        @Override public void set(FeatureId f, String value, Consumer<Result> cb) { throw new AssertionError("asked: " + f + "=" + value); }
        @Override public void setConfirmed(FeatureId f, String value, Consumer<Result> cb) { sent.add(f.id + "=" + value); open.add(cb); }
        @Override public void run(FeatureId f, Consumer<Result> cb) { throw new AssertionError("asked: " + f); }
        @Override public void runConfirmed(FeatureId f, Consumer<Result> cb) { sent.add(f.id); open.add(cb); }
        @Override public boolean open(FeatureId screen, Runnable back) { throw new AssertionError("no screen is opened"); }
    }

    private static final SerialNames NAMES = new SerialNames() {
        @Override public String picture(int number) { return number == 9 ? "sport" : null; }
        @Override public int pictureNumber(String token) { throw new AssertionError("nothing is reported"); }
        @Override public String sound(int number) { return number == 1 ? "movie" : null; }
        @Override public int soundNumber(String token) { throw new AssertionError("nothing is reported"); }
    };

    private final Device device = new Device();
    private final List<String> told = new ArrayList<>();
    private final List<Answer> answers = new ArrayList<>();
    private final FeatureStore store = new FeatureStore(device, MenuProfile.parse("{\"schema\": 1, \"device\": \"t\", \"model\": \"T\","
            + " \"features\": {\"lamp\": {\"min\": 1, \"max\": 10}, \"picture.mode\": {\"options\": [\"ai\", \"sport\"]}, \"picture.reset_all\": {},"
            + " \"sound.mode\": {\"options\": [\"movie\", \"music\"]}, \"game.mode\": {\"options\": [\"off\", \"on\", \"auto\"]},"
            + " \"game.speed\": {\"options\": [\"basic\", \"top_speed\"]}},"
            + " \"keys\": {\"gear_short\": \"quick_menu\", \"gear_long\": \"none\"}, \"game_menu\": {\"enabled\": false}}"),
            Collections.emptyList(), new FeatureStore.Threads() {
                @Override public void main(Runnable r) { r.run(); }
                @Override public void later(Runnable r, long ms) { }
                @Override public void work(Runnable r) { r.run(); }
                @Override public long now() { return 0; }
                @Override public boolean setupDone() { return true; }
            }, (f, v) -> told.add(f + "=" + v));

    private void command(String text, boolean onHdmi) {
        SerialConsole.write(store, SerialCommand.parse(text), NAMES, onHdmi, answers::add);
    }

    private void took() { device.open.remove(0).accept(ProjectorFeatures.Result.done(MenuState.builder().build())); }

    /** Top speed is two values, and the vendor has a speed only once the game mode runs. */
    @Test
    public void topSpeedSwitchesTheGameModeOnFirst() {
        command("0E:2", true);
        assertThat(device.sent).containsExactly("game.mode=on");
        took();
        assertThat(device.sent).containsExactly("game.mode=on", "game.speed=top_speed").inOrder();
        took();
        assertThat(told).containsExactly("game.mode=on", "game.speed=top_speed").inOrder();
        assertThat(answers).hasSize(2);
        for (Answer a : answers) assertThat(a.done()).isTrue();
    }

    @Test
    public void theGameModeOfThePortIsForAnHdmiInput() {
        command("0E:2", false);
        command("0E:0", false);
        assertThat(device.sent).isEmpty();
        command("0E:0", true);
        assertThat(device.sent).containsExactly("game.mode=off");
    }

    @Test
    public void theOtherCommandsAreOneWriteEach() {
        command("05:12", false);
        command("03:9", false);
        command("04:1", false);
        command("10:0", false);
        assertThat(device.sent).containsExactly("lamp=10", "picture.mode=sport", "sound.mode=movie", "picture.reset_all").inOrder();
    }

    /** A number of the vendor that this model has no option for, and the settings another projector sends. */
    @Test
    public void whatThisModelDoesNotHaveIsDropped() {
        command("03:99", false);
        command("04:99", false);
        command("11:3", false);
        assertThat(device.sent).isEmpty();
        assertThat(answers).isEmpty();
    }
}
