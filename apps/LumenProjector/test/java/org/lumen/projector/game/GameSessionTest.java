// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.lumen.projector.game.GameSession.Starts;

/** When a projector of each kind is asked about its game mode on Auto, and what it is sent then. */
public final class GameSessionTest {
    private static final long MINUTE = 60_000;
    private static final int GAME = 16, ALLM = 19, SWITCH = 20;
    private static final GamePeer PS5 = GamePeer.console("PlayStation 5", "PlayStation 5", "ps5", "a PlayStation 5"), PLAYER = GamePeer.none("[a player]");

    private final GameVendor.Lane lane = new GameVendor.Lane();
    private final GameVendor vendor = new GameVendor(lane);
    private final List<String> told = new ArrayList<>();
    private GamePeer behind = PLAYER;
    private boolean leads;

    GameSessionTest() {
        vendor.auto = true;
        vendor.runs = false;
        vendor.has.put("switch", 1);
    }

    private GameSession of(Starts starts, long after) {
        return new GameSession(lane, lane, new GameSession.Host() {
            @Override public GamePeer peer(int port) { return behind; }
            @Override public Starts starts() { return starts; }
            @Override public long after() { return after; }
            @Override public boolean leads() { return leads; }
            @Override public void switched(AutoRule.Answer a, GamePeer peer, boolean chosen) { told.add((a.on ? "on " + peer.name : "off") + (chosen ? " chosen" : "")); }
        });
    }

    /** The MT9681 projectors: the vendor's events start it, as in their stock player. */
    private GameSession events() { return of(Starts.EVENTS, AutoRule.AFTER_MS); }

    private List<String> after(long ms) {
        lane.run(ms);
        return vendor.writes();
    }

    // ================================================================== started by the events

    @Test
    void anEveningWithAConsoleThatSendsAllm() {
        GameSession s = events();
        s.shown(1);
        assertWithMessage("the look after 7 s starts nothing").that(after(MINUTE)).isEmpty();
        vendor.has.put("allm", 1);
        s.onTvEvent(ALLM, "status:1");
        assertThat(after(0)).containsExactly("speed=0", "game=on").inOrder();
        s.onTvEvent(GAME, "0,1,0");
        assertWithMessage("the event of our own start").that(after(MINUTE)).isEmpty();
        vendor.has.put("allm", 0);
        s.onTvEvent(ALLM, "status:0");
        assertThat(after(0)).containsExactly("game=off");
        assertThat(told).containsExactly("on null", "off").inOrder();
    }

    @Test
    void aGameModeThatRunsWithoutAReasonEndsOnceTheNamesAreKnown() {
        vendor.runs = true;
        GameSession s = events();
        s.shown(1);
        assertThat(after(6_999)).isEmpty();
        assertThat(after(1)).containsExactly("game=off");
    }

    @Test
    void theSwitchOfTheUserMovesItToTheDevice() {
        vendor.has.put("switch", 0);
        behind = PS5;
        GameSession s = events();
        s.shown(1);
        after(MINUTE);
        s.onTvEvent(SWITCH, "sw:0");
        assertThat(after(0)).containsExactly("speed=0", "game=on").inOrder();
        behind = PLAYER;
        s.onTvEvent(GAME, "x");
        assertThat(after(0)).containsExactly("game=off");
    }

    @Test
    void offAndOnAreLeftAlone() {
        vendor.auto = false;
        vendor.runs = true;
        vendor.has.put("allm", 1);
        GameSession s = events();
        s.shown(1);
        for (String m : new String[] {"status:1", "status:0"}) s.onTvEvent(ALLM, m);
        for (String m : new String[] {"sw:1", "sw:0"}) s.onTvEvent(SWITCH, m);
        s.onTvEvent(GAME, "x");
        assertThat(after(MINUTE)).isEmpty();
        assertThat(told).isEmpty();
    }

    // ================================================================== which input

    @Test
    void theAppsAreNotAsked() {
        GameSession s = events();
        s.shown(1);
        after(3_000);
        s.shown(0);
        vendor.calls();
        s.onTvEvent(ALLM, "status:1");
        lane.run(MINUTE);
        assertThat(vendor.calls()).isEmpty();
    }

    @Test
    void anotherInputHasATimeOfItsOwn() {
        vendor.runs = true;
        GameSession s = events();
        s.shown(1);
        after(5_000);
        vendor.has.put("source", 2);
        s.shown(2);
        assertThat(after(6_000)).isEmpty();
        assertThat(after(1_000)).containsExactly("game=off");
    }

    @Test
    void anInputThatIsNotOnTheWindowIsSentNothing() {
        vendor.runs = true;
        vendor.has.put("source", 2);
        GameSession s = events();
        s.shown(1);
        lane.run(MINUTE);
        assertThat(vendor.calls()).containsExactly("source?");
        vendor.has.put("source", 1);
        s.shown(1);
        assertWithMessage("the light came back: the same input again").that(after(MINUTE)).containsExactly("game=off");
    }

    // ================================================================== where Lumen's own settings start it

