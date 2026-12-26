// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

/**
 * The game mode of the HDMI input on the window that starts and ends by itself, one per process: when {@link AutoRule} is asked, and
 * about what. The vendor keeps the game mode for each input, so this class keeps none of it.
 * <ul>
 *   <li>An input came to the window ({@link #shown}): one question {@link Host#after} later, when the names of the devices are
 *       known. While its picture is not up the question waits, {@value #TRIES} times at most.</li>
 *   <li>An event of the vendor ({@link #onTvEvent}), a device that came, went or got its name ({@link #devicesChanged}), Auto chosen
 *       by the user ({@link #chosen}): a question of their own.</li>
 *   <li>Every question is about the input that is on the window then. One that is late, for an input that has gone, is dropped.</li>
 *   <li>Where Lumen has put its own settings for a console on the input ({@link GameHold}), they lead.</li>
 * </ul>
 * All of it runs on the thread of {@link GameTimer}, but for the vendor's calls. Plain Java.
 */
public final class GameSession {
    private static final long AGAIN_MS = 3_000;
    private static final int TRIES = 10;

    /** Who starts the game mode of an input on Auto. */
    public enum Starts {
        /** Not this class. */
        NOBODY,
        /** The events of the vendor, as in the stock player. */
        EVENTS,
        /** Every question: the vendor does nothing by itself on Auto. */
        ALWAYS
    }

    /** One family. */
    public interface Host {
        /** Thread of the session: what stands behind HDMI {@code port} now. */
        GamePeer peer(int port);

        /** Thread of the session. */
        Starts starts();

        default long after() { return AutoRule.AFTER_MS; }

        /** Thread of the session: Lumen's own settings are on the input, the rule is not asked. */
        default boolean leads() { return false; }

        /** HAL thread, HDMI {@code port} is on the window with its picture: what comes before the rule; a line for the log, or null. */
        default String before(GameHal h, int port) { return null; }

        /** HAL thread: the calls that start the game mode at the speed {@code option}. */
        default boolean start(GameHal h, int option) throws Exception { return h.gameOptionSet(option) & h.gameStateSet(true); }

        /** HAL thread: Lumen has sent a start or an end of the game mode. {@code chosen}: right after the user chose Auto. */
        default void switched(AutoRule.Answer a, GamePeer peer, boolean chosen) {}
    }

    private final GameLane lane;
    private final GameTimer timer;
    private final Host host;
    private final Runnable settled = () -> ask(AutoRule.Why.SHOWN, false);
    /** The HDMI port on the window, 0 for the apps, and a number for each time that one came there. */
    private int port;
    private volatile int turn;
    private int tries;

    public GameSession(GameLane lane, GameTimer timer, Host host) {
        this.lane = lane;
        this.timer = timer;
        this.host = host;
    }

    // ------------------------------------------------------------------ what happens, any thread

    /** After every decision of the input window: HDMI {@code p} is on it, 0 for the apps. The same one again counts as new. */
    public void shown(int p) {
        timer.later(() -> {
            port = p;
            turn++;
            tries = 0;
            if (p != 0) timer.later(settled, host.after());
        }, 0);
    }

    /** A CEC device came, went or got its name: asked again when that has settled. */
    public void devicesChanged() {
        timer.later(() -> {
            if (port != 0) timer.later(settled, host.after());
        }, 0);
    }

    /** An event of the vendor's TV service. */
    public void onTvEvent(int type, String msg) {
        final AutoRule.Why why = AutoRule.why(type, msg);
        if (why == null) return;
        timer.later(() -> {
            if (why.ends || host.starts() != Starts.NOBODY) ask(why, false);
        }, 0);
    }

    /** The user has chosen the game mode Auto, and the vendor has taken it. */
    public void chosen() { timer.later(() -> ask(AutoRule.Why.SHOWN, true), 0); }

    // ------------------------------------------------------------------ the question

    private void ask(AutoRule.Why why, boolean chosen) {
        final int p = port, t = turn;
        if (p == 0 || host.leads()) return;
        final GamePeer peer = host.peer(p);
        final Starts starts = host.starts();
        final boolean may = starts == Starts.ALWAYS || starts == Starts.EVENTS && why.starts;
        lane.post("game mode check", 0, h -> {
            if (t != turn) return;
            String head = "HDMI " + p + " game mode check (" + why.text + "): ";
            int source = h.currentInputSource();
            if (source != p) {
                lane.log(head + "source " + source + " is on the window, nothing sent");
                return;
            }
            GameLink link = starts == Starts.EVENTS ? null : h.link();           // the stock player does not look: its events come once
            if (link != null && !link.ready) {
                timer.later(() -> again(t), 0);
                return;
            }
            String moved = host.before(h, p);
            if (moved != null) lane.log("HDMI " + p + " game mode type: " + moved);
            AutoRule.Answer a = AutoRule.check(h, why, p, peer.console, may ? host::start : null);
            lane.log(head + a.line);
            if (a.on != null) host.switched(a, peer, chosen);
        }, () -> { });
    }

    private void again(int t) {
        if (t == turn && ++tries < TRIES) timer.later(settled, AGAIN_MS);
    }
}