    @Test
    void aProjectorWithSettingsForConsolesIsOnlyEndedHere() {
        GameSession s = of(Starts.NOBODY, AutoRule.AFTER_MS);
        behind = PS5;
        s.shown(1);
        s.onTvEvent(ALLM, "status:1");
        s.onTvEvent(SWITCH, "sw:0");
        assertThat(after(MINUTE)).isEmpty();
        vendor.runs = true;
        leads = true;
        s.onTvEvent(ALLM, "status:0");
        assertWithMessage("the settings lead").that(after(MINUTE)).isEmpty();
        leads = false;
        s.onTvEvent(ALLM, "status:0");
        assertThat(after(MINUTE)).containsExactly("game=off");
    }

    @Test
    void itWaitsForThePicture() {
        vendor.runs = true;
        vendor.ready = false;
        GameSession s = of(Starts.NOBODY, AutoRule.AFTER_MS);
        s.shown(1);
        assertThat(after(20_000)).isEmpty();
        vendor.ready = true;
        assertThat(after(3_000)).containsExactly("game=off");
        vendor.runs = true;
        vendor.ready = false;
        s.shown(1);
        vendor.calls();
        lane.run(10 * MINUTE);
        assertWithMessage("ten times at most").that(vendor.calls().stream().filter("link?"::equals).count()).isEqualTo(10);
    }

    // ================================================================== the Play 6

    /** It has no switch by ALLM, and its vendor does nothing by itself. */
    @Test
    void theDeviceAloneDecidesOnThePlay6() {
        vendor.has.put("switch", 0);
        GameSession s = of(Starts.ALWAYS, 1_500);
        behind = GamePeer.UNKNOWN;                                          // "Playback_1", for 0.4 s
        s.shown(1);
        assertThat(after(1_500)).isEmpty();
        behind = PS5;
        s.devicesChanged();
        assertThat(after(1_499)).isEmpty();
        assertThat(after(1)).containsExactly("speed=0", "game=on").inOrder();
        s.devicesChanged();
        assertThat(after(MINUTE)).isEmpty();
        behind = PLAYER;
        s.devicesChanged();
        s.devicesChanged();
        assertThat(after(MINUTE)).containsExactly("game=off");
        assertThat(told).containsExactly("on PlayStation 5", "off").inOrder();
    }

    @Test
    void autoChosenIsAskedAtOnce() {
        vendor.has.put("switch", 0);
        behind = PS5;
        GameSession s = of(Starts.ALWAYS, 1_500);
        s.shown(1);
        s.chosen();
        assertThat(after(0)).containsExactly("speed=0", "game=on").inOrder();
        assertThat(told).containsExactly("on PlayStation 5 chosen");
    }

    // ================================================================== a family that says nothing more

    /** With what every family gets that has nothing of its own. */
    private GameSession plain(Starts starts) {
        return new GameSession(lane, lane, new GameSession.Host() {
            @Override public GamePeer peer(int port) { return behind; }
            @Override public Starts starts() { return starts; }
        });
    }

    @Test
    void aFamilyWithoutAnythingOfItsOwn() {
        vendor.has.put("switch", 0);
        behind = PS5;
        GameSession s = plain(Starts.ALWAYS);
        s.shown(1);
        assertWithMessage("the time of the stock").that(after(AutoRule.AFTER_MS - 1)).isEmpty();
        assertThat(after(1)).containsExactly("speed=0", "game=on").inOrder();
        assertThat(lane.log()).containsExactly("HDMI 1 game mode check (it is on the window): started as stock -> true: not running, type Auto, option 0, by the device: a console");
    }

    @Test
    void aNoToOneCallOfTheStartIsInTheLog() {
        vendor.has.put("switch", 0);
        behind = PS5;
        for (String call : new String[] {"speed", "game"}) {
            vendor.runs = false;
            vendor.refuses.clear();
            vendor.refuses.add(call);
            plain(Starts.ALWAYS).shown(1);
            after(MINUTE);
            assertThat(lane.log().get(0)).contains("started as stock -> false");
        }
    }

    @Test
    void theLogTellsOfAnotherInputAndOfWhatCameBefore() {
        vendor.has.put("source", 2);
        plain(Starts.EVENTS).shown(1);
        after(MINUTE);
        assertThat(lane.log()).containsExactly("HDMI 1 game mode check (it is on the window): source 2 is on the window, nothing sent");
        vendor.has.put("source", 1);
        new GameSession(lane, lane, new GameSession.Host() {
            @Override public GamePeer peer(int port) { return behind; }
            @Override public Starts starts() { return Starts.EVENTS; }
            @Override public String before(GameHal h, int port) { return "moved to Auto"; }
        }).shown(1);
        after(MINUTE);
        assertThat(lane.log().get(0)).isEqualTo("HDMI 1 game mode type: moved to Auto");
    }

    /** What the lines of the log call the devices and the link. */
    @Test
    void theNamesInTheLog() {
        assertThat(PS5.toString()).isEqualTo("a PlayStation 5");
        assertThat(GamePeer.none("[a player]").toString()).isEqualTo("no console among [a player]");
        assertThat(GamePeer.none("[a player]").isConsole()).isFalse();
        assertThat(new GameLink(true, 6_000, "60 Hz").toString()).isEqualTo("60 Hz");
    }
}
